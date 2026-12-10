package com.fashionapp.ui.account

import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.api.serverMessage
import com.fashionapp.data.model.EmailRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** FR-38: email + 6-digit code input shared by the signup screen and the My tab email registration. */
data class EmailCodeState(
    val email: String = "",
    val code: String = "",
    val codeSent: Boolean = false,
    // Seconds left before "다시 보내기" works again (server: once a minute per email)
    val resendSeconds: Int = 0,
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val verified: Boolean = false,
    val emailError: String? = null,
    val codeError: String? = null,
    // e.g. "인증번호를 보냈어요. 메일함을 확인해 주세요."
    val notice: String? = null
) {
    val canSend: Boolean
        get() = !verified && !isSending && resendSeconds == 0 && EmailRules.isEmail(email)

    val sendLabel: String
        get() = when {
            resendSeconds > 0 -> "다시 보내기 (${resendSeconds}초)"
            codeSent -> "다시 보내기"
            else -> "인증번호 보내기"
        }

    val canVerify: Boolean
        get() = codeSent && !verified && !isVerifying && EmailRules.isCode(code)
}

const val MSG_CODE_SENT = "인증번호를 보냈어요. 메일함을 확인해 주세요."
const val MSG_EMAIL_VERIFIED = "인증됐어요"
const val MSG_SEND_FAILED = "인증번호를 보내지 못했어요. 잠시 후 다시 시도해 주세요."
const val MSG_VERIFY_FAILED = "확인하지 못했어요. 잠시 후 다시 시도해 주세요."

/**
 * Server messages are shown as they are for rule answers (400 wrong code, 409 linked email,
 * 429 send limit, 503 mail unavailable); anything else is a connection problem.
 */
fun Throwable.mailErrorMessage(fallback: String): String = when (httpStatus) {
    400, 409, 429, 503 -> serverMessage() ?: fallback
    else -> fallback
}

/**
 * Drives an [EmailCodeState] kept by the owner (read/write), so the owner can put it inside its own form state.
 * [send] returns the seconds until the next send; [verify] succeeds when the code is right.
 */
class EmailCodeController(
    private val scope: CoroutineScope,
    private val read: () -> EmailCodeState,
    private val write: (EmailCodeState) -> Unit,
    private val send: suspend (email: String) -> Result<Int>,
    private val verify: suspend (email: String, code: String) -> Result<Unit>
) {
    private var timer: Job? = null

    /** A new email starts over: the code sent to the old one does not count. */
    fun onEmailChange(value: String) {
        timer?.cancel()
        write(EmailCodeState(email = value.trim()))
    }

    fun onCodeChange(value: String) = update { copy(code = EmailRules.codeInput(value), codeError = null) }

    fun sendCode() {
        val state = read()
        if (!EmailRules.isEmail(state.email)) {
            update { copy(emailError = EmailRules.emailError(email)) }
            return
        }
        if (!state.canSend) return
        val email = state.email
        update { copy(isSending = true, emailError = null, codeError = null, notice = null) }
        scope.launch {
            val result = send(email)
            if (read().email != email) return@launch
            result
                .onSuccess { seconds ->
                    update { copy(isSending = false, codeSent = true, code = "", notice = MSG_CODE_SENT) }
                    startTimer(seconds)
                }
                .onFailure { e -> update { copy(isSending = false, emailError = e.mailErrorMessage(MSG_SEND_FAILED)) } }
        }
    }

    fun verifyCode() {
        val state = read()
        if (!state.canVerify) return
        val email = state.email
        update { copy(isVerifying = true, codeError = null) }
        scope.launch {
            val result = verify(email, state.code)
            if (read().email != email) return@launch
            result
                .onSuccess {
                    timer?.cancel()
                    update { copy(isVerifying = false, verified = true, resendSeconds = 0, notice = MSG_EMAIL_VERIFIED) }
                }
                .onFailure { e -> update { copy(isVerifying = false, codeError = e.mailErrorMessage(MSG_VERIFY_FAILED)) } }
        }
    }

    /** The server no longer accepts this verification (e.g. the signup proof expired): verify again. */
    fun invalidate(message: String?) {
        update { copy(verified = false, codeSent = false, code = "", notice = null, emailError = message) }
    }

    private fun startTimer(seconds: Int) {
        timer?.cancel()
        update { copy(resendSeconds = seconds.coerceAtLeast(0)) }
        timer = scope.launch {
            while (read().resendSeconds > 0) {
                delay(1_000)
                update { copy(resendSeconds = (resendSeconds - 1).coerceAtLeast(0)) }
            }
        }
    }

    private inline fun update(block: EmailCodeState.() -> EmailCodeState) = write(read().block())
}
