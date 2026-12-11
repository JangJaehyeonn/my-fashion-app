package com.fashionapp.data.image

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * FR-44: deterministic on-device photo cleanup (same photo and mask = same result, no clock or randomness).
 *
 * 1. Background: each pixel's alpha becomes its foreground confidence, so the background is transparent.
 * 2. Crop: bounding box of the confident foreground (confidence >= [FOREGROUND_THRESHOLD]) plus a transparent
 *    margin of [MARGIN_RATIO] of the box's long side on every side.
 * 3. White balance: gray world over the whole original photo (the scene light, not only the garment, so a red
 *    shirt is not pulled toward gray), each channel gain clamped to [MIN_GAIN]..[MAX_GAIN].
 * 4. Brightness: when the foreground median luminance is under [DARK_MEDIAN], a gamma curve lifts the median
 *    toward it, at most [MAX_BRIGHTEN] times.
 *
 * Without a usable mask (background not removed) the photo is not cropped and stays opaque; 3 and 4 still apply.
 */
object PhotoCleanup {
    const val FOREGROUND_THRESHOLD = 0.5f
    const val MARGIN_RATIO = 0.06
    const val MIN_GAIN = 0.8
    const val MAX_GAIN = 1.25
    const val DARK_MEDIAN = 0.45
    const val MAX_BRIGHTEN = 1.4

    /** [mask] is the per-pixel foreground confidence (0..1), or null when the background was not removed. */
    fun clean(image: ArgbImage, mask: FloatArray?): CleanedImage {
        val usable = mask?.takeIf { usableMask(image, it) }
        val gains = whiteBalanceGains(image)
        val balanced = IntArray(image.pixels.size) { i -> applyGains(image.pixels[i], gains) }
        val gamma = brightnessGamma(balanced, usable)
        val curve = gammaCurve(gamma)
        val corrected = IntArray(balanced.size) { i ->
            val alpha = if (usable == null) 0xFF else (usable[i].coerceIn(0f, 1f) * 255f).roundToInt()
            withAlpha(mapCurve(balanced[i], curve), alpha)
        }
        val full = ArgbImage(image.width, image.height, corrected)
        if (usable == null) return CleanedImage(full, transparent = false, gains = gains, gamma = gamma)
        return CleanedImage(crop(full, foregroundBox(image.width, image.height, usable)), true, gains, gamma)
    }

    private fun usableMask(image: ArgbImage, mask: FloatArray): Boolean =
        mask.size == image.pixels.size && mask.any { it >= FOREGROUND_THRESHOLD }

    /** Per channel gain (r, g, b) that moves the channel means to their common gray, within the limits. */
    fun whiteBalanceGains(image: ArgbImage): DoubleArray {
        val sums = DoubleArray(3)
        image.pixels.forEach { p ->
            sums[0] += (p shr 16 and 0xFF).toDouble()
            sums[1] += (p shr 8 and 0xFF).toDouble()
            sums[2] += (p and 0xFF).toDouble()
        }
        val gray = sums.average()
        return DoubleArray(3) { c -> if (sums[c] <= 0.0) 1.0 else (gray / sums[c]).coerceIn(MIN_GAIN, MAX_GAIN) }
    }

    /**
     * Gamma (< 1 brightens) that lifts the foreground median luminance to [DARK_MEDIAN], but never more than
     * [MAX_BRIGHTEN] times. 1.0 when the photo is bright enough or completely black.
     */
    fun brightnessGamma(pixels: IntArray, mask: FloatArray?): Double {
        // 256-bucket histogram instead of sorting a million values; the median is a bucket (1/255 steps)
        val histogram = IntArray(256)
        var count = 0
        pixels.forEachIndexed { i, p ->
            if (mask == null || mask[i] >= FOREGROUND_THRESHOLD) {
                histogram[(luminance(p) * 255.0).roundToInt().coerceIn(0, 255)]++
                count++
            }
        }
        if (count == 0) return 1.0
        val median = medianBucket(histogram, count) / 255.0
        if (median >= DARK_MEDIAN || median <= 0.0) return 1.0
        val target = min(DARK_MEDIAN, median * MAX_BRIGHTEN)
        return ln(target) / ln(median)
    }

    private fun medianBucket(histogram: IntArray, count: Int): Int {
        var seen = 0
        histogram.forEachIndexed { bucket, n ->
            seen += n
            if (seen > count / 2) return bucket
        }
        return histogram.size - 1
    }

    /** Rec. 601 luma, 0..1. */
    fun luminance(pixel: Int): Double =
        (0.299 * (pixel shr 16 and 0xFF) + 0.587 * (pixel shr 8 and 0xFF) + 0.114 * (pixel and 0xFF)) / 255.0

    /** Bounding box of the confident foreground widened by the margin, in pixels: left, top, right, bottom (exclusive). */
    fun foregroundBox(width: Int, height: Int, mask: FloatArray): IntArray {
        var left = width; var top = height; var right = -1; var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if (mask[y * width + x] >= FOREGROUND_THRESHOLD) {
                left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
            }
        }
        // rounded, not ceil: 50 * 0.06 is 3.0000000000000004 in floating point
        val margin = (max(right - left + 1, bottom - top + 1) * MARGIN_RATIO).roundToInt()
        return intArrayOf(left - margin, top - margin, right + 1 + margin, bottom + 1 + margin)
    }

    /** Copies the box out of [image]; parts of the box outside the photo are transparent. */
    private fun crop(image: ArgbImage, box: IntArray): ArgbImage {
        val (left, top, right, bottom) = box.toList()
        val w = right - left
        val h = bottom - top
        val out = IntArray(w * h) { i ->
            val x = left + i % w
            val y = top + i / w
            if (x in 0 until image.width && y in 0 until image.height) image.pixels[y * image.width + x] else 0
        }
        return ArgbImage(w, h, out)
    }

    private fun applyGains(pixel: Int, gains: DoubleArray): Int {
        val r = channel((pixel shr 16 and 0xFF) * gains[0])
        val g = channel((pixel shr 8 and 0xFF) * gains[1])
        val b = channel((pixel and 0xFF) * gains[2])
        return (pixel and ALPHA_MASK) or (r shl 16) or (g shl 8) or b
    }

    private fun gammaCurve(gamma: Double): IntArray =
        IntArray(256) { v -> if (gamma == 1.0) v else channel(255.0 * (v / 255.0).pow(gamma)) }

    private fun mapCurve(pixel: Int, curve: IntArray): Int =
        (curve[pixel shr 16 and 0xFF] shl 16) or (curve[pixel shr 8 and 0xFF] shl 8) or curve[pixel and 0xFF]

    private fun withAlpha(rgb: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (rgb and RGB_MASK)

    private fun channel(value: Double): Int = value.roundToInt().coerceIn(0, 255)

    private const val ALPHA_MASK = 0xFF shl 24
    private const val RGB_MASK = 0x00FFFFFF
}

/** The cleaned photo, whether it has a transparent background (upload as PNG), and the corrections applied. */
class CleanedImage(val image: ArgbImage, val transparent: Boolean, val gains: DoubleArray, val gamma: Double)
