package com.fashionapp.data.repository

import com.fashionapp.data.model.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FR-38: right after an id·password login, an id account without a verified email sees the
 * "이메일을 등록해 주세요" sheet once. "나중에 하기" (or registering) hides it until the next login.
 * Google·Kakao accounts never see it.
 */
@Singleton
class EmailRegisterPrompt @Inject constructor() {

    private val _visible = MutableStateFlow(false)
    val visible = _visible.asStateFlow()

    /** Called once per login with the signed-in profile (null = profile could not be loaded → no sheet). */
    fun onLoggedIn(profile: UserProfile?) {
        _visible.value = needsEmail(profile)
    }

    fun dismiss() {
        _visible.value = false
    }

    /** Session end (UserSessionReset). */
    fun clear() = dismiss()

    companion object {
        fun needsEmail(profile: UserProfile?): Boolean =
            profile != null && profile.provider.equals("local", ignoreCase = true) && profile.emailVerifiedAt == null
    }
}
