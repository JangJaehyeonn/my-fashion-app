package com.fashionapp.ui.home

import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ShareCardCreatedRequest
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.WearWeek
import com.fashionapp.data.model.WearWeekPiece
import com.fashionapp.ui.common.CollagePiece
import java.time.DayOfWeek
import java.time.LocalDate

/** FR-43 card kinds; the name is the SHARE_CARD_CREATED kind. */
enum class ShareKind { WEEK, SITUATION }

/** FR-43 card sizes; the name is the SHARE_CARD_CREATED ratio. Story stretches the same content vertically. */
enum class ShareRatio(val label: String, val width: Int, val height: Int) {
    FEED("피드 4:5", 1080, 1350),
    STORY("스토리 9:16", 1080, 1920)
}

/** One recorded day on the week card: "월"…"일" and that day's pieces drawn as an FR-40 collage. */
data class ShareDayCell(val dayLabel: String, val pieces: List<CollagePiece>)

/**
 * FR-43: what an outfit share card shows. Built from server values only; never holds a nickname,
 * location or weather. Photos are only drawn ([CollagePiece.image]); [printedTexts] lists every text on the card.
 */
sealed interface OutfitShareContent {
    val kind: ShareKind
    val title: String
    val logo: String

    fun withTitle(title: String): OutfitShareContent
    fun printedTexts(): List<String>

    data class Week(
        override val title: String,
        val periodText: String,
        val cells: List<ShareDayCell>,
        /** HeroGradient last cell "옷 N벌로 M일", only when 5 or fewer days were recorded. */
        val summaryCellText: String?,
        val footerText: String,
        override val logo: String
    ) : OutfitShareContent {
        override val kind get() = ShareKind.WEEK
        override fun withTitle(title: String) = copy(title = title)
        override fun printedTexts(): List<String> =
            listOfNotNull(title, periodText, summaryCellText, footerText, logo) + cells.map { it.dayLabel }
    }

    data class Situation(
        override val title: String,
        val chipText: String,
        val pieces: List<CollagePiece>,
        val namesText: String,
        override val logo: String
    ) : OutfitShareContent {
        override val kind get() = ShareKind.SITUATION
        override fun withTitle(title: String) = copy(title = title)
        override fun printedTexts(): List<String> = listOf(chipText, title, namesText, logo)
    }
}

object OutfitShareFormatter {

    const val MIN_WEEK_DAYS = 3
    const val MAX_TITLE_LENGTH = 12
    /** With 6 or 7 recorded days the 3-column grid is full, so the summary cell is left out. */
    const val MAX_DAYS_WITH_SUMMARY_CELL = 5
    const val WEEK_TITLE = "이번 주 코디"
    const val SITUATION_CHIP = "내 옷장에서 고른"
    const val LOGO = "WEARON"

    private val DAY_LABELS = mapOf(
        DayOfWeek.MONDAY to "월", DayOfWeek.TUESDAY to "화", DayOfWeek.WEDNESDAY to "수",
        DayOfWeek.THURSDAY to "목", DayOfWeek.FRIDAY to "금", DayOfWeek.SATURDAY to "토", DayOfWeek.SUNDAY to "일"
    )

    // Same order as the look cards: outer, top, bottom, shoes, etc.
    private val PIECE_ORDER = listOf(
        ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES, ClothesCategory.ETC
    )

    fun canMakeWeekCard(recordedDays: Int): Boolean = recordedDays >= MIN_WEEK_DAYS

    /** "이번 주 기록 N일 · {3−N}일 더 기록하면 주간 카드를 만들 수 있어요" */
    fun weekGuide(recordedDays: Int): String {
        val days = recordedDays.coerceAtLeast(0)
        return "이번 주 기록 ${days}일 · ${MIN_WEEK_DAYS - days}일 더 기록하면 주간 카드를 만들 수 있어요"
    }

    fun footerText(distinctClothes: Int, recordedDays: Int) = "옷 ${distinctClothes}벌로 ${recordedDays}일 돌려 입었어요"

    fun summaryCellText(distinctClothes: Int, recordedDays: Int) = "옷 ${distinctClothes}벌로 ${recordedDays}일"

    /** "M.D – M.D" from the server's start and end; empty when unreadable. */
    fun periodText(start: String, end: String): String {
        val from = runCatching { LocalDate.parse(start) }.getOrNull() ?: return ""
        val to = runCatching { LocalDate.parse(end) }.getOrNull() ?: return ""
        return "${from.monthValue}.${from.dayOfMonth} – ${to.monthValue}.${to.dayOfMonth}"
    }

    fun week(week: WearWeek): OutfitShareContent.Week {
        val cells = week.days.filter { it.clothes.isNotEmpty() }.map { day ->
            ShareDayCell(dayLabel(day.date), day.clothes.sortedBy(::orderOf).map(::toPiece))
        }
        return OutfitShareContent.Week(
            title = WEEK_TITLE,
            periodText = periodText(week.start, week.end),
            cells = cells,
            summaryCellText = summaryCellText(week.distinctClothesCount, week.recordedDays)
                .takeIf { week.recordedDays <= MAX_DAYS_WITH_SUMMARY_CELL },
            footerText = footerText(week.distinctClothesCount, week.recordedDays),
            logo = LOGO
        )
    }

    fun situation(look: LookCard, situation: Situation): OutfitShareContent.Situation {
        val pieces = look.collagePieces()
        return OutfitShareContent.Situation(
            title = situationTitle(situation),
            chipText = SITUATION_CHIP,
            pieces = pieces,
            namesText = pieces.joinToString(" · ") { it.name },
            logo = LOGO
        )
    }

    fun situationTitle(situation: Situation) = "${situation.label} 코디"

    /** One line, at most 12 characters. */
    fun cleanTitle(input: String): String = input.replace(Regex("[\\r\\n]+"), " ").take(MAX_TITLE_LENGTH)

    /** SHARE_CARD_CREATED body: kind, ratio and (week card only) recordedDays. */
    fun event(kind: ShareKind, ratio: ShareRatio, recordedDays: Int?) =
        ShareCardCreatedRequest(kind = kind.name, ratio = ratio.name, recordedDays = recordedDays)

    private fun dayLabel(date: String): String =
        runCatching { DAY_LABELS.getValue(LocalDate.parse(date).dayOfWeek) }.getOrDefault("")

    private fun orderOf(piece: WearWeekPiece): Int =
        PIECE_ORDER.indexOf(piece.category).let { if (it < 0) PIECE_ORDER.size else it }

    private fun toPiece(piece: WearWeekPiece) = CollagePiece(
        key = piece.id,
        category = piece.category,
        name = piece.name?.takeIf { it.isNotBlank() } ?: (piece.category?.label ?: "옷"),
        image = piece.imageUrl
    )
}
