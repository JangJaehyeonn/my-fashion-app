package com.fashionapp.ui.home

import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ShareCardCreatedRequest
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.WearWeek
import com.fashionapp.data.model.WearWeekPiece
import com.fashionapp.ui.common.CollagePiece
import java.time.DayOfWeek
import java.time.LocalDate

/** FR-43 card kinds (FR-48: the avatar meme cards); the name is the SHARE_CARD_CREATED kind. */
enum class ShareKind { WEEK, SITUATION, AVATAR_WEEK, AVATAR_SITUATION }

/** FR-43 card sizes; the name is the SHARE_CARD_CREATED ratio. Story stretches the same content vertically. */
enum class ShareRatio(val label: String, val width: Int, val height: Int) {
    FEED("피드 4:5", 1080, 1350),
    STORY("스토리 9:16", 1080, 1920)
}

/**
 * One recorded day on the week card: "월"…"일" and that day's pieces drawn as an FR-40 collage.
 * FR-48: [photo] is that day's avatar try-on result (Coil model) drawn instead of the collage; null = the collage.
 */
data class ShareDayCell(val dayLabel: String, val pieces: List<CollagePiece>, val photo: Any? = null)

/**
 * FR-43: what an outfit share card shows. Built from server values only; never holds a nickname,
 * location or weather. Photos are only drawn ([CollagePiece.image]); [printedTexts] lists every text on the card.
 */
sealed interface OutfitShareContent {
    val kind: ShareKind
    val title: String
    val logo: String
    /** FR-48: an avatar meme card (avatar try-on results instead of collages). */
    val avatar: Boolean

    fun withTitle(title: String): OutfitShareContent
    fun printedTexts(): List<String>

    data class Week(
        override val title: String,
        val periodText: String,
        val cells: List<ShareDayCell>,
        /** HeroGradient last cell "옷 N벌로 M일", only when 5 or fewer days were recorded. */
        val summaryCellText: String?,
        val footerText: String,
        override val logo: String,
        override val avatar: Boolean = false
    ) : OutfitShareContent {
        override val kind get() = if (avatar) ShareKind.AVATAR_WEEK else ShareKind.WEEK
        override fun withTitle(title: String) = copy(title = title)
        override fun printedTexts(): List<String> =
            listOfNotNull(title, periodText, summaryCellText, footerText, logo) + cells.map { it.dayLabel }
    }

    data class Situation(
        override val title: String,
        val chipText: String,
        val pieces: List<CollagePiece>,
        val namesText: String,
        override val logo: String,
        /** FR-45: the try-on result image (Coil model) drawn in place of the collage; null = the collage. */
        val photo: Any? = null,
        override val avatar: Boolean = false
    ) : OutfitShareContent {
        override val kind get() = if (avatar) ShareKind.AVATAR_SITUATION else ShareKind.SITUATION
        override fun withTitle(title: String) = copy(title = title)
        override fun printedTexts(): List<String> = listOf(chipText, title, namesText, logo)
    }
}

/** A rectangle on the share card bitmap, in pixels. */
data class CardBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * FR-43: where the collage goes on each card. Pure so the story proportions can be unit tested.
 * Story 9:16 lets the collage grow to fill the card height; feed 4:5 keeps its original layout.
 */
object OutfitShareLayout {

    const val MARGIN = 64f
    const val GAP = 18f
    const val GRID_COLUMNS = 3
    /** Piece names under the situation collage: up to two lines, then an ellipsis. */
    const val NAMES_MAX_LINES = 2
    /** Story cards fill at least this share of the card height with the collage. */
    const val STORY_MIN_COLLAGE_SHARE = 0.6f

    private const val WEEK_GRID_TOP = 190f
    private const val WEEK_GRID_BOTTOM_INSET = 170f
    /** Feed cells never get taller than this times their width (original feed layout). */
    private const val FEED_MAX_CELL_ASPECT = 1.9f
    private const val SITUATION_TOP = 300f
    private const val SITUATION_BOTTOM_INSET = 200f

    /** Cells of the week grid (recorded days, then the summary cell), row by row. */
    fun weekCells(ratio: ShareRatio, cellCount: Int): List<CardBox> {
        val width = ratio.width.toFloat()
        val rows = ((cellCount + GRID_COLUMNS - 1) / GRID_COLUMNS).coerceAtLeast(1)
        val gridBottom = ratio.height - WEEK_GRID_BOTTOM_INSET
        val cellWidth = (width - MARGIN * 2 - GAP * (GRID_COLUMNS - 1)) / GRID_COLUMNS
        val fill = (gridBottom - WEEK_GRID_TOP - GAP * (rows - 1)) / rows
        val cellHeight = if (ratio == ShareRatio.STORY) fill else minOf(fill, cellWidth * FEED_MAX_CELL_ASPECT)
        return (0 until cellCount).map { index ->
            val left = MARGIN + (index % GRID_COLUMNS) * (cellWidth + GAP)
            val top = WEEK_GRID_TOP + (index / GRID_COLUMNS) * (cellHeight + GAP)
            CardBox(left, top, left + cellWidth, top + cellHeight)
        }
    }

    /** Beige collage area of the situation card. */
    fun situationCollage(ratio: ShareRatio): CardBox =
        CardBox(MARGIN, SITUATION_TOP, ratio.width - MARGIN, ratio.height - SITUATION_BOTTOM_INSET)

    /** Share of the card height covered by [boxes], from the topmost top to the lowest bottom. */
    fun heightShare(ratio: ShareRatio, boxes: List<CardBox>): Float {
        if (boxes.isEmpty()) return 0f
        return (boxes.maxOf { it.bottom } - boxes.minOf { it.top }) / ratio.height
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

    const val TRY_ON_TITLE = "입어본 코디"

    /**
     * FR-45: the situation card with the try-on result image instead of the collage. The image leaves the device
     * only when the user shares the card. Without a situation (picked from the closet) the title is "입어본 코디".
     */
    fun tryOn(pieces: List<CollagePiece>, resultImage: Any, situation: Situation?) = OutfitShareContent.Situation(
        title = situation?.let(::situationTitle) ?: TRY_ON_TITLE,
        chipText = SITUATION_CHIP,
        pieces = pieces,
        namesText = pieces.joinToString(" · ") { it.name },
        logo = LOGO,
        photo = resultImage
    )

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
