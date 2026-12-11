package com.fashionapp.data.image

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/** Opaque ARGB pixels in row-major order. Plain arrays so the background logic runs in JVM unit tests. */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "empty image" }
        require(pixels.size == width * height) { "pixel count does not match size" }
    }
}

/**
 * Separates the subject (the garment) from the background on the device.
 * Returns a foreground confidence (0..1) per pixel, or null when nothing was found.
 */
fun interface SubjectSegmenter {
    suspend fun foregroundMask(image: ArgbImage): FloatArray?
}

/** FR-39: what happened to the background of one photo. */
enum class BackgroundOutcome {
    /** The setting is off; the original was used on purpose. */
    OFF,
    REMOVED,
    /** The setting is on but removal did not work; the original was used. */
    FAILED
}

/** The image to upload and how its background step went. */
class BackgroundRemoval(val image: ArgbImage, val outcome: BackgroundOutcome)

/** FR-44: foreground confidence per pixel (null unless [outcome] is REMOVED). */
class Foreground(val mask: FloatArray?, val outcome: BackgroundOutcome)

/**
 * FR-21: replaces the photo background with a light solid color before upload.
 * Any problem (setting off, image too large, segmentation error or timeout, wrong mask size,
 * subject too small) returns the original image unchanged, so registration never fails because of this step.
 */
@Singleton
class BackgroundRemover @Inject constructor(
    private val settings: BackgroundRemovalSettings,
    private val segmenter: SubjectSegmenter
) {
    suspend fun process(image: ArgbImage): ArgbImage = remove(image).image

    /**
     * FR-39: same as [process] but also tells whether the background was removed, so the caller can let the user
     * know that a photo went up as the original although the setting is on. The photo itself is never logged.
     */
    suspend fun remove(image: ArgbImage): BackgroundRemoval {
        val foreground = foreground(image)
        val mask = foreground.mask ?: return BackgroundRemoval(image, foreground.outcome)
        val composited = composite(image, mask) ?: return BackgroundRemoval(image, BackgroundOutcome.FAILED)
        return BackgroundRemoval(composited, BackgroundOutcome.REMOVED)
    }

    /**
     * FR-44: the foreground confidence mask itself (for a transparent cut-out), with the same checks as [remove]:
     * setting off, too large, segmentation error or timeout, wrong mask size or a subject too small give no mask.
     */
    suspend fun foreground(image: ArgbImage): Foreground {
        if (!settings.enabled.value) return Foreground(null, BackgroundOutcome.OFF)
        if (image.width.toLong() * image.height > MAX_PIXELS) return Foreground(null, BackgroundOutcome.FAILED)
        val mask = segment(image)?.takeIf { usable(image, it) }
            ?: return Foreground(null, BackgroundOutcome.FAILED)
        return Foreground(mask, BackgroundOutcome.REMOVED)
    }

    private suspend fun segment(image: ArgbImage): FloatArray? = try {
        withTimeout(TIMEOUT_MS) { segmenter.foregroundMask(image) }
    } catch (e: TimeoutCancellationException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        /** Uploads are scaled to [ImageCompressor.MAX_EDGE] first; anything bigger is not segmented. */
        const val MAX_PIXELS = ImageCompressor.MAX_EDGE.toLong() * ImageCompressor.MAX_EDGE

        /** Subjects covering less of the photo than this are treated as a failed segmentation. */
        const val MIN_FOREGROUND_RATIO = 0.05

        /** Confidence at or above this counts as subject when measuring the subject size. */
        const val FOREGROUND_THRESHOLD = 0.5f

        /** First use may wait for the on-device model; after this the original is used. */
        const val TIMEOUT_MS = 8_000L

        /** Light neutral gray: a tinted background could shift the AI color classification. */
        const val BACKGROUND_COLOR: Int = 0xFFF2F2F0.toInt()

        /** Blends each pixel toward [BACKGROUND_COLOR] by its confidence. Null when the mask is unusable. */
        fun composite(image: ArgbImage, mask: FloatArray): ArgbImage? {
            if (!usable(image, mask)) return null
            val out = IntArray(image.pixels.size) { i -> blend(image.pixels[i], mask[i].coerceIn(0f, 1f)) }
            return ArgbImage(image.width, image.height, out)
        }

        /** The mask matches the photo and the subject covers at least [MIN_FOREGROUND_RATIO] of it. */
        fun usable(image: ArgbImage, mask: FloatArray): Boolean {
            if (mask.size != image.pixels.size) return false
            val foreground = mask.count { it >= FOREGROUND_THRESHOLD }
            return foreground >= image.pixels.size * MIN_FOREGROUND_RATIO
        }

        private fun blend(pixel: Int, alpha: Float): Int {
            if (alpha >= 1f) return pixel or OPAQUE
            if (alpha <= 0f) return BACKGROUND_COLOR
            val r = mix(pixel shr 16 and 0xFF, BACKGROUND_COLOR shr 16 and 0xFF, alpha)
            val g = mix(pixel shr 8 and 0xFF, BACKGROUND_COLOR shr 8 and 0xFF, alpha)
            val b = mix(pixel and 0xFF, BACKGROUND_COLOR and 0xFF, alpha)
            return OPAQUE or (r shl 16) or (g shl 8) or b
        }

        private fun mix(fg: Int, bg: Int, alpha: Float): Int = Math.round(fg * alpha + bg * (1f - alpha))

        private const val OPAQUE: Int = 0xFF shl 24
    }
}
