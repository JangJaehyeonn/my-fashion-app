package com.fashionapp.data.image

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import javax.inject.Inject

/**
 * FR-18: builds the virtual fitting multipart parts. Every photo goes through [UploadImageCompressor]
 * (EXIF rotation applied, long edge scaled, JPEG re-encoded) so the AI server never receives a phone photo
 * that is only upright because of its EXIF tag. Throws when a photo cannot be read.
 */
class VtonUploadParts @Inject constructor(
    private val compressor: UploadImageCompressor
) {
    /** [open] must return a new stream on every call. */
    suspend fun person(open: () -> InputStream?): MultipartBody.Part =
        jpegPart(PERSON_FIELD, compressor.compress(open))

    /** [open] must return a new stream on every call. */
    suspend fun garment(open: () -> InputStream?): MultipartBody.Part =
        jpegPart(GARMENT_FIELD, compressor.compress(open))

    /** A garment image already in memory (downloaded from a shop page). */
    suspend fun garment(bytes: ByteArray): MultipartBody.Part =
        jpegPart(GARMENT_FIELD, compressor.compress(bytes))

    /** A garment photo that was already compressed (purchase check hand-off). */
    fun compressedGarment(jpeg: ByteArray): MultipartBody.Part = jpegPart(GARMENT_FIELD, jpeg)

    private fun jpegPart(field: String, jpeg: ByteArray): MultipartBody.Part =
        MultipartBody.Part.createFormData(field, "$field.jpg", jpeg.toRequestBody(JPEG))

    companion object {
        const val PERSON_FIELD = "personImage"
        const val GARMENT_FIELD = "garmentImage"
        private val JPEG = "image/jpeg".toMediaType()
    }
}
