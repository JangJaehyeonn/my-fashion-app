package com.fashionapp.data.model

// FR-38 email verification, find id and password reset (request/response bodies of AccountEmailApi).
// Data classes print their fields in toString — the app never logs these objects.

data class EmailRequest(val email: String)

data class EmailCodeRequest(val email: String, val code: String)

data class PasswordResetCodeRequest(val loginId: String, val email: String)

data class PasswordResetRequest(
    val loginId: String,
    val email: String,
    val code: String,
    val newPassword: String
)

/** POST /api/auth/email/code, /api/users/me/email/code */
data class EmailCodeSent(val resendAfterSeconds: Int? = null)

/** POST /api/auth/email/verify — one-time proof sent with the signup request */
data class EmailVerified(val verificationToken: String)

/** find-id, password-reset responses */
data class MessageResponse(val message: String? = null)

/** Email and code rules — keep in line with the server's EmailCodeRules. The server decides in the end. */
object EmailRules {
    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val CODE = Regex("^[0-9]{6}$")
    private const val EMAIL_MAX = 254

    const val CODE_LENGTH = 6
    const val RESEND_SECONDS = 60

    fun normalize(email: String): String = email.trim()

    fun isEmail(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.length <= EMAIL_MAX && EMAIL.matches(trimmed)
    }

    fun emailError(value: String): String? = if (isEmail(value)) null else "이메일 주소를 확인해 주세요."

    fun isCode(value: String): Boolean = CODE.matches(value)

    /** Keeps digits only, at most 6 */
    fun codeInput(value: String): String = value.filter { it.isDigit() }.take(CODE_LENGTH)
}
