package com.fashionapp.ui.account

import com.fashionapp.data.api.AccountEmailApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.EmailCodeRequest
import com.fashionapp.data.model.EmailCodeSent
import com.fashionapp.data.model.EmailRequest
import com.fashionapp.data.model.EmailVerified
import com.fashionapp.data.model.MessageResponse
import com.fashionapp.data.model.PasswordResetCodeRequest
import com.fashionapp.data.model.PasswordResetRequest
import com.fashionapp.data.model.UserProfile

/** The server's answer to find-id and password-reset/code, whether or not an account matches. */
internal const val SERVER_SENT_MESSAGE = "입력한 정보가 맞으면 메일을 보냈어요"

internal val localProfile = UserProfile(
    id = "u-local", email = null, nickname = "웨어온", profileImageUrl = null, provider = "local",
    loginId = "wearon01", height = null, weight = null, bodyType = null, preferredStyle = null,
    ageConfirmedAt = "2026-11-21T00:00:00"
)

/** Records every call; the code "123456" is the right one. Set an error to make the next calls fail. */
internal class FakeAccountEmailApi : AccountEmailApi {
    val sentSignupCodes = mutableListOf<String>()
    val verifyRequests = mutableListOf<EmailCodeRequest>()
    val findIdRequests = mutableListOf<String>()
    val resetCodeRequests = mutableListOf<PasswordResetCodeRequest>()
    val resetRequests = mutableListOf<PasswordResetRequest>()
    val registerCodes = mutableListOf<String>()
    val registerRequests = mutableListOf<EmailCodeRequest>()

    var sendError: Throwable? = null
    var verifyError: Throwable? = null
    var resetError: Throwable? = null

    override suspend fun sendSignupCode(request: EmailRequest): ApiResponse<EmailCodeSent> {
        sendError?.let { throw it }
        sentSignupCodes += request.email
        return ApiResponse(true, EmailCodeSent(60), null)
    }

    override suspend fun verifySignupCode(request: EmailCodeRequest): ApiResponse<EmailVerified> {
        verifyRequests += request
        verifyError?.let { throw it }
        return ApiResponse(true, EmailVerified("proof-token"), null)
    }

    override suspend fun findId(request: EmailRequest): ApiResponse<MessageResponse> {
        sendError?.let { throw it }
        findIdRequests += request.email
        return ApiResponse(true, MessageResponse(SERVER_SENT_MESSAGE), null)
    }

    override suspend fun sendPasswordResetCode(request: PasswordResetCodeRequest): ApiResponse<MessageResponse> {
        sendError?.let { throw it }
        resetCodeRequests += request
        return ApiResponse(true, MessageResponse(SERVER_SENT_MESSAGE), null)
    }

    override suspend fun resetPassword(request: PasswordResetRequest): ApiResponse<MessageResponse> {
        resetRequests += request
        resetError?.let { throw it }
        return ApiResponse(true, MessageResponse("비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요."), null)
    }

    override suspend fun sendRegisterCode(request: EmailRequest): ApiResponse<EmailCodeSent> {
        sendError?.let { throw it }
        registerCodes += request.email
        return ApiResponse(true, EmailCodeSent(60), null)
    }

    override suspend fun registerEmail(request: EmailCodeRequest): ApiResponse<UserProfile> {
        registerRequests += request
        verifyError?.let { throw it }
        val profile = localProfile.copy(email = request.email.lowercase(), emailVerifiedAt = "2026-12-10T09:00:00")
        return ApiResponse(true, profile, null)
    }
}
