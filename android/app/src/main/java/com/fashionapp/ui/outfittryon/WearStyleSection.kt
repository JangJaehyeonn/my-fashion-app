package com.fashionapp.ui.outfittryon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/**
 * FR-50 '입는 방식': three chip rows (상의 / 소매 / 바지), 44dp chips, nothing chosen by default, tapping the chosen
 * chip again clears it. Groups that do not fit the picked pieces are dimmed and cannot be tapped.
 */
@Composable
fun WearStyleSection(
    style: WearStyle,
    enabledGroups: Set<StyleGroup>,
    onToggle: (StyleOption) -> Unit,
    styleText: StyleTextInput,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(OutfitTryOnCopy.STYLE_TITLE, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        // FR-51: '말로 정하기' above the chips
        StyleTextRow(styleText)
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

/** FR-51 '말로 정하기' row: what it shows and what it calls (built from [OutfitTryOnState] by the screen). */
class StyleTextInput(
    val text: String,
    val notice: String?,
    val canApply: Boolean,
    val isResolving: Boolean,
    val onTextChange: (String) -> Unit,
    val onApply: () -> Unit
)

/**
 * One-line input (max 60 characters) + "적용". The result goes on the chips below; a faint line under the input
 * says when the sentence was not understood.
 */
@Composable
private fun StyleTextRow(input: StyleTextInput) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input.text,
                onValueChange = input.onTextChange,
                placeholder = { Text(OutfitTryOnCopy.STYLE_TEXT_HINT, fontSize = 13.sp, color = WearonColors.SubText) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.sp, color = WearonColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (input.canApply) input.onApply() }),
                shape = WearonShapes.Card,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = WearonColors.Ink,
                    unfocusedBorderColor = WearonColors.Line,
                    cursorColor = WearonColors.Ink,
                    focusedContainerColor = WearonColors.White,
                    unfocusedContainerColor = WearonColors.White
                ),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 56.dp)
                    .clip(WearonShapes.Card)
                    .background(if (input.canApply) WearonColors.Ink else WearonColors.Line)
                    .clickable(enabled = input.canApply, role = Role.Button, onClick = input.onApply)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (input.isResolving) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = WearonColors.White, strokeWidth = 2.dp)
                } else {
                    Text(
                        OutfitTryOnCopy.STYLE_TEXT_APPLY,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = WearonColors.White
                    )
                }
            }
        }
        input.notice?.let { Text(it, fontSize = 12.sp, color = WearonColors.SubText) }
    }
}

private const val DISABLED_ALPHA = 0.4f
