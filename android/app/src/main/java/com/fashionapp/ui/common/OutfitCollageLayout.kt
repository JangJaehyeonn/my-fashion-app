package com.fashionapp.ui.common

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory

/**
 * FR-40: one piece drawn in the outfit collage.
 * [image] is any Coil model (url, bytes). [category] null or UNCLASSIFIED is laid out like ETC.
 */
data class CollagePiece(
    val key: String,
    val category: ClothesCategory?,
    val name: String,
    val image: Any?,
    val isNew: Boolean = false
)

/** A box as fractions (0..1) of the collage width and height. */
data class CollageRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** A piece with its box. The list from [OutfitCollageLayout.place] is in drawing order (first = bottom). */
data class PlacedPiece(val piece: CollagePiece, val rect: CollageRect)

/**
 * FR-40 flat-lay layout (ui-spec '코디 그림'). Depends only on the pieces' kinds and order:
 * no clock, no randomness, so the same outfit always looks the same.
 */
object OutfitCollageLayout {

    private enum class Slot { OUTER, TOP, BOTTOM, SHOES, ETC }

    // ui-spec percentages: with an outer
    private val WITH_OUTER = mapOf(
        Slot.OUTER to CollageRect(0.04f, 0.03f, 0.50f, 0.50f),
        Slot.TOP to CollageRect(0.55f, 0.05f, 0.95f, 0.33f),
        Slot.BOTTOM to CollageRect(0.57f, 0.38f, 0.93f, 0.96f),
        Slot.SHOES to CollageRect(0.08f, 0.68f, 0.48f, 0.88f),
        Slot.ETC to CollageRect(0.08f, 0.50f, 0.45f, 0.66f)
    )

    // ui-spec percentages: without an outer
    private val WITHOUT_OUTER = mapOf(
        Slot.TOP to CollageRect(0.04f, 0.04f, 0.50f, 0.45f),
        Slot.BOTTOM to CollageRect(0.55f, 0.04f, 0.95f, 0.92f),
        Slot.SHOES to CollageRect(0.05f, 0.68f, 0.50f, 0.90f),
        Slot.ETC to CollageRect(0.08f, 0.50f, 0.45f, 0.66f)
    )

    // Drawing order: big pieces first, small accessories last so their shadows sit on top
    private val DRAW_ORDER = listOf(Slot.BOTTOM, Slot.TOP, Slot.OUTER, Slot.SHOES, Slot.ETC)

    /** Gap between pieces that share one slot, as a fraction of the slot width. */
    private const val SHARED_GAP = 0.04f

    fun place(pieces: List<CollagePiece>): List<PlacedPiece> {
        val bySlot = pieces.groupBy { slotOf(it.category) }
        val boxes = if (bySlot.containsKey(Slot.OUTER)) WITH_OUTER else WITHOUT_OUTER
        return DRAW_ORDER.flatMap { slot ->
            val inSlot = bySlot[slot] ?: return@flatMap emptyList()
            val box = boxes.getValue(slot)
            inSlot.mapIndexed { index, piece -> PlacedPiece(piece, split(box, index, inSlot.size)) }
        }
    }

    private fun slotOf(category: ClothesCategory?): Slot = when (category) {
        ClothesCategory.OUTER -> Slot.OUTER
        ClothesCategory.TOP -> Slot.TOP
        ClothesCategory.BOTTOM -> Slot.BOTTOM
        ClothesCategory.SHOES -> Slot.SHOES
        ClothesCategory.ETC, ClothesCategory.UNCLASSIFIED, null -> Slot.ETC
    }

    /** Pieces of the same kind share their slot side by side in equal columns, so they never overlap. */
    private fun split(box: CollageRect, index: Int, count: Int): CollageRect {
        if (count <= 1) return box
        val gap = box.width * SHARED_GAP
        val column = (box.width - gap * (count - 1)) / count
        val left = box.left + index * (column + gap)
        return CollageRect(left, box.top, left + column, box.bottom)
    }
}

/** Name chip text: the name, or "{color} {category}" when the piece has no name. */
fun Clothes.displayName(): String =
    name?.takeIf { it.isNotBlank() } ?: listOfNotNull(color?.takeIf { it.isNotBlank() }, category.label).joinToString(" ")

/** FR-40 accessibility text of the whole collage. */
object OutfitCollageText {

    /** "코디: 니트 · 청바지 · 운동화", plus ", 새 옷 니트 포함" when a new piece is in it. */
    fun contentDescription(pieces: List<CollagePiece>): String {
        val names = "코디: " + pieces.joinToString(" · ") { it.name }
        val newNames = pieces.filter { it.isNew }.map { it.name }
        return if (newNames.isEmpty()) names else "$names, 새 옷 ${newNames.joinToString(" · ")} 포함"
    }
}

/**
 * FR-40: a photo whose background was removed has transparent corners. Judged from the four corner
 * pixels' alpha of the loaded image (no server field).
 */
object ImageTransparency {

    /** Corner alpha at or below this counts as transparent (tolerates slight edge noise). */
    const val MAX_TRANSPARENT_ALPHA = 16

    /** [alphaAt] returns the 0..255 alpha of the pixel at (x, y). */
    fun hasTransparentCorners(width: Int, height: Int, alphaAt: (x: Int, y: Int) -> Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val corners = listOf(0 to 0, width - 1 to 0, 0 to height - 1, width - 1 to height - 1)
        return corners.all { (x, y) -> alphaAt(x, y) <= MAX_TRANSPARENT_ALPHA }
    }
}
