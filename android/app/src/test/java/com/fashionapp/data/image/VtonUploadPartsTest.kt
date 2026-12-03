package com.fashionapp.data.image

import kotlinx.coroutines.test.runTest
import okhttp3.MultipartBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.InputStream

/**
 * FR-18: virtual fitting photos must go through the upload compressor (EXIF rotation, JPEG) instead of
 * being sent as raw bytes. The real rotation lives in [ImageCompressor.decode] (android.graphics, not
 * available on the JVM), so a fake compressor stands in with the same contract: it applies the EXIF
 * rotation and returns a JPEG.
 */
class VtonUploadPartsTest {

    private val compressor = RotatingFakeCompressor()
    private val parts = VtonUploadParts(compressor)

    @Test
    fun `person photo with 90 degree EXIF rotation is uploaded as an upright JPEG`() = runTest {
        // Phone sensors store a portrait shot as landscape pixels plus an EXIF "rotate 90" tag
        val raw = FakePhoto(width = 4000, height = 3000, exifRotation = 90).bytes()

        val part = parts.person { raw.inputStream() }

        assertEquals(1, compressor.calls)
        assertEquals("image/jpeg", part.contentType())
        assertTrue(part.disposition().contains("name=\"personImage\""))
        val sent = FakePhoto.parseJpeg(part.bytes())
        assertTrue("height ${sent.height} should exceed width ${sent.width}", sent.height > sent.width)
        assertEquals(0, sent.exifRotation)
    }

    @Test
    fun `garment photo from the gallery goes through the same compressor`() = runTest {
        val raw = FakePhoto(width = 4000, height = 3000, exifRotation = 90).bytes()

        val part = parts.garment { raw.inputStream() }

        assertEquals(1, compressor.calls)
        assertEquals("image/jpeg", part.contentType())
        assertTrue(part.disposition().contains("name=\"garmentImage\""))
        val sent = FakePhoto.parseJpeg(part.bytes())
        assertTrue(sent.height > sent.width)
    }

    @Test
    fun `garment image downloaded from a shop is compressed too`() = runTest {
        val raw = FakePhoto(width = 800, height = 1200, exifRotation = 0).bytes()

        val part = parts.garment(raw)

        assertEquals(1, compressor.calls)
        assertEquals("image/jpeg", part.contentType())
        assertEquals(FakePhoto(800, 1200, 0), FakePhoto.parseJpeg(part.bytes()))
    }

    @Test
    fun `already compressed purchase check photo is sent as is`() {
        val jpeg = "already-jpeg".toByteArray()

        val part = parts.compressedGarment(jpeg)

        assertEquals(0, compressor.calls)
        assertEquals("image/jpeg", part.contentType())
        assertArrayEquals(jpeg, part.bytes())
    }

    @Test
    fun `unreadable photo fails instead of uploading the original`() = runTest {
        compressor.fail = true
        try {
            parts.person { "broken".toByteArray().inputStream() }
            fail("expected the compression failure to propagate")
        } catch (e: IllegalStateException) {
            assertEquals("이미지를 읽을 수 없어요", e.message)
        }
    }

    private fun MultipartBody.Part.contentType() = body.contentType().toString()
    private fun MultipartBody.Part.disposition() = headers?.get("Content-Disposition").orEmpty()
    private fun MultipartBody.Part.bytes() = Buffer().also { body.writeTo(it) }.readByteArray()
}

/** Text stand-in for an image: pixel size plus EXIF rotation. */
private data class FakePhoto(val width: Int, val height: Int, val exifRotation: Int) {
    fun bytes(): ByteArray = "$width,$height,$exifRotation".toByteArray()

    companion object {
        private const val JPEG_PREFIX = "jpeg:"

        fun parse(text: String): FakePhoto {
            val (w, h, r) = text.split(",").map { it.toInt() }
            return FakePhoto(w, h, r)
        }

        fun parseJpeg(bytes: ByteArray): FakePhoto {
            val text = String(bytes)
            require(text.startsWith(JPEG_PREFIX)) { "not re-encoded as JPEG: $text" }
            return parse(text.removePrefix(JPEG_PREFIX))
        }

        fun jpeg(photo: FakePhoto): ByteArray = (JPEG_PREFIX + String(photo.bytes())).toByteArray()
    }
}

/** Mirrors the real compressor contract: applies EXIF rotation to the pixels and re-encodes JPEG. */
private class RotatingFakeCompressor : UploadImageCompressor {
    var calls = 0
    var fail = false

    override suspend fun compress(open: () -> InputStream?): ByteArray {
        calls++
        if (fail) error("이미지를 읽을 수 없어요")
        val photo = FakePhoto.parse(String(open()?.use { it.readBytes() } ?: error("no stream")))
        val swap = photo.exifRotation == 90 || photo.exifRotation == 270
        val upright = if (swap) FakePhoto(photo.height, photo.width, 0) else photo.copy(exifRotation = 0)
        return FakePhoto.jpeg(upright)
    }
}
