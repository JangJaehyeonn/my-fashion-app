package com.fashionapp.data.repository

import com.fashionapp.data.api.AccountEmailApi
import com.fashionapp.data.model.EmailCodeRequest
import com.fashionapp.data.model.EmailRequest
import com.fashionapp.data.model.EmailRules
import com.fashionapp.data.model.PasswordResetCodeRequest
import com.fashionapp.data.model.PasswordResetRequest
import com.fashionapp.data.model.UserProfile
import javax.inject.Inject
import javax.inject.Singleton

/** FR-38: email verification (signup, My tab), find id and password reset. */
@Singleton
class AccountEmailRepository @Inject constructor(
    private val api: AccountEmailApi
) {
    /** Returns the seconds to wait before the next send. */
    suspend fun sendSignupCode(email: String): Result<Int> = runCatching {
        api.sendSignupCode(EmailRequest(EmailRules.normalize(email))).data?.resendAfterSeconds ?: EmailRules.RESEND_SECONDS
    }

    /** Returns the verification token for the signup request. */
    suspend fun verifySignupCode(email: String, code: String): Result<String> = runCatching {
        api.verifySignupCode(EmailCodeRequest(EmailRules.normalize(email), code)).data?.verificationToken
            ?: error("인증 실패")
    }

    suspend fun findId(email: String): Result<String?> = runCatching {
        api.findId(EmailRequest(EmailRules.normalize(email))).data?.message
    }

    suspend fun sendPasswordResetCode(loginId: String, email: String): Result<String?> = runCatching {
        api.sendPasswordResetCode(PasswordResetCodeRequest(loginId.trim(), EmailRules.normalize(email))).data?.message
    }

    suspend fun resetPassword(loginId: String, email: String, code: String, newPassword: String): Result<String?> =
        runCatching {
            val request = PasswordResetRequest(loginId.trim(), EmailRules.normalize(email), code, newPassword)
            api.resetPassword(request).data?.message
        }

    suspend fun sendRegisterCode(email: String): Result<Int> = runCatching {
        api.sendRegisterCode(EmailRequest(EmailRules.normalize(email))).data?.resendAfterSeconds ?: EmailRules.RESEND_SECONDS
    }

    suspend fun registerEmail(email: String, code: String): Result<UserProfile> = runCatching {
        api.registerEmail(EmailCodeRequest(EmailRules.normalize(email), code)).data ?: error("이메일 등록 실패")
    }
}
