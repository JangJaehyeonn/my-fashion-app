package com.fashionapp.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.AuthRules
import com.fashionapp.data.model.EmailRules
import com.fashionapp.data.repository.AccountEmailRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

const val MSG_PASSWORD_RESET_DONE = "비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요."

data class PasswordResetState(
    val loginId: String = "",
    val email: String = "",
    val codeRequested: Boolean = false,
    val resendSeconds: Int = 0,
    val isSending: Boolean = false,
    val sentNotice: String? = null,
    val requestError: String? = null,
    val code: String = "",
    val newPassword: String = "",
    val confirm: String = "",
    // "비밀번호 바꾸기"를 한 번 눌렀으면 칸별 안내를 띄움
    val submitted: Boolean = false,
    val isSubmitting: Boolean = false,
    val submitError: String? = null
) {
    val canRequest: Boolean
        get() = !isSending && resendSeconds == 0 && loginId.isNotBlank() && EmailRules.isEmail(email)

    val requestLabel: String
        get() = when {
            resendSeconds > 0 -> "다시 보내기 (${resendSeconds}초)"
            codeRequested -> "다시 보내기"
            else -> "인증번호 보내기"
        }

    val codeError: String?
        get() = if (submitted && !EmailRules.isCode(code)) "인증번호 6자리를 입력해 주세요." else null

    val newPasswordError: String?
        get() = if (submitted || newPassword.isNotEmpty()) AuthRules.passwordError(newPassword) else null

    val confirmError: String?
        get() = if ((submitted || confirm.isNotEmpty()) && confirm != newPassword) "비밀번호가 일치하지 않아요." else null

    val canSubmit: Boolean get() = codeRequested && !isSubmitting
}

/**
 * FR-38 비밀번호 재설정: login id + email → a 6-digit code by mail (same notice whether or not they match)
 * → code + new password. The server then signs every device out (refresh tokens revoked).
 */
@HiltViewModel
class PasswordResetViewModel @Inject constructor(
    private val repository: AccountEmailRepository
) : ViewModel() {

    private val _state = MutableStateFlow(PasswordResetState())
    val state = _state.asStateFlow()
    private var timer: Job? = null

    // Changing who the code is for starts over
    fun onLoginIdChange(value: String) = restart { copy(loginId = value.trim()) }
    fun onEmailChange(value: String) = restart { copy(email = value.trim()) }
    fun onCodeChange(value: String) = update { copy(code = EmailRules.codeInput(value), submitError = null) }
    fun onNewPasswordChange(value: String) = update { copy(newPassword = value, submitError = null) }
    fun onConfirmChange(value: String) = update { copy(confirm = value, submitError = null) }

    fun requestCode() {
        val s = _state.value
        when {
            s.loginId.isBlank() -> return update { copy(requestError = "아이디를 입력해 주세요.") }
            !EmailRules.isEmail(s.email) -> return update { copy(requestError = EmailRules.emailError(email)) }
            !s.canRequest -> return
        }
        update { copy(isSending = true, requestError = null, sentNotice = null) }
        viewModelScope.launch {
            repository.sendPasswordResetCode(s.loginId, s.email)
                .onSuccess {
                    update { copy(isSending = false, codeRequested = true, sentNotice = MSG_MAIL_SENT_IF_MATCH) }
                    startTimer()
                }
                .onFailure { e -> update { copy(isSending = false, requestError = e.mailErrorMessage(MSG_MAIL_FAILED)) } }
        }
    }

    fun submit(onDone: (String) -> Unit) {
        update { copy(submitted = true) }
        val s = _state.value
        if (!s.canSubmit || s.codeError != null || s.newPasswordError != null || s.confirmError != null) return
        update { copy(isSubmitting = true, submitError = null) }
        viewModelScope.launch {
            repository.resetPassword(s.loginId, s.email, s.code, s.newPassword)
                .onSuccess { message ->
                    update { copy(isSubmitting = false, newPassword = "", confirm = "") }
                    onDone(message ?: MSG_PASSWORD_RESET_DONE)
                }
                .onFailure { e ->
                    update { copy(isSubmitting = false, submitError = e.mailErrorMessage("비밀번호를 바꾸지 못했어요. 잠시 후 다시 시도해 주세요.")) }
                }
        }
    }

    private fun startTimer() {
        timer?.cancel()
        update { copy(resendSeconds = EmailRules.RESEND_SECONDS) }
        timer = viewModelScope.launch {
            while (_state.value.resendSeconds > 0) {
                delay(1_000)
                update { copy(resendSeconds = (resendSeconds - 1).coerceAtLeast(0)) }
            }
        }
    }

    private fun restart(block: PasswordResetState.() -> PasswordResetState) {
        timer?.cancel()
        val s = _state.value.block()
        _state.value = PasswordResetState(loginId = s.loginId, email = s.email)
    }

    private inline fun update(block: PasswordResetState.() -> PasswordResetState) {
        _state.value = _state.value.block()
    }
}
