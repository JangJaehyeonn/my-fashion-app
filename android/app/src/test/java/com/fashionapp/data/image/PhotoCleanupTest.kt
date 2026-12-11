package com.fashionapp.data.image

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/** FR-44: transparent cut-out, crop with 6% margin, clamped white balance and gamma, all deterministic. */
class PhotoCleanupTest {

    private val garment = 0xFF8C3C3C.toInt() // muted red
    private val wall = 0xFF7A8A6A.toInt()

    /** [w]x[h] photo with a garment rectangle; the mask is 1 on the garment and 0 elsewhere. */
    private fun scene(w: Int, h: Int, left: Int, top: Int, right: Int, bottom: Int): Pair<ArgbImage, FloatArray> {
        val inside = { i: Int -> (i % w) in left until right && (i / w) in top until bottom }
        val image = ArgbImage(w, h, IntArray(w * h) { if (inside(it)) garment else wall })
        val mask = FloatArray(w * h) { if (inside(it)) 1f else 0f }
        return image to mask
    }

    private fun alpha(pixel: Int) = pixel ushr 24
    private fun ArgbImage.at(x: Int, y: Int) = pixels[y * width + x]

    @Test
    fun `background becomes transparent and corners are transparent`() {
        val (image, mask) = scene(40, 40, 10, 10, 30, 30)

        val result = PhotoCleanup.clean(image, mask)

        assertTrue(result.transparent)
        val out = result.image
        listOf(0 to 0, out.width - 1 to 0, 0 to out.height - 1, out.width - 1 to out.height - 1).forEach { (x, y) ->
            assertEquals(0, alpha(out.at(x, y)))
        }
        assertEquals(0xFF, alpha(out.at(out.width / 2, out.height / 2)))
    }

    @Test
    fun `crop is the foreground box plus 6 percent of its long side on every side`() {
        // garment 20 wide x 50 tall: margin = 50 * 0.06 = 3
        val (image, mask) = scene(100, 100, 30, 20, 50, 70)

        val out = PhotoCleanup.clean(image, mask).image

        val margin = (50 * PhotoCleanup.MARGIN_RATIO).roundToInt()
        assertEquals(3, margin)
        assertEquals(20 + 2 * margin, out.width)
        assertEquals(50 + 2 * margin, out.height)
        // the garment starts right after the margin
        assertEquals(0, alpha(out.at(margin - 1, margin)))
        assertEquals(0xFF, alpha(out.at(margin, margin)))
        assertArrayEquals(intArrayOf(27, 17, 53, 73), PhotoCleanup.foregroundBox(100, 100, mask))
    }

    @Test
    fun `a garment touching the photo edge gets a transparent margin outside the photo`() {
        val (image, mask) = scene(50, 50, 0, 0, 50, 25)

        val out = PhotoCleanup.clean(image, mask).image

        val margin = (50 * PhotoCleanup.MARGIN_RATIO).roundToInt()
        assertEquals(50 + 2 * margin, out.width)
        assertEquals(0, alpha(out.at(0, out.height / 2)))
        assertEquals(0xFF, alpha(out.at(margin, margin)))
    }

    @Test
    fun `soft mask edges become partial alpha`() {
        val (image, mask) = scene(20, 20, 5, 5, 15, 15)
        mask[5 * 20 + 4] = 0.4f // just left of the garment, inside the crop margin

        val out = PhotoCleanup.clean(image, mask).image

        val margin = (10 * PhotoCleanup.MARGIN_RATIO).roundToInt()
        assertEquals(Math.round(0.4f * 255), alpha(out.at(margin - 1, margin)))
    }

    @Test
    fun `without a mask the photo is not cropped and stays opaque`() {
        val (image, _) = scene(30, 20, 5, 5, 15, 15)

        val result = PhotoCleanup.clean(image, mask = null)

        assertFalse(result.transparent)
        assertEquals(30, result.image.width)
        assertEquals(20, result.image.height)
        assertTrue(result.image.pixels.all { alpha(it) == 0xFF })
    }

    @Test
    fun `an unusable mask (wrong size or no confident pixel) is treated like no mask`() {
        val (image, _) = scene(10, 10, 2, 2, 8, 8)

        assertFalse(PhotoCleanup.clean(image, FloatArray(5) { 1f }).transparent)
        assertFalse(PhotoCleanup.clean(image, FloatArray(100) { 0.3f }).transparent)
    }

    @Test
    fun `white balance gains stay within 0_8 and 1_25`() {
        // strong warm cast: r=220 g=110 b=60 -> raw gains 0.59 / 1.18 / 2.17
        val warm = ArgbImage(4, 4, IntArray(16) { 0xFFDC6E3C.toInt() })

        val gains = PhotoCleanup.whiteBalanceGains(warm)

        assertEquals(PhotoCleanup.MIN_GAIN, gains[0], 1e-9)
        assertEquals(PhotoCleanup.MAX_GAIN, gains[2], 1e-9)
        gains.forEach { assertTrue(it in PhotoCleanup.MIN_GAIN..PhotoCleanup.MAX_GAIN) }
    }

    @Test
    fun `a neutral photo keeps its colors`() {
        val gray = ArgbImage(3, 3, IntArray(9) { 0xFF999999.toInt() })

        val result = PhotoCleanup.clean(gray, null)

        assertTrue(result.gains.all { it == 1.0 })
        assertEquals(1.0, result.gamma, 0.0)
        assertArrayEquals(gray.pixels, result.image.pixels)
    }

    @Test
    fun `a dark photo is brightened at most 1_4 times at the median`() {
        // luminance 0.2 everywhere: target min(0.45, 0.2 * 1.4) = 0.28
        val dark = ArgbImage(4, 4, IntArray(16) { 0xFF333333.toInt() })

        val result = PhotoCleanup.clean(dark, null)

        assertTrue(result.gamma < 1.0)
        val before = PhotoCleanup.luminance(dark.pixels[0])
        val after = PhotoCleanup.luminance(result.image.pixels[0])
        assertTrue(after > before)
        assertTrue("brightened ${after / before} times", after / before <= PhotoCleanup.MAX_BRIGHTEN + 0.02)
    }

    @Test
    fun `a slightly dark photo is lifted to the 0_45 median, a bright one is left alone`() {
        // luminance ~0.40 -> lifted to ~0.45 (less than 1.4 times)
        val dim = ArgbImage(2, 2, IntArray(4) { 0xFF666666.toInt() })
        val lifted = PhotoCleanup.luminance(PhotoCleanup.clean(dim, null).image.pixels[0])
        assertTrue(abs(lifted - PhotoCleanup.DARK_MEDIAN) < 0.01)

        val bright = ArgbImage(2, 2, IntArray(4) { 0xFFBBBBBB.toInt() })
        assertEquals(1.0, PhotoCleanup.clean(bright, null).gamma, 0.0)
    }

    @Test
    fun `brightness is judged on the foreground only`() {
        // dark garment on a bright wall: the garment median decides
        val w = 10
        val image = ArgbImage(w, w, IntArray(100) { i -> if (i % w < 5) 0xFF333333.toInt() else 0xFFEEEEEE.toInt() })
        val mask = FloatArray(100) { i -> if (i % w < 5) 1f else 0f }

        assertTrue(PhotoCleanup.brightnessGamma(image.pixels, mask) < 1.0)
        assertTrue(PhotoCleanup.brightnessGamma(image.pixels, FloatArray(100) { i -> if (i % w < 5) 0f else 1f }) == 1.0)
    }

    @Test
    fun `same photo and mask give the same result`() {
        val (image, mask) = scene(30, 30, 3, 4, 20, 26)

        val a = PhotoCleanup.clean(image, mask).image
        val b = PhotoCleanup.clean(image, mask).image

        assertEquals(a.width, b.width)
        assertArrayEquals(a.pixels, b.pixels)
    }

    // ---- the mask comes from BackgroundRemover.foreground with the FR-21 checks

    @Test
    fun `foreground gives the mask when removal works and none when it fails or is off`() = runTest {
        val settings = SettingsStub()
        var mask: FloatArray? = FloatArray(16) { if (it in setOf(5, 6, 9, 10)) 1f else 0f }
        val remover = BackgroundRemover(settings, object : SubjectSegmenter {
            override suspend fun foregroundMask(image: ArgbImage): FloatArray? = mask
        })
        val photo = ArgbImage(4, 4, IntArray(16) { wall })

        val removed = remover.foreground(photo)
        assertEquals(BackgroundOutcome.REMOVED, removed.outcome)
        assertNotNull(removed.mask)

        mask = FloatArray(16) // nothing found
        assertNull(remover.foreground(photo).mask)
        assertEquals(BackgroundOutcome.FAILED, remover.foreground(photo).outcome)

        settings.setEnabled(false)
        assertEquals(BackgroundOutcome.OFF, remover.foreground(photo).outcome)
    }

    @Test
    fun `photo choices upload the cleaned photo unless the original is chosen or there is none`() {
        val cleaned = UploadPhoto("png".toByteArray(), UploadPhoto.MIME_PNG)
        val choices = PhotoChoices("jpg".toByteArray(), cleaned, backgroundFailed = false)

        assertEquals(cleaned, choices.pick(useCleaned = true))
        assertEquals(UploadPhoto.MIME_JPEG, choices.pick(useCleaned = false).mimeType)
        assertEquals("clothes.png", choices.pick(true).fileName)

        val raw = PhotoChoices.rawOnly("heic".toByteArray(), "image/heic")
        assertEquals("image/heic", raw.pick(useCleaned = true).mimeType)
    }
}

private class SettingsStub : BackgroundRemovalSettings {
    private val state = MutableStateFlow(true)
    override val enabled: StateFlow<Boolean> = state
    override fun setEnabled(enabled: Boolean) { state.value = enabled }
}
