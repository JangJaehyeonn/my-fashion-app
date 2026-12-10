package com.fashionapp.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.EmailRules
import com.fashionapp.data.repository.AccountEmailRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Same notice whether or not an account matches — the screen cannot tell who signed up (FR-38). */
const val MSG_MAIL_SENT_IF_MATCH = "입력한 정보가 맞으면 메일을 보냈어요. 메일함을 확인해 주세요."
const val MSG_MAIL_FAILED = "메일을 보내지 못했어요. 잠시 후 다시 시도해 주세요."

data class FindIdState(
    val email: String = "",
    val isSending: Boolean = false,
    val sentNotice: String? = null,
    val error: String? = null
) {
    val canSend: Boolean get() = !isSending && EmailRules.isEmail(email)
}

/** FR-38 아이디 찾기: email → the server mails the masked login id linked to it. */
@HiltViewModel
class FindIdViewModel @Inject constructor(
    private val repository: AccountEmailRepository
) : ViewModel() {

    private val _state = MutableStateFlow(FindIdState())
    val state = _state.asStateFlow()

    fun onEmailChange(value: String) {
        _state.value = FindIdState(email = value.trim())
    }

    fun send() {
        val current = _state.value
        if (!EmailRules.isEmail(current.email)) {
            _state.value = current.copy(error = EmailRules.emailError(current.email))
            return
        }
        if (current.isSending) return
        _state.value = current.copy(isSending = true, error = null, sentNotice = null)
        viewModelScope.launch {
            val result = repository.findId(current.email)
            _state.value = _state.value.copy(
                isSending = false,
                sentNotice = if (result.isSuccess) MSG_MAIL_SENT_IF_MATCH else null,
                error = result.exceptionOrNull()?.mailErrorMessage(MSG_MAIL_FAILED)
            )
        }
    }
}
