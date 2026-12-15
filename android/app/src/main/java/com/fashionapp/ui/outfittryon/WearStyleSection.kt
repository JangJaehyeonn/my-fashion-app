package com.fashionapp.ui.outfittryon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.theme.WearonColors

/**
 * FR-50 '입는 방식': three chip rows (상의 / 소매 / 바지), 44dp chips, nothing chosen by default, tapping the chosen
 * chip again clears it. Groups that do not fit the picked pieces are dimmed and cannot be tapped.
 */
@Composable
fun WearStyleSection(
    style: WearStyle,
    enabledGroups: Set<StyleGroup>,
    onToggle: (StyleOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(OutfitTryOnCopy.STYLE_TITLE, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        StyleGroup.entries.forEach { group ->
            val enabled = group in enabledGroups
            Row(
                Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    group.label,
                    fontSize = 13.sp,
                    color = WearonColors.SubText,
                    modifier = Modifier.width(44.dp)
                )
                StyleOption.of(group).forEach { option ->
                    StyleChip(option = option, chosen = style.isChosen(option), enabled = enabled, onClick = { onToggle(option) })
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }
}

@Composable
private fun StyleChip(option: StyleOption, chosen: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (chosen) WearonColors.Ink else WearonColors.White)
            .border(1.dp, if (chosen) WearonColors.Ink else WearonColors.Line, shape)
            .selectable(selected = chosen, enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            option.label,
            fontSize = 13.sp,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            color = if (chosen) WearonColors.White else WearonColors.Ink,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }
}

private const val DISABLED_ALPHA = 0.4f
