package com.fashionapp.ui.closet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonBrushes
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/** FR-42 "다음에 등록하면 좋은 옷" card under the summary row. */
@Composable
internal fun NextBestCard(rows: List<NextBestRow>, onRowClick: (ClothesCategory) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(WearonShapes.Card)
                .background(WearonColors.White)
                .border(1.dp, WearonColors.Line, WearonShapes.Card)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(NextBestRow.TITLE, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Spacer(Modifier.height(2.dp))
            Text(NextBestRow.SUBTITLE, fontSize = 12.sp, color = WearonColors.SubText)
            Spacer(Modifier.height(6.dp))
            rows.forEach { row -> NextBestRowItem(row, onClick = { onRowClick(row.category) }) }
        }
        Spacer(Modifier.height(6.dp))
        Text(NextBestRow.FOOTNOTE, fontSize = 11.sp, color = WearonColors.SubText, lineHeight = 15.sp)
    }
}

@Composable
private fun NextBestRowItem(row: NextBestRow, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClickLabel = "${row.category.label} 등록하기", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(WearonShapes.Image).background(WearonColors.TintLavender),
            contentAlignment = Alignment.Center
        ) {
            Text(row.category.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = WearonColors.Accent)
        }
        Spacer(Modifier.width(12.dp))
        Text(row.label, fontSize = 14.sp, color = WearonColors.Ink, modifier = Modifier.weight(1f))
        Text(row.plusText, fontSize = 15.sp, fontWeight = FontWeight.Black, color = WearonColors.Accent)
    }
}

/** FR-42 sheet after a registration: +N on the hero gradient, or a "+0" line with the missing kinds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RegisterRewardSheet(
    reward: RegisterReward,
    onDismiss: () -> Unit,
    onShowOutfits: () -> Unit,
    onRegisterMore: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = WearonColors.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AsyncImage(
                model = reward.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(width = 96.dp, height = 120.dp).clip(WearonShapes.Image).background(WearonColors.Beige)
            )
            Text(reward.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink, textAlign = TextAlign.Center)
            if (reward.gained) GainCard(reward) else NoGain(reward)
            GradientButton(onClick = onShowOutfits, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(RegisterReward.SHOW_OUTFITS, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onRegisterMore,
                shape = WearonShapes.Pill,
                border = BorderStroke(1.5.dp, WearonColors.Primary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Text(RegisterReward.REGISTER_MORE, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Accent)
            }
        }
    }
}

@Composable
private fun GainCard(reward: RegisterReward) {
    // ui-spec FR-41: only Ink on the hero gradient
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonBrushes.Hero)
            .padding(vertical = 20.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(reward.plusText, fontSize = 48.sp, fontWeight = FontWeight.Black, color = WearonColors.Ink)
        Text(reward.gainedText, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.height(4.dp))
        Text(reward.countsText, fontSize = 13.sp, color = WearonColors.Ink)
    }
}

@Composable
private fun NoGain(reward: RegisterReward) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(reward.noGainText, fontSize = 14.sp, color = WearonColors.Ink, textAlign = TextAlign.Center)
        reward.missingText?.let { text ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, contentDescription = null, tint = WearonColors.Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(text, fontSize = 13.sp, color = WearonColors.Accent)
            }
        }
    }
}
