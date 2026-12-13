package com.fashionapp.ui.outfittryon

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark

/**
 * FR-45: reads each camera preview frame on the device — ML Kit pose landmarks and the luma plane's mean brightness —
 * and reports the [PoseGuide] result. Frames and landmarks never leave the device.
 */
class PoseAnalyzer(
    private val detector: PoseDetector,
    private val onCheck: (PoseCheck) -> Unit
) : ImageAnalysis.Analyzer {

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null) {
            proxy.close()
            return
        }
        val brightness = brightnessOf(proxy)
        val rotation = proxy.imageInfo.rotationDegrees
        // landmarks come in the upright image's coordinates
        val upright = rotation % 180 == 0
        val width = if (upright) proxy.width else proxy.height
        val height = if (upright) proxy.height else proxy.width
        detector.process(InputImage.fromMediaImage(media, rotation))
            .addOnSuccessListener { pose -> onCheck(PoseGuide.check(frameOf(pose, width, height), brightness)) }
            .addOnFailureListener { onCheck(PoseGuide.check(null, brightness)) }
            .addOnCompleteListener { proxy.close() }
    }

    private fun brightnessOf(proxy: ImageProxy): Float {
        val plane = proxy.planes.firstOrNull() ?: return 0f
        val buffer = plane.buffer.duplicate().apply { rewind() }
        val luma = ByteArray(buffer.remaining()).also { buffer.get(it) }
        return FrameBrightness.mean(luma, proxy.width, proxy.height, plane.rowStride)
    }

    companion object {
        /** null when no person was found in the frame. */
        fun frameOf(pose: Pose, width: Int, height: Int): PoseFrame? {
            if (pose.allPoseLandmarks.isEmpty()) return null
            fun point(type: Int): PosePoint? = pose.getPoseLandmark(type)?.let {
                PosePoint(it.position.x, it.position.y, it.inFrameLikelihood)
            }
            return PoseFrame(
                width = width,
                height = height,
                nose = point(PoseLandmark.NOSE),
                leftShoulder = point(PoseLandmark.LEFT_SHOULDER),
                rightShoulder = point(PoseLandmark.RIGHT_SHOULDER),
                leftAnkle = point(PoseLandmark.LEFT_ANKLE),
                rightAnkle = point(PoseLandmark.RIGHT_ANKLE)
            )
        }
    }
}
