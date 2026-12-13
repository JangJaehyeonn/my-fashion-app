package com.fashionapp.ui.outfittryon

import android.net.Uri
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.OutfitCollage
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.Executors

private const val TICK_MILLIS = 200L

/**
 * FR-45 camera mode (ui-spec '카메라 촬영 모드'): preview with a dashed body guide, the guide chip (first failing
 * check), status chips 정면·밝기·전신, a 3-second automatic shot when all pass, a manual shutter, the outfit
 * thumbnail and a lens switch. The photo goes to the app cache and comes back as a file uri.
 */
@Composable
fun GuidedCamera(
    pieces: List<CollagePiece>,
    onCaptured: (Uri) -> Unit,
    onClose: () -> Unit,
    onUnavailable: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var check by remember { mutableStateOf(PoseCheck(fullBody = false, frontal = false, bright = false)) }
    var countdownState by remember { mutableStateOf<CountdownState>(CountdownState.Idle) }
    var capturing by remember { mutableStateOf(false) }
    val countdown = remember { CaptureCountdown() }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val latestCaptured by rememberUpdatedState(onCaptured)
    val latestUnavailable by rememberUpdatedState(onUnavailable)

    fun capture() {
        if (capturing) return
        capturing = true
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "outfit_person_${SystemClock.elapsedRealtime()}.jpg")
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) = latestCaptured(Uri.fromFile(file))
                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    countdown.reset()
                }
            }
        )
    }

    DisposableEffect(lensFacing) {
        val executor = Executors.newSingleThreadExecutor()
        val detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build()
        )
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { it.setAnalyzer(executor, PoseAnalyzer(detector) { result -> mainExecutor.execute { check = result } }) }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture, analysis)
            }.onFailure { latestUnavailable() }
        }, mainExecutor)
        onDispose {
            analysis.clearAnalyzer()
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            detector.close()
            executor.shutdown()
        }
    }

    // Drives the 3-second countdown from the latest check; any failing check resets it
    val latestCheck by rememberUpdatedState(check)
    LaunchedEffect(Unit) {
        while (true) {
            val next = countdown.onFrame(latestCheck.ready && !capturing, SystemClock.elapsedRealtime())
            countdownState = next
            if (next == CountdownState.Fire) capture()
            delay(TICK_MILLIS)
        }
    }

    Box(Modifier.fillMaxSize().background(WearonColors.Ink)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        BodyGuide(Modifier.fillMaxSize())

        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "닫기", tint = WearonColors.White)
                }
                Spacer(Modifier.weight(1f))
            }
            GuideChip(check.guideText)
        }

        (countdownState as? CountdownState.Counting)?.let { counting ->
            Text(
                "${counting.secondsLeft}",
                fontSize = 96.sp,
                fontWeight = FontWeight.Black,
                color = WearonColors.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip(OutfitTryOnCopy.CHIP_FRONTAL, check.frontal)
                StatusChip(OutfitTryOnCopy.CHIP_BRIGHTNESS, check.bright)
                StatusChip(OutfitTryOnCopy.CHIP_FULL_BODY, check.fullBody)
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutfitCollage(pieces, Modifier.size(width = 56.dp, height = 70.dp))
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(WearonColors.White)
                        .border(4.dp, WearonColors.GuideLavender, CircleShape)
                        .clickable(enabled = !capturing) { capture() }
                        .semantics { contentDescription = "촬영" }
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                        countdown.reset()
                    },
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(Icons.Filled.Cameraswitch, contentDescription = "카메라 전환", tint = WearonColors.White)
                }
            }
        }
    }
}

@Composable
private fun GuideChip(text: String) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = WearonColors.Ink,
        modifier = Modifier
            .clip(WearonShapes.Pill)
            .background(WearonColors.White)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** "정면"·"밝기"·"전신": mint + ✓ when the check passes, white + — when not. */
@Composable
private fun StatusChip(label: String, ok: Boolean) {
    Text(
        if (ok) "$label ✓" else "$label —",
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = WearonColors.Ink,
        modifier = Modifier
            .clip(WearonShapes.Pill)
            .background(if (ok) WearonColors.CheckMint else WearonColors.White)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    )
}

/** Dashed body silhouette (head, torso, legs) that shows where a full, front-facing body should stand. */
@Composable
private fun BodyGuide(modifier: Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
        val color = WearonColors.GuideLavender
        val centerX = size.width / 2
        val top = size.height * 0.14f
        val bottom = size.height * 0.80f
        val bodyHeight = bottom - top
        val headRadius = bodyHeight * 0.065f
        drawCircle(color, headRadius, Offset(centerX, top + headRadius), style = stroke)
        val torsoTop = top + headRadius * 2 + bodyHeight * 0.02f
        val torsoWidth = bodyHeight * 0.26f
        val torsoHeight = bodyHeight * 0.36f
        drawRoundRect(
            color, Offset(centerX - torsoWidth / 2, torsoTop), Size(torsoWidth, torsoHeight),
            CornerRadius(torsoWidth * 0.25f), style = stroke
        )
        val legTop = torsoTop + torsoHeight
        val legWidth = torsoWidth * 0.42f
        val legHeight = bottom - legTop
        listOf(centerX - torsoWidth / 2 + torsoWidth * 0.04f, centerX + torsoWidth / 2 - torsoWidth * 0.04f - legWidth)
            .forEach { left ->
                drawRoundRect(
                    color, Offset(left, legTop), Size(legWidth, legHeight),
                    CornerRadius(legWidth * 0.3f), style = stroke
                )
            }
    }
}
