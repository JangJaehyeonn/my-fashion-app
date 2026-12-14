package com.fashionapp.ui.home

import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.CollagePiece

/** FR-48 "아바타가 옷 갈아입는 중 {k} / {M}": [done] fittings finished out of [total]. */
data class AvatarProgress(val done: Int, val total: Int) {
    val text: String get() = AvatarMemeFormatter.progressText(done, total)
}

/** FR-48: fewer avatar fittings left this week ([remaining]) than recorded days ([days]); asked before starting. */
data class AvatarShortage(val remaining: Int, val days: Int) {
    val text: String get() = AvatarMemeFormatter.shortageText(remaining)
}

/**
 * FR-48 avatar meme cards: the FR-43 week / situation cards with the user's avatar wearing each outfit.
 * Only the try-on result images are added; the avatar's height, weight or body words never reach the card.
 */
object AvatarMemeFormatter {

    const val MAKE_WEEK = "아바타로 만들기"
    const val CHOICE_COLLAGE = "코디 그림"
    const val CHOICE_AVATAR = "아바타로"
    const val SHORTAGE_MAKE = "그만큼 만들기"
    const val SHORTAGE_COLLAGE = "코디 그림 카드로"

    /** The kinds the avatar can wear, in board order; only the first piece of each kind goes on (FR-45 rule). */
    val WEARABLE_ORDER = listOf(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)

    /** The day's pieces the avatar wears: the first outer, top, bottom and shoes (bags and the rest are left out). */
    fun wearablePieces(pieces: List<CollagePiece>): List<CollagePiece> =
        WEARABLE_ORDER.mapNotNull { kind -> pieces.firstOrNull { it.category == kind } }

    /** How many days get an avatar: all of them, or only as many as the fittings left (unknown = all). */
    fun daysToMake(days: Int, remaining: Int?): Int =
        if (remaining == null) days else remaining.coerceIn(0, days)

    /** The progress line shows the day being made: "아바타가 옷 갈아입는 중 2 / 5". */
    fun progressText(done: Int, total: Int): String =
        "아바타가 옷 갈아입는 중 ${(done + 1).coerceAtMost(total)} / $total"

    fun shortageText(remaining: Int): String =
        "이번 주 아바타 입혀보기가 ${remaining}회 남아 ${remaining}일만 만들 수 있어요"

    /**
     * The avatar week card: each recorded day shows its avatar result ([photos], same order as the cells);
     * a day without one (failed or not made) keeps its collage. No summary cell, so the days stay the same size.
     */
    fun week(collage: OutfitShareContent.Week, photos: List<String?>): OutfitShareContent.Week = collage.copy(
        cells = collage.cells.mapIndexed { index, cell -> cell.copy(photo = photos.getOrNull(index)) },
        summaryCellText = null,
        avatar = true
    )

    /** The avatar situation card: the avatar result in place of the collage, same title and piece names. */
    fun situation(collage: OutfitShareContent.Situation, photo: String): OutfitShareContent.Situation =
        collage.copy(photo = photo, avatar = true)
}
