package com.fashionapp.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.fashionapp.ui.theme.WearonBrushes
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/**
 * FR-41 filled primary button ('살래요', '옷 등록하기', '로그인' …): pill shape with ButtonGradient and white text.
 * Disabled: Line background with SubText text.
 */
@Composable
fun GradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val fill = if (enabled) WearonBrushes.Button else SolidColor(WearonColors.Line)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = WearonShapes.Pill,
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = WearonColors.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = WearonColors.SubText
        ),
        modifier = modifier.clip(WearonShapes.Pill).background(fill),
        content = content
    )
}
