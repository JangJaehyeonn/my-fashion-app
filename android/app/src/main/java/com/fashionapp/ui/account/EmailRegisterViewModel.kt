package com.fashionapp.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.repository.AccountEmailRepository
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.EmailRegisterPrompt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

const val MSG_EMAIL_REGISTERED = "이메일을 등록했어요."

data class EmailRegisterState(
    // The email already linked to the account (null = none)
    val registeredEmail: String? = null,
    val code: EmailCodeState = EmailCodeState(),
    val saved: Boolean = false
)

/** FR-38 마이 탭 '이메일 등록': code by mail → confirmed code saves the email (id accounts only). */
@HiltViewModel
class EmailRegisterViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val repository: AccountEmailRepository,
    private val prompt: EmailRegisterPrompt
) : ViewModel() {

    private val _state = MutableStateFlow(EmailRegisterState())
    val state = _state.asStateFlow()

    private val controller = EmailCodeController(
        scope = viewModelScope,
        read = { _state.value.code },
        write = { code -> _state.value = _state.value.copy(code = code, saved = code.verified) },
        send = repository::sendRegisterCode,
        verify = { email, code ->
            repository.registerEmail(email, code).map { profile ->
                _state.value = _state.value.copy(registeredEmail = profile.email)
                prompt.dismiss()
            }
        }
    )

    init {
        // The sheet was seen: going to this screen counts as answering it
        prompt.dismiss()
        viewModelScope.launch {
            authRepository.getMyProfile().onSuccess { profile ->
                if (profile.emailVerifiedAt != null) {
                    _state.value = _state.value.copy(registeredEmail = profile.email)
                }
            }
        }
    }

    fun onEmailChange(value: String) = controller.onEmailChange(value)
    fun onCodeChange(value: String) = controller.onCodeChange(value)
    fun sendCode() = controller.sendCode()
    fun verifyCode() = controller.verifyCode()
}
