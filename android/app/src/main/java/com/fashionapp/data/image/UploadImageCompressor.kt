package com.fashionapp.data.image

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import javax.inject.Inject

/**
 * Compresses an image before upload. Wraps [ImageCompressor] (android.graphics) behind an interface
 * so repositories and ViewModels can be unit tested on the JVM with a fake.
 */
fun interface UploadImageCompressor {
    /** [open] must return a new stream on every call. Throws when the image cannot be read. */
    suspend fun compress(open: () -> InputStream?): ByteArray

    /** For images already in memory (product images downloaded from a shop). */
    suspend fun compress(bytes: ByteArray): ByteArray = compress { bytes.inputStream() }

    /**
     * FR-39: like [compress] but also says whether background removal failed (setting on, original used).
     * Implementations without background removal never report a failure.
     */
    suspend fun compressReporting(open: () -> InputStream?): CompressedUpload =
        CompressedUpload(compress(open), backgroundFailed = false)

    suspend fun compressReporting(bytes: ByteArray): CompressedUpload = compressReporting { bytes.inputStream() }

    /**
     * FR-44: the scaled original and the cleaned-up photo (transparent PNG when the background came off) for the
     * register review step. Implementations without cleanup offer the compressed upload only.
     */
    suspend fun prepareChoices(open: () -> InputStream?): PhotoChoices =
        compressReporting(open).let { PhotoChoices(it.bytes, cleaned = null, backgroundFailed = it.backgroundFailed) }

    suspend fun prepareChoices(bytes: ByteArray): PhotoChoices = prepareChoices { bytes.inputStream() }
}

/** FR-39: compressed JPEG bytes and whether the background could not be removed although the setting is on. */
class CompressedUpload(val bytes: ByteArray, val backgroundFailed: Boolean)

/** One encoded photo ready to upload. */
class UploadPhoto(val bytes: ByteArray, val mimeType: String) {
    val fileName: String get() = if (mimeType == MIME_PNG) "clothes.png" else "clothes.jpg"

    companion object {
        const val MIME_PNG = "image/png"
        const val MIME_JPEG = "image/jpeg"
    }
}

/**
 * FR-44: the original JPEG and the cleaned-up photo (null when cleanup failed: the original goes up).
 * [backgroundFailed] is FR-39's "setting on but the background could not be removed".
 */
class PhotoChoices(
    val original: ByteArray,
    val cleaned: UploadPhoto?,
    val backgroundFailed: Boolean,
    val originalMimeType: String = UploadPhoto.MIME_JPEG
) {
    val originalPhoto: UploadPhoto get() = UploadPhoto(original, originalMimeType)

    /** The photo to upload: the cleaned one unless the user chose the original or there is none. */
    fun pick(useCleaned: Boolean): UploadPhoto = cleaned?.takeIf { useCleaned } ?: originalPhoto

    companion object {
        /** The file as picked (it could not be decoded, e.g. HEIC on an old device): nothing to clean. */
        fun rawOnly(bytes: ByteArray, mimeType: String?): PhotoChoices =
            PhotoChoices(bytes, cleaned = null, backgroundFailed = false, originalMimeType = mimeType ?: UploadPhoto.MIME_JPEG)
    }
}

/**
 * Scales the photo (long edge 1024px), removes the background when enabled (FR-21), then encodes JPEG.
 * Background removal returns the scaled original on any failure, so only an unreadable image throws.
 */
class JpegUploadImageCompressor @Inject constructor(
    private val backgroundRemover: BackgroundRemover
) : UploadImageCompressor {
    override suspend fun compress(open: () -> InputStream?): ByteArray = compressReporting(open).bytes

    override suspend fun compressReporting(open: () -> InputStream?): CompressedUpload = withContext(Dispatchers.Default) {
        val scaled = ImageCompressor.decode(open)
        val image = ImageCompressor.toArgbImage(scaled)
        val removal = backgroundRemover.remove(image)
        val processed = removal.image
        val bytes = ImageCompressor.encode(if (processed === image) scaled else ImageCompressor.toBitmap(processed))
        CompressedUpload(bytes, backgroundFailed = removal.outcome == BackgroundOutcome.FAILED)
    }

    // FR-44: transparent cut-out, crop and color fix. A cleanup error offers the original only.
    override suspend fun prepareChoices(open: () -> InputStream?): PhotoChoices = withContext(Dispatchers.Default) {
        val scaled = ImageCompressor.decode(open)
        val original = ImageCompressor.encode(scaled)
        val image = ImageCompressor.toArgbImage(scaled)
        val foreground = backgroundRemover.foreground(image)
        val cleaned = runCatching { encodeCleaned(PhotoCleanup.clean(image, foreground.mask)) }.getOrNull()
        PhotoChoices(original, cleaned, backgroundFailed = foreground.outcome == BackgroundOutcome.FAILED)
    }

    private fun encodeCleaned(cleaned: CleanedImage): UploadPhoto {
        val bitmap = ImageCompressor.toBitmap(cleaned.image)
        return if (cleaned.transparent) UploadPhoto(ImageCompressor.encodePng(bitmap), UploadPhoto.MIME_PNG)
        else UploadPhoto(ImageCompressor.encode(bitmap), UploadPhoto.MIME_JPEG)
    }
}
