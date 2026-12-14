package com.fashionapp.data.repository

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.Situation
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-45 "이 코디 입어보기": hands a recommended look's pieces (and its situation, for the share card title)
 * to the outfit try-on screen. The screen takes it once when it opens; nothing pending = pick from the closet.
 * FR-49: may also carry a candidate piece (not bought yet) to wear with the closet pieces.
 */
@Singleton
class OutfitTryOnHandoff @Inject constructor() {
    private var pending: OutfitTryOnStart? = null

    fun put(start: OutfitTryOnStart) {
        pending = start
    }

    fun take(): OutfitTryOnStart? = pending.also { pending = null }

    /** Session end (see [UserSessionReset]). */
    fun clear() {
        pending = null
    }
}

data class OutfitTryOnStart(
    val pieces: List<Clothes>,
    val situation: Situation?,
    val candidate: CandidateGarment? = null
)

/** FR-49: where the candidate piece came from. */
enum class CandidateOrigin {
    /** '살까 말까' result: the other slots are filled with the representative combo. */
    PURCHASE_CHECK,

    /** Fitting screen (shop address or gallery): the other slots start empty. */
    FITTING
}

/**
 * FR-49: a piece the user is thinking of buying — the photo as picked (cleaned on the try-on screen), its kind
 * and a display name. Never stored on the server.
 */
class CandidateGarment(
    val photo: ByteArray,
    val category: ClothesCategory,
    val name: String,
    val origin: CandidateOrigin
)
