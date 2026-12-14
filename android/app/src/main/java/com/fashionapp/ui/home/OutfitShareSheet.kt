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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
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
 * FR-48: with an avatar, "아바타로 만들기" (week) or "코디 그림 / 아바타로" (situation) and the making progress.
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

    sheet.shortage?.let { ShortageDialog(shortage = it, viewModel = viewModel) }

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
            if (sheet.canUseAvatar) {
                Spacer(Modifier.height(10.dp))
                AvatarChoice(sheet = sheet, viewModel = viewModel)
            }
            Spacer(Modifier.height(14.dp))
            val progress = sheet.progress
            if (progress != null) {
                AvatarProgressBox(progress = progress, ratio = sheet.ratio)
            } else {
                PreviewBox(preview = preview, ratio = sheet.ratio)
            }
            Spacer(Modifier.height(16.dp))
            GradientButton(
                onClick = share,
                enabled = preview != null && !sharing && !sheet.isMakingAvatar,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("공유하기", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RatioChoice(selected: ShareRatio, onSelect: (ShareRatio) -> Unit) =
    PillChoice(ShareRatio.entries.map { it.label }, ShareRatio.entries.indexOf(selected)) { onSelect(ShareRatio.entries[it]) }

/** Pill buttons (44dp), one selected. */
@Composable
private fun PillChoice(labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            val isSelected = index == selectedIndex
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(WearonShapes.Pill)
                    .background(if (isSelected) WearonColors.Ink else WearonColors.White)
                    .border(1.dp, if (isSelected) WearonColors.Ink else WearonColors.Line, WearonShapes.Pill)
                    .clickable(role = Role.RadioButton) { onSelect(index) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) WearonColors.White else WearonColors.Ink
                )
            }
        }
    }
}

/**
 * FR-48: "아바타로 만들기" on the week card before the avatars are made, then "코디 그림 / 아바타로"
 * (the situation card shows the choice from the start).
 */
@Composable
private fun AvatarChoice(sheet: ShareSheet, viewModel: OutfitShareViewModel) {
    val weekNotMade = sheet.collage is OutfitShareContent.Week && sheet.avatarContent == null
    if (weekNotMade) {
        OutlinedButton(
            onClick = viewModel::chooseAvatar,
            enabled = !sheet.isMakingAvatar,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text(AvatarMemeFormatter.MAKE_WEEK, fontSize = 15.sp, color = WearonColors.Ink)
        }
    } else {
        PillChoice(
            labels = listOf(AvatarMemeFormatter.CHOICE_COLLAGE, AvatarMemeFormatter.CHOICE_AVATAR),
            selectedIndex = if (sheet.content.avatar) 1 else 0
        ) { index -> if (index == 1) viewModel.chooseAvatar() else viewModel.chooseCollage() }
    }
}

/** "아바타가 옷 갈아입는 중 k / M": one small box per day, filled as each fitting finishes. */
@Composable
private fun AvatarProgressBox(progress: AvatarProgress, ratio: ShareRatio) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .height(360.dp)
                .aspectRatio(ratio.width / ratio.height.toFloat())
                .clip(WearonShapes.Image)
                .background(WearonColors.TintLavender)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp, color = WearonColors.Accent)
            Spacer(Modifier.height(14.dp))
            Text(
                progress.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = WearonColors.Ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(progress.total) { index ->
                    Box(
                        Modifier
                            .size(width = 14.dp, height = 18.dp)
                            .clip(WearonShapes.Pill)
                            .background(if (index < progress.done) WearonColors.Accent else WearonColors.White)
                    )
                }
            }
        }
    }
}

/** "이번 주 아바타 입혀보기가 N회 남아 N일만 만들 수 있어요" / "그만큼 만들기" / "코디 그림 카드로". */
@Composable
private fun ShortageDialog(shortage: AvatarShortage, viewModel: OutfitShareViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::declineShortage,
        text = { Text(shortage.text, fontSize = 15.sp, color = WearonColors.Ink) },
        confirmButton = {
            TextButton(onClick = viewModel::confirmShortage, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(AvatarMemeFormatter.SHORTAGE_MAKE, color = WearonColors.Ink, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::declineShortage, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(AvatarMemeFormatter.SHORTAGE_COLLAGE, color = WearonColors.SubText)
            }
        },
        containerColor = WearonColors.White
    )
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
