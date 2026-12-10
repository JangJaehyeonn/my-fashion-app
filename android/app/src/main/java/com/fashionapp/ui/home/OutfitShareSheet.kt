package com.fashionapp.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * FR-43 size sheet: title (one line, max 12), "피드 4:5" / "스토리 9:16", a preview of the real bitmap and "공유하기".
 * The card is drawn on the device; the share sheet gets a cache file uri only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutfitShareSheet(sheet: ShareSheet, viewModel: OutfitShareViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Photos depend on the pieces only, not on the title or the size
    val photosKey = remember(sheet.content) { sheet.content.withTitle("") }
    var photos by remember(photosKey) { mutableStateOf<Map<Any, Bitmap>?>(null) }
    var preview by remember(photosKey) { mutableStateOf<Bitmap?>(null) }
    var sharing by remember { mutableStateOf(false) }

    LaunchedEffect(photosKey) {
        photos = runCatching { OutfitShareRenderer.loadPhotos(context, sheet.content) }.getOrDefault(emptyMap())
    }
    LaunchedEffect(photos, sheet.content, sheet.ratio) {
        val loaded = photos ?: return@LaunchedEffect
        preview = withContext(Dispatchers.Default) { OutfitShareRenderer.render(sheet.content, sheet.ratio, loaded) }
    }

    val share: () -> Unit = {
        val card = preview
        if (card != null && !sharing) {
            sharing = true
            scope.launch {
                val opened = runCatching {
                    val uri = withContext(Dispatchers.IO) { OutfitShareRenderer.save(context, card) }
                    context.startActivity(OutfitShareRenderer.shareIntent(uri))
                }.isSuccess
                sharing = false
                if (opened) viewModel.onShared() else viewModel.onShareFailed()
            }
        }
    }

    ModalBottomSheet(onDismissRequest = viewModel::dismissSheet, containerColor = WearonColors.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("공유 카드 만들기", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = sheet.titleInput,
                onValueChange = viewModel::setTitle,
                singleLine = true,
                label = { Text("제목 (최대 ${OutfitShareFormatter.MAX_TITLE_LENGTH}자)") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            RatioChoice(selected = sheet.ratio, onSelect = viewModel::selectRatio)
            Spacer(Modifier.height(14.dp))
            PreviewBox(preview = preview, ratio = sheet.ratio)
            Spacer(Modifier.height(16.dp))
            GradientButton(
                onClick = share,
                enabled = preview != null && !sharing,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("공유하기", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RatioChoice(selected: ShareRatio, onSelect: (ShareRatio) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareRatio.entries.forEach { ratio ->
            val isSelected = ratio == selected
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(WearonShapes.Pill)
                    .background(if (isSelected) WearonColors.Ink else WearonColors.White)
                    .border(1.dp, if (isSelected) WearonColors.Ink else WearonColors.Line, WearonShapes.Pill)
                    .clickable(role = Role.RadioButton) { onSelect(ratio) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    ratio.label,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) WearonColors.White else WearonColors.Ink
                )
            }
        }
    }
}

@Composable
private fun PreviewBox(preview: Bitmap?, ratio: ShareRatio) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .height(360.dp)
                .aspectRatio(ratio.width / ratio.height.toFloat())
                .clip(WearonShapes.Image)
                .border(1.dp, WearonColors.Line, WearonShapes.Image),
            contentAlignment = Alignment.Center
        ) {
            if (preview == null) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            } else {
                Image(preview.asImageBitmap(), contentDescription = "공유 카드 미리보기", modifier = Modifier.fillMaxSize())
            }
        }
    }
}
