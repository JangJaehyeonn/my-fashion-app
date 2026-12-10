package com.fashionapp.data.repository

import com.fashionapp.data.datastore.OnboardingStore
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-22: decides whether the first-run onboarding shows. It shows while the closet has fewer than
 * [MIN_CLOSET_SIZE] pieces, unless the signed-in user chose "나중에 하기" today (local day of the injected clock).
 * The "나중에 하기" day is kept per user id, so another account on the same device is not affected.
 */
@Singleton
class OnboardingGate @Inject constructor(
    private val clothesRepository: ClothesRepository,
    private val authRepository: AuthRepository,
    private val store: OnboardingStore,
    private val clock: Clock
) {
    // The user the last decision was made for; "나중에 하기" on the onboarding screen applies to this user.
    @Volatile
    private var currentUserId: String? = null

    /** true = show, false = do not show, null = the user or the closet could not be loaded (decide later). */
    suspend fun shouldShow(): Boolean? {
        val userId = resolveUserId(refresh = true) ?: return null
        if (store.dismissedDate(userId) == today()) return false
        val count = clothesRepository.getMyClothes().getOrNull()?.size ?: return null
        return count < MIN_CLOSET_SIZE
    }

    /** "나중에 하기": do not show again to this user until tomorrow. Does nothing when the user is unknown. */
    suspend fun dismissToday() {
        val userId = resolveUserId(refresh = false) ?: return
        store.setDismissedDate(userId, today())
    }

    private suspend fun resolveUserId(refresh: Boolean): String? {
        if (!refresh) currentUserId?.let { return it }
        return authRepository.getMyProfile().getOrNull()?.id.also { currentUserId = it }
    }

    /** Session end: forgets the previous user so "나중에 하기" can never be saved for them (see [UserSessionReset]). */
    fun clear() {
        currentUserId = null
    }

    private fun today(): String = LocalDate.now(clock).toString()

    companion object {
        /** Same minimum as the purchase check (ShoppingHomeState.MIN_CLOSET_SIZE, backend PurchaseCheckService). */
        const val MIN_CLOSET_SIZE = 5
    }
}
