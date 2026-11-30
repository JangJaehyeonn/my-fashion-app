package com.fashionapp.ui.purchase

import androidx.compose.ui.graphics.Color
import com.fashionapp.data.model.PurchaseCheckResult
import com.fashionapp.ui.theme.WearonColors

/**
 * FR-33: what the 1080×1350 share card shows. Built from the server result only.
 * Never holds a nickname, login id, other closet photos or the price the user typed in.
 */
data class ShareCardContent(
    val title: String,
    val plusText: String,
    val plusUnit: String,
    val comboChangeText: String,
    val verdict: VerdictStyle?,
    /** "한 번 입을 때 약 N원 …" only when the server sent costPerWear; null otherwise (no pending message). */
    val costPerWearText: String?,
    val logo: String
)

object ShareCardFormatter {

    const val WIDTH = 1080
    const val HEIGHT = 1350
    const val LOGO = "WEARON"
    const val PLUS_UNIT = "코디"

    fun from(result: PurchaseCheckResult): ShareCardContent {
        val ui = PurchaseResultFormatter.format(result, emptyMap())
        return ShareCardContent(
            title = ui.title,
            plusText = ui.plusText,
            plusUnit = PLUS_UNIT,
            comboChangeText = ui.comboChangeText,
            verdict = ui.verdict,
            costPerWearText = ui.costPerWearText.takeIf { ui.hasCostPerWear },
            logo = LOGO
        )
    }
}

/** FR-18 verdict colors, shared by the result screen card and the FR-33 share card. */
object VerdictColors {

    /** Card background to text color. */
    fun card(tone: VerdictCardTone): Pair<Color, Color> = when (tone) {
        VerdictCardTone.BEIGE -> WearonColors.Beige to WearonColors.Ink
        VerdictCardTone.INK -> WearonColors.Ink to WearonColors.White
        VerdictCardTone.WHITE -> WearonColors.White to WearonColors.Ink
    }

    /** Badge background to badge text color. */
    fun badge(tone: VerdictBadgeTone): Pair<Color, Color> = when (tone) {
        VerdictBadgeTone.BROWN -> WearonColors.Accent to WearonColors.White
        VerdictBadgeTone.WHITE -> WearonColors.White to WearonColors.Ink
        VerdictBadgeTone.LIGHT_BEIGE -> WearonColors.Beige to WearonColors.Ink
    }
}
