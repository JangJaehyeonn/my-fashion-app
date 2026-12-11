package com.fashionapp.ui.closet

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/** FR-44 register review: each photo with the "다듬은 사진 / 원본" toggle, then "등록하기". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RegisterReviewSheet(
    review: RegisterReview,
    onChoose: (index: Int, useCleaned: Boolean) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onCancel, containerColor = WearonColors.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (review.preparing) {
                Preparing(text = PhotoCleanupTexts.preparing(review.prepared + 1, review.total))
                return@Column
            }
            Text(PhotoCleanupTexts.REVIEW_TITLE, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(review.items) { index, item ->
                    ReviewPhoto(item = item, onChoose = { onChoose(index, it) })
                }
            }
            GradientButton(onClick = onConfirm, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(PhotoCleanupTexts.register(review.items.size), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ReviewPhoto(item: ReviewItem, onChoose: (Boolean) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BytesImage(bytes = item.upload.bytes, width = 200.dp, height = 250.dp)
        val notice = item.notice
        if (notice != null) {
            Text(notice, fontSize = 12.sp, color = WearonColors.SubText, textAlign = TextAlign.Center,
                modifier = Modifier.size(width = 200.dp, height = 44.dp).padding(top = 12.dp))
        } else {
            CleanedOriginalToggle(useCleaned = item.useCleaned, onChoose = onChoose, modifier = Modifier.size(width = 200.dp, height = 44.dp))
        }
    }
}

/** FR-44 2-way toggle "다듬은 사진 / 원본" (each half at least 44dp high). */
@Composable
internal fun CleanedOriginalToggle(useCleaned: Boolean, onChoose: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(WearonShapes.Pill).border(1.dp, WearonColors.Line, WearonShapes.Pill)
    ) {
        ToggleHalf(PhotoCleanupTexts.CLEANED, selected = useCleaned, onClick = { onChoose(true) }, modifier = Modifier.weight(1f))
        ToggleHalf(PhotoCleanupTexts.ORIGINAL, selected = !useCleaned, onClick = { onChoose(false) }, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ToggleHalf(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(WearonShapes.Pill)
            .background(if (selected) WearonColors.Ink else WearonColors.White)
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) WearonColors.White else WearonColors.Ink
        )
    }
}

/** FR-44 "사진 다듬기" on the detail screen: before / after and "이 사진으로 바꾸기". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoCleanupSheet(state: PhotoCleanupState, onReplace: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = WearonColors.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state) {
                PhotoCleanupState.Preparing -> Preparing(PhotoCleanupTexts.PREPARING_ONE)
                is PhotoCleanupState.Failed -> {
                    Text(state.message, fontSize = 14.sp, color = WearonColors.SubText, textAlign = TextAlign.Center)
                    CloseButton(onDismiss)
                }
                is PhotoCleanupState.Ready -> {
                    Text(PhotoCleanupTexts.COMPARE_TITLE, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Labeled(PhotoCleanupTexts.BEFORE) { BytesImage(state.before, 140.dp, 175.dp) }
                        Labeled(PhotoCleanupTexts.AFTER) { BytesImage(state.after.bytes, 140.dp, 175.dp) }
                    }
                    GradientButton(
                        onClick = onReplace,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        Text(if (state.saving) PhotoCleanupTexts.SAVING else PhotoCleanupTexts.REPLACE, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        content()
        Text(label, fontSize = 12.sp, color = WearonColors.SubText)
    }
}

@Composable
private fun CloseButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = WearonShapes.Pill,
        border = BorderStroke(1.5.dp, WearonColors.Primary),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
        Text(PhotoCleanupTexts.CLOSE, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Accent)
    }
}

@Composable
private fun Preparing(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
        Text(text, fontSize = 14.sp, color = WearonColors.Ink, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Shows encoded image bytes on the photo background (transparent parts show the beige). */
@Composable
private fun BytesImage(bytes: ByteArray, width: Dp, height: Dp) {
    val bitmap: ImageBitmap? = remember(bytes) {
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
    }
    Box(
        modifier = Modifier.size(width = width, height = height).clip(WearonShapes.Image).background(WearonColors.Beige),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(height))
        }
    }
}
