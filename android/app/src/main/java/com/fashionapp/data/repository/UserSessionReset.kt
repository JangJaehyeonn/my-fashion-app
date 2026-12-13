package com.fashionapp.data.repository

import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-19 (#114): the one place that empties every app-wide singleton holding the signed-in user's data,
 * called when the session ends (logout, account deletion, under-14 decline, start without a token).
 * Device settings such as the background removal toggle are not per user and stay.
 * A new singleton that keeps user data must add its clear() call here.
 */
@Singleton
class UserSessionReset @Inject constructor(
    private val closetChanges: ClosetChanges,
    private val fittingGarmentHandoff: FittingGarmentHandoff,
    private val onboardingGate: OnboardingGate,
    private val emailRegisterPrompt: EmailRegisterPrompt = EmailRegisterPrompt(),
    private val outfitTryOnHandoff: OutfitTryOnHandoff = OutfitTryOnHandoff()
) {
    fun clearUserState() {
        closetChanges.clear()
        fittingGarmentHandoff.clear()
        onboardingGate.clear()
        emailRegisterPrompt.clear()
        outfitTryOnHandoff.clear()
    }
}
