package com.fashionapp.ui.outfittryon

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.displayName

/**
 * FR-45: the pieces picked for an outfit fitting — at most one per wearable kind (outer, top, bottom, shoes).
 * Hats and bags (ETC) and unclassified pieces cannot be worn yet, so they never enter a selection.
 */
data class OutfitSelection(val pieces: Map<ClothesCategory, Clothes> = emptyMap()) {

    val count: Int get() = pieces.size
    val isEmpty: Boolean get() = pieces.isEmpty()

    /** Pieces in slot order (outer, top, bottom, shoes). */
    val ordered: List<Clothes> get() = SLOTS.mapNotNull { pieces[it] }

    /** clothesIds of the request, in slot order. */
    val ids: List<String> get() = ordered.map { it.id }

    operator fun get(category: ClothesCategory): Clothes? = pieces[category]

    /** Puts [clothes] in its kind's slot, replacing what was there. Unwearable kinds are ignored. */
    fun with(clothes: Clothes): OutfitSelection =
        if (clothes.category in SLOTS) copy(pieces = pieces + (clothes.category to clothes)) else this

    fun without(category: ClothesCategory): OutfitSelection = copy(pieces = pieces - category)

    /**
     * The same pieces as they are in [closet] now (e.g. a photo replaced by FR-44 '사진 다듬기' has a new imageUrl).
     * Pieces not in the list are kept as they are.
     */
    fun refreshedFrom(closet: List<Clothes>): OutfitSelection {
        val byId = closet.associateBy { it.id }
        return copy(pieces = pieces.mapValues { (_, item) -> byId[item.id]?.takeIf { it.category == item.category } ?: item })
    }

    /** FR-40 collage pieces of the outfit board and the result chips. */
    fun collagePieces(): List<CollagePiece> = ordered.map { item ->
        CollagePiece(key = item.id, category = item.category, name = item.displayName(), image = item.imageUrl)
    }

    companion object {
        const val MAX_PIECES = 4
        val SLOTS = listOf(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)

        /** A recommended look: its outer, top, bottom and shoes as they are (first of each kind; others left out). */
        fun of(items: List<Clothes>): OutfitSelection =
            items.fold(OutfitSelection()) { acc, item ->
                if (item.category in SLOTS && acc[item.category] == null) acc.with(item) else acc
            }
    }
}
