package com.fashionapp.data.datastore

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-22: per user, the last day ("YYYY-MM-DD") that user chose "나중에 하기" on the onboarding screen.
 * Kept per user id so one account's choice does not hide the onboarding from another account on the same device.
 */
interface OnboardingStore {
    fun dismissedDate(userId: String): String?
    fun setDismissedDate(userId: String, date: String)
}

@Singleton
class OnboardingPrefs @Inject constructor(
    @ApplicationContext context: Context
) : OnboardingStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun dismissedDate(userId: String): String? = prefs.getString(key(userId), null)

    override fun setDismissedDate(userId: String, date: String) {
        prefs.edit().putString(key(userId), date).apply()
    }

    // The old device-wide "dismissed_date" key is ignored on purpose (no migration).
    private fun key(userId: String) = KEY_DISMISSED_PREFIX + userId

    private companion object {
        const val PREFS = "onboarding"
        const val KEY_DISMISSED_PREFIX = "dismissed_date_"
    }
}
