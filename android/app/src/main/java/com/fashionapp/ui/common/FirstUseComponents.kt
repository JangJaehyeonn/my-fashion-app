package com.fashionapp.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/** FR-39: brown info icon + "신발을 1벌 등록하면 코디를 만들 수 있어요". Tapping opens the register menu. */
@Composable
fun ComboHintRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = WearonColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Accent)
    }
}

/** FR-39: a failed load is never shown as "nothing there": a notice and "다시 시도". */
@Composable
fun LoadFailedNotice(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(message, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 44.dp),
            shape = WearonShapes.Image,
            border = BorderStroke(1.dp, WearonColors.Ink)
        ) {
            Text(RETRY, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Ink)
        }
    }
}

/** FR-39 (FR-32 behavior): outlined "샘플 옷장으로 먼저 써보기". */
@Composable
fun SampleClosetButton(isCreating: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isCreating,
        modifier = modifier.heightIn(min = 48.dp),
        shape = WearonShapes.Card,
        border = BorderStroke(1.dp, WearonColors.Ink),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = WearonColors.White, contentColor = WearonColors.Ink)
    ) {
        if (isCreating) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            if (isCreating) ComboHint.SAMPLE_CREATING else ComboHint.SAMPLE_BUTTON,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

const val RETRY = "다시 시도"
