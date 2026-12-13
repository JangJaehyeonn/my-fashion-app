package com.fashionapp.ui.outfittryon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FR-45 camera guide rules: 전신 / 정면 / 밝기 and the guide chip text (first failing check). */
class PoseGuideTest {

    private val width = 720
    private val height = 1280

    private fun p(x: Float, y: Float, likelihood: Float = 0.9f) = PosePoint(x, y, likelihood)

    /** Standing, facing the camera, whole body in the frame. */
    private fun standing(
        nose: PosePoint? = p(360f, 200f),
        leftShoulder: PosePoint? = p(440f, 330f),
        rightShoulder: PosePoint? = p(280f, 330f),
        leftAnkle: PosePoint? = p(400f, 1180f),
        rightAnkle: PosePoint? = p(320f, 1180f)
    ) = PoseFrame(width, height, nose, leftShoulder, rightShoulder, leftAnkle, rightAnkle)

    @Test
    fun `whole body facing front in a bright frame passes all three and is ready`() {
        val check = PoseGuide.check(standing(), brightness = 0.5f)

        assertTrue(check.fullBody)
        assertTrue(check.frontal)
        assertTrue(check.bright)
        assertTrue(check.ready)
        assertEquals(PoseGuide.MSG_READY, check.guideText)
    }

    @Test
    fun `feet cut off or a missing ankle is not full body`() {
        val ankleBelowFrame = standing(leftAnkle = p(400f, 1300f))
        val ankleNotDetected = standing(rightAnkle = null)
        val ankleUnlikelyInFrame = standing(rightAnkle = p(320f, 1180f, likelihood = 0.2f))
        val noseAboveFrame = standing(nose = p(360f, -10f))

        listOf(ankleBelowFrame, ankleNotDetected, ankleUnlikelyInFrame, noseAboveFrame).forEach { frame ->
            val check = PoseGuide.check(frame, brightness = 0.5f)
            assertFalse(check.fullBody)
            assertEquals("한 걸음 뒤로 · 발끝까지 들어오게", check.guideText)
        }
    }

    @Test
    fun `nose offset up to 25 percent of the shoulder width is still frontal`() {
        // shoulders 280..440 → width 160, midpoint 360; 25% = 40 px
        assertTrue(PoseGuide.check(standing(nose = p(400f, 200f)), 0.5f).frontal)
        assertTrue(PoseGuide.check(standing(nose = p(320f, 200f)), 0.5f).frontal)
        assertFalse(PoseGuide.check(standing(nose = p(401f, 200f)), 0.5f).frontal)
    }

    @Test
    fun `turned sideways or low shoulder confidence is not frontal`() {
        val sideways = standing(nose = p(470f, 200f), leftShoulder = p(380f, 330f), rightShoulder = p(340f, 330f))
        val lowShoulder = standing(leftShoulder = p(440f, 330f, likelihood = 0.49f))
        val sameX = standing(leftShoulder = p(360f, 330f), rightShoulder = p(360f, 330f))

        listOf(sideways, lowShoulder, sameX).forEach { frame ->
            val check = PoseGuide.check(frame, brightness = 0.5f)
            assertTrue(check.fullBody)
            assertFalse(check.frontal)
            assertEquals("몸을 정면으로 돌려 주세요", check.guideText)
        }
    }

    @Test
    fun `brightness below 0_25 asks for a brighter place`() {
        val dark = PoseGuide.check(standing(), brightness = 0.249f)
        val edge = PoseGuide.check(standing(), brightness = 0.25f)

        assertFalse(dark.bright)
        assertFalse(dark.ready)
        assertEquals("조금 더 밝은 곳에서 찍어 주세요", dark.guideText)
        assertTrue(edge.bright)
    }

    @Test
    fun `guide text is the first failing check in order full body, front, brightness`() {
        val allFail = PoseGuide.check(standing(rightAnkle = null, leftShoulder = null), brightness = 0.1f)
        val frontAndDark = PoseGuide.check(standing(leftShoulder = null), brightness = 0.1f)

        assertEquals(PoseGuide.MSG_FULL_BODY, allFail.guideText)
        assertEquals(PoseGuide.MSG_FRONTAL, frontAndDark.guideText)
    }

    @Test
    fun `no person in the frame fails body and front but brightness is still judged`() {
        val check = PoseGuide.check(null, brightness = 0.6f)

        assertFalse(check.fullBody)
        assertFalse(check.frontal)
        assertTrue(check.bright)
        assertEquals(PoseGuide.MSG_FULL_BODY, check.guideText)
    }

    @Test
    fun `frame brightness is the mean luma over 255 and ignores row padding`() {
        // 4x2 frame with a row stride of 6: padding bytes (0xFF) must not count
        val luma = byteArrayOf(
            0, 0, 0, 0, -1, -1,
            -1, -1, -1, -1, -1, -1
        )
        assertEquals(0.5f, FrameBrightness.mean(luma, width = 4, height = 2, rowStride = 6, step = 1), 1e-6f)
        assertEquals(0f, FrameBrightness.mean(ByteArray(0), 0, 0, 0), 0f)
        val gray = ByteArray(64) { 64 }
        assertEquals(64f / 255f, FrameBrightness.mean(gray, 8, 8, 8, step = 2), 1e-6f)
    }
}
