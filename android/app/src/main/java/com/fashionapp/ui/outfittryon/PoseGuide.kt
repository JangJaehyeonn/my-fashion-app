package com.fashionapp.ui.outfittryon

import kotlin.math.abs

/** One pose landmark in image pixels (upright image) with ML Kit's in-frame likelihood (0..1). */
data class PosePoint(val x: Float, val y: Float, val likelihood: Float)

/**
 * The landmarks the camera guide needs from one preview frame, in the upright image's pixel space.
 * A missing landmark (not detected) is null; [width]·[height] are the upright frame size.
 */
data class PoseFrame(
    val width: Int,
    val height: Int,
    val nose: PosePoint?,
    val leftShoulder: PosePoint?,
    val rightShoulder: PosePoint?,
    val leftAnkle: PosePoint?,
    val rightAnkle: PosePoint?
)

/** Result of the three checks and the guide chip text (first check that fails, or the ready text). */
data class PoseCheck(val fullBody: Boolean, val frontal: Boolean, val bright: Boolean) {
    val ready: Boolean get() = fullBody && frontal && bright

    val guideText: String
        get() = when {
            !fullBody -> PoseGuide.MSG_FULL_BODY
            !frontal -> PoseGuide.MSG_FRONTAL
            !bright -> PoseGuide.MSG_BRIGHTNESS
            else -> PoseGuide.MSG_READY
        }
}

/**
 * FR-45 camera guide rules (ui-spec '카메라 촬영 모드'). Pure: the same landmarks and brightness always give the
 * same result.
 * - 전신: the nose and both ankles are detected inside the frame.
 * - 정면: both shoulders have likelihood ≥ 0.5 and the nose is off the shoulders' midpoint by ≤ 25% of the
 *   shoulder width.
 * - 밝기: the preview frame's mean brightness (0..1) is ≥ 0.25.
 */
object PoseGuide {

    const val MIN_LIKELIHOOD = 0.5f
    const val MAX_NOSE_OFFSET = 0.25f
    const val MIN_BRIGHTNESS = 0.25f

    const val MSG_FULL_BODY = "한 걸음 뒤로 · 발끝까지 들어오게"
    const val MSG_FRONTAL = "몸을 정면으로 돌려 주세요"
    const val MSG_BRIGHTNESS = "조금 더 밝은 곳에서 찍어 주세요"
    const val MSG_READY = "좋아요, 그대로 있어 주세요"

    /** [frame] null = no person detected in this frame. */
    fun check(frame: PoseFrame?, brightness: Float): PoseCheck = PoseCheck(
        fullBody = frame != null && isFullBody(frame),
        frontal = frame != null && isFrontal(frame),
        bright = brightness >= MIN_BRIGHTNESS
    )

    fun isFullBody(frame: PoseFrame): Boolean =
        listOf(frame.nose, frame.leftAnkle, frame.rightAnkle).all { it != null && inFrame(it, frame) }

    fun isFrontal(frame: PoseFrame): Boolean {
        val left = frame.leftShoulder ?: return false
        val right = frame.rightShoulder ?: return false
        val nose = frame.nose ?: return false
        if (left.likelihood < MIN_LIKELIHOOD || right.likelihood < MIN_LIKELIHOOD) return false
        val shoulderWidth = abs(left.x - right.x)
        if (shoulderWidth <= 0f) return false
        val offset = abs(nose.x - (left.x + right.x) / 2f) / shoulderWidth
        return offset <= MAX_NOSE_OFFSET
    }

    private fun inFrame(point: PosePoint, frame: PoseFrame): Boolean =
        point.likelihood >= MIN_LIKELIHOOD &&
            point.x >= 0f && point.y >= 0f && point.x <= frame.width && point.y <= frame.height
}

/** Mean brightness (0..1) of a camera frame's luma (Y) plane, sampled every [step] pixels in both directions. */
object FrameBrightness {

    const val DEFAULT_STEP = 8

    /** [luma] is the Y plane with [rowStride] bytes per row (≥ [width]). Returns 0 for an empty frame. */
    fun mean(luma: ByteArray, width: Int, height: Int, rowStride: Int, step: Int = DEFAULT_STEP): Float {
        if (width <= 0 || height <= 0 || step <= 0) return 0f
        var sum = 0L
        var count = 0
        var y = 0
        while (y < height) {
            var x = 0
            val row = y * rowStride
            while (x < width) {
                val index = row + x
                if (index < luma.size) {
                    sum += luma[index].toInt() and 0xFF
                    count++
                }
                x += step
            }
            y += step
        }
        return if (count == 0) 0f else sum.toFloat() / count / 255f
    }
}
