package com.fashionapp.ui.onboarding

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

// Same limit as the closet tab gallery picker
private const val MAX_PICK = 10

private val SlotShape = RoundedCornerShape(14.dp)

/** FR-22/FR-42: first-run onboarding shown until the closet has a top, a bottom and shoes (the first combo). */
@Composable
fun OnboardingScreen(
    onLater: () -> Unit,
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = MAX_PICK)
    ) { uris: List<Uri> ->
        viewModel.registerAll(uris.map { uri ->
            PickedPhoto(open = { context.contentResolver.openInputStream(uri) }, mimeType = context.contentResolver.getType(uri))
        })
    }

    fun pick() {
        if (state.canPick) galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun later() {
        viewModel.later()
        onLater()
    }

    BackHandler { later() }

    // FR-42: once top, bottom and shoes are all there, close the onboarding and open the 코디 tab
    LaunchedEffect(state.isComplete) {
        if (state.isComplete) onComplete()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = WearonColors.Ivory,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Text("WEARON", fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, color = WearonColors.Ink)
            Spacer(Modifier.height(32.dp))
            Text(state.title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = WearonColors.Ink, lineHeight = 30.sp)
            Spacer(Modifier.height(8.dp))
            Text(state.description, fontSize = 14.sp, color = WearonColors.SubText, lineHeight = 20.sp)
            Spacer(Modifier.height(24.dp))
            Text(
                state.progressText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = WearonColors.Accent,
                modifier = Modifier.semantics {
                    contentDescription = "${OnboardingState.GOAL}종류 중 ${state.progress}종류 등록"
                }
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                state.slots.forEach { slot ->
                    SlotCard(slot, enabled = state.canPick, onClick = ::pick, modifier = Modifier.weight(1f))
                }
            }
            state.uploadText?.let { text ->
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WearonColors.Accent)
                    Spacer(Modifier.width(10.dp))
                    Text(text, fontSize = 13.sp, color = WearonColors.Ink)
                }
            }
            state.hint?.let { hint ->
                Spacer(Modifier.height(16.dp))
                Text(
                    hint,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WearonColors.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(WearonShapes.Card)
                        .background(WearonColors.TintLavender)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            GradientButton(
                onClick = ::pick,
                enabled = state.canPick,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Text(state.primaryButtonText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            // FR-32: the sample closet, now a text button under the main button (FR-42)
            TextButton(
                onClick = viewModel::createSampleCloset,
                enabled = state.canUseSample,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                if (state.isCreatingSample) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WearonColors.Accent)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    state.sampleButtonText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.canUseSample || state.isCreatingSample) WearonColors.Accent else WearonColors.SubText
                )
            }
            TextButton(
                onClick = { later() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("나중에 하기", fontSize = 14.sp, color = WearonColors.SubText)
            }
        }
    }
}

/** One 3:4 slot: the registered photo with a purple check, or a dashed empty slot with "+" and the kind. */
@Composable
private fun SlotCard(slot: OnboardingSlot, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = slot.category.label
    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .clip(SlotShape)
            .background(if (slot.isFilled) WearonColors.Beige else WearonColors.White)
            .then(
                if (slot.isFilled) Modifier.semantics { contentDescription = "$label 등록됨" }
                else Modifier
                    .dashedSlotBorder()
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "$label 등록하기", onClick = onClick)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (slot.isFilled) {
            AsyncImage(
                model = slot.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(WearonColors.Primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = WearonColors.White, modifier = Modifier.size(14.dp))
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("+", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = WearonColors.Accent)
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Accent)
            }
        }
    }
}

private fun Modifier.dashedSlotBorder(): Modifier = drawWithContent {
    drawContent()
    val stroke = 1.5.dp.toPx()
    val inset = stroke / 2
    drawRoundRect(
        color = WearonColors.Accent,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(14.dp.toPx()),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    )
}
