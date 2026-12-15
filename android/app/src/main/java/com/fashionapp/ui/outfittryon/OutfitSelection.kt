package com.fashionapp.ui.outfittryon

import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.repository.ExtraGarment
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.displayName

/**
 * FR-49: the piece the user is thinking of buying, in its kind's slot. [photo] is null while the on-device cleanup
 * (FR-44 step 1) runs; afterwards it is the cleaned photo or, when cleanup failed, the original.
 */
class CandidatePiece(val category: ClothesCategory, val name: String, val photo: UploadPhoto?) {
    val isReady: Boolean get() = photo != null

    fun withPhoto(photo: UploadPhoto) = CandidatePiece(category, name, photo)
}

/**
 * FR-45: the pieces picked for an outfit fitting — at most one per wearable kind (outer, top, bottom, shoes).
 * Hats and bags (ETC) and unclassified pieces cannot be worn yet, so they never enter a selection.
 * FR-49: a [candidate] takes its kind's slot; that slot can only be emptied, not changed from the closet.
 */
data class OutfitSelection(
    val pieces: Map<ClothesCategory, Clothes> = emptyMap(),
    val candidate: CandidatePiece? = null
) {

    /** Pieces in the fitting, the candidate included ("{N}벌 입혀보기"). */
    val count: Int get() = pieces.size + (if (candidate != null) 1 else 0)
    val isEmpty: Boolean get() = pieces.isEmpty() && candidate == null

    /** False while the candidate photo is still being cleaned. */
    val isReady: Boolean get() = candidate?.isReady ?: true

    /** Closet pieces in slot order (outer, top, bottom, shoes); the candidate is not one of them. */
    val ordered: List<Clothes> get() = SLOTS.mapNotNull { pieces[it] }

    /** clothesIds of the request, in slot order. */
    val ids: List<String> get() = ordered.map { it.id }

    /** FR-49: the candidate as sent with the request (null without one or before its photo is ready). */
    val extra: ExtraGarment?
        get() = candidate?.let { c -> c.photo?.let { ExtraGarment(it.bytes, it.mimeType, c.category) } }

    /** FR-50: kinds in the fitting, the candidate's included (which '입는 방식' groups fit). */
    val kinds: Set<ClothesCategory> get() = pieces.keys + listOfNotNull(candidate?.category)

    operator fun get(category: ClothesCategory): Clothes? = pieces[category]

    /** Whether [category] holds the candidate (badge, '빼기' only). */
    fun isCandidateSlot(category: ClothesCategory): Boolean = candidate?.category == category

    /** Puts [clothes] in its kind's slot, replacing what was there. Unwearable kinds and the candidate's slot are ignored. */
    fun with(clothes: Clothes): OutfitSelection =
        if (clothes.category in SLOTS && !isCandidateSlot(clothes.category)) {
            copy(pieces = pieces + (clothes.category to clothes))
        } else {
            this
        }

    fun without(category: ClothesCategory): OutfitSelection =
        if (isCandidateSlot(category)) copy(candidate = null) else copy(pieces = pieces - category)

    /** FR-49: the cleaned (or original) candidate photo arrived. */
    fun withCandidatePhoto(photo: UploadPhoto): OutfitSelection = copy(candidate = candidate?.withPhoto(photo))

    /**
     * The same pieces as they are in [closet] now (e.g. a photo replaced by FR-44 '사진 다듬기' has a new imageUrl).
     * Pieces not in the list are kept as they are.
     */
    fun refreshedFrom(closet: List<Clothes>): OutfitSelection {
        val byId = closet.associateBy { it.id }
        return copy(pieces = pieces.mapValues { (_, item) -> byId[item.id]?.takeIf { it.category == item.category } ?: item })
    }

    /** FR-40 collage pieces of the outfit board and the result chips, the candidate in its kind's place. */
    fun collagePieces(): List<CollagePiece> = SLOTS.mapNotNull { slot ->
        val item = pieces[slot]
        val extraPiece = candidate?.takeIf { it.category == slot }
        when {
            item != null -> CollagePiece(key = item.id, category = item.category, name = item.displayName(), image = item.imageUrl)
            extraPiece != null ->
                CollagePiece(key = CANDIDATE_KEY, category = slot, name = extraPiece.name, image = extraPiece.photo?.bytes)
            else -> null
        }
    }

    companion object {
        const val MAX_PIECES = 4
        val SLOTS = listOf(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)

        /** Collage key of the candidate piece (closet ids are UUIDs, so it never collides). */
        const val CANDIDATE_KEY = "candidate"

        /**
         * A recommended look: its outer, top, bottom and shoes as they are (first of each kind; others left out).
         * FR-49: with a [candidate], pieces of the candidate's kind are left out.
         */
        fun of(items: List<Clothes>, candidate: CandidatePiece? = null): OutfitSelection =
            items.fold(OutfitSelection(candidate = candidate)) { acc, item ->
                if (item.category in SLOTS && acc[item.category] == null) acc.with(item) else acc
            }
    }
}
