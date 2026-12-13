package com.fashionapp.data.repository

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.Situation
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-45 "이 코디 입어보기": hands a recommended look's pieces (and its situation, for the share card title)
 * to the outfit try-on screen. The screen takes it once when it opens; nothing pending = pick from the closet.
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

data class OutfitTryOnStart(val pieces: List<Clothes>, val situation: Situation?)
