package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.EmailCodeRequest
import com.fashionapp.data.model.EmailCodeSent
import com.fashionapp.data.model.EmailRequest
import com.fashionapp.data.model.EmailVerified
import com.fashionapp.data.model.MessageResponse
import com.fashionapp.data.model.PasswordResetCodeRequest
import com.fashionapp.data.model.PasswordResetRequest
import com.fashionapp.data.model.UserProfile
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.PUT

/**
 * FR-38 mail APIs. Every call answers 503 "지금은 메일을 보낼 수 없어요" when the server has no mail settings,
 * and 429 over the send limits (one email: once a minute, 10 a day).
 */
interface AccountEmailApi {
    // Signup: 409 when the email is linked to another id account
    @POST("auth/email/code")
    suspend fun sendSignupCode(@Body request: EmailRequest): ApiResponse<EmailCodeSent>

    // Signup: a correct code returns the verificationToken for POST /api/auth/signup (400 wrong/expired code)
    @POST("auth/email/verify")
    suspend fun verifySignupCode(@Body request: EmailCodeRequest): ApiResponse<EmailVerified>

    // Same answer whether or not an account matches
    @POST("auth/find-id")
    suspend fun findId(@Body request: EmailRequest): ApiResponse<MessageResponse>

    // Same answer whether or not an account matches
    @POST("auth/password-reset/code")
    suspend fun sendPasswordResetCode(@Body request: PasswordResetCodeRequest): ApiResponse<MessageResponse>

    // Every refresh token of the user stops working after a reset
    @POST("auth/password-reset")
    suspend fun resetPassword(@Body request: PasswordResetRequest): ApiResponse<MessageResponse>

    // My tab (id accounts only)
    @POST("users/me/email/code")
    suspend fun sendRegisterCode(@Body request: EmailRequest): ApiResponse<EmailCodeSent>

    @PUT("users/me/email")
    suspend fun registerEmail(@Body request: EmailCodeRequest): ApiResponse<UserProfile>
}
