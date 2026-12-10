package com.fashionapp.ui.signup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.api.serverMessage
import com.fashionapp.data.model.AgreementItem
import com.fashionapp.data.model.Agreements
import com.fashionapp.data.model.AuthRules
import com.fashionapp.data.model.EmailRules
import com.fashionapp.data.model.MSG_AGREE_REQUIRED
import com.fashionapp.data.repository.AccountEmailRepository
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.ui.account.EmailCodeController
import com.fashionapp.ui.account.EmailCodeState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class IdCheck { NOT_CHECKED, CHECKING, AVAILABLE, TAKEN, FAILED }

data class SignupForm(
    val loginId: String = "",
    val password: String = "",
    val passwordConfirm: String = "",
    val nickname: String = "",
    val agreements: Agreements = Agreements(),
    val idCheck: IdCheck = IdCheck.NOT_CHECKED,
    // 가입 버튼을 한 번 눌렀으면 비어 있는 칸에도 안내를 띄움
    val submitted: Boolean = false,
    // 서버가 돌려준 칸별 오류 (규칙 위반 400 등)
    val serverLoginIdError: String? = null,
    val serverPasswordError: String? = null,
    val serverNicknameError: String? = null,
    val generalError: String? = null,
    val isSubmitting: Boolean = false,
    // FR-38: email + 6-digit code; signup is possible only after the code is confirmed
    val email: EmailCodeState = EmailCodeState(),
    val emailVerificationToken: String? = null
) {
    private fun show(value: String) = submitted || value.isNotEmpty()

    val loginIdError: String?
        get() = serverLoginIdError
            ?: (if (show(loginId)) AuthRules.loginIdError(loginId) else null)
            ?: when (idCheck) {
                IdCheck.TAKEN -> "이미 사용 중인 아이디예요."
                IdCheck.FAILED -> "중복 확인에 실패했어요. 다시 시도해 주세요."
                IdCheck.NOT_CHECKED -> if (submitted) "아이디 중복 확인을 해 주세요." else null
                else -> null
            }

    val loginIdHelper: String?
        get() = when (idCheck) {
            IdCheck.AVAILABLE -> "사용할 수 있는 아이디예요."
            else -> AuthRules.LOGIN_ID_RULE
        }

    val passwordError: String?
        get() = serverPasswordError ?: if (show(password)) AuthRules.passwordError(password) else null

    val passwordConfirmError: String?
        get() = if (show(passwordConfirm) && passwordConfirm != password) "비밀번호가 일치하지 않아요." else null

    val nicknameError: String?
        get() = serverNicknameError ?: if (show(nickname)) AuthRules.nicknameError(nickname) else null

    val agreementError: String?
        get() = if (submitted && !agreements.all) MSG_AGREE_REQUIRED else null

    val emailVerified: Boolean
        get() = email.verified && emailVerificationToken != null

    val emailError: String?
        get() = email.emailError ?: if (submitted && !emailVerified) MSG_EMAIL_VERIFY_REQUIRED else null

    // 가입 버튼은 필수 동의를 모두 체크하고(FR-06) 이메일 인증을 마쳐야 활성화 (FR-38)
    val canSubmit: Boolean
        get() = agreements.all && emailVerified && !isSubmitting

    val canCheckId: Boolean
        get() = AuthRules.loginIdError(loginId) == null && idCheck != IdCheck.CHECKING
}

const val MSG_EMAIL_VERIFY_REQUIRED = "이메일 인증을 해 주세요."

@HiltViewModel
class SignupViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val accountEmailRepository: AccountEmailRepository
) : ViewModel() {

    private val _form = MutableStateFlow(SignupForm())
    val form = _form.asStateFlow()

    // FR-38: the email part of the form; a confirmed code gives the token sent with the signup request
    private val emailCode = EmailCodeController(
        scope = viewModelScope,
        read = { _form.value.email },
        write = { state ->
            // A changed or re-verified email drops the token of the previous verification
            update { copy(email = state, emailVerificationToken = emailVerificationToken.takeIf { state.verified }) }
        },
        send = accountEmailRepository::sendSignupCode,
        verify = { email, code ->
            accountEmailRepository.verifySignupCode(email, code).map { token ->
                update { copy(emailVerificationToken = token) }
            }
        }
    )

    fun onEmailChange(value: String) = emailCode.onEmailChange(value)
    fun onEmailCodeChange(value: String) = emailCode.onCodeChange(value)
    fun sendEmailCode() = emailCode.sendCode()
    fun verifyEmailCode() = emailCode.verifyCode()

    // 아이디를 바꾸면 이전 중복 확인 결과는 무효
    fun onLoginIdChange(value: String) = update {
        copy(loginId = value.trim(), idCheck = IdCheck.NOT_CHECKED, serverLoginIdError = null, generalError = null)
    }
    fun onPasswordChange(value: String) = update { copy(password = value, serverPasswordError = null, generalError = null) }
    fun onPasswordConfirmChange(value: String) = update { copy(passwordConfirm = value, generalError = null) }
    fun onAllAgreementsChange(checked: Boolean) = update { copy(agreements = agreements.withAll(checked), generalError = null) }
    fun onAgreementChange(item: AgreementItem, checked: Boolean) =
        update { copy(agreements = agreements.with(item, checked), generalError = null) }
    fun onNicknameChange(value: String) = update { copy(nickname = value, serverNicknameError = null, generalError = null) }

    fun checkLoginId() {
        val loginId = _form.value.loginId
        if (AuthRules.loginIdError(loginId) != null) {
            update { copy(submitted = true) }
            return
        }
        update { copy(idCheck = IdCheck.CHECKING) }
        viewModelScope.launch {
            val result = authRepository.isLoginIdAvailable(loginId)
            // 확인하는 사이 아이디를 바꿨으면 결과를 버림
            if (_form.value.loginId != loginId) return@launch
            update {
                copy(idCheck = result.fold(
                    onSuccess = { if (it) IdCheck.AVAILABLE else IdCheck.TAKEN },
                    onFailure = { IdCheck.FAILED }
                ))
            }
        }
    }

    fun submit(onSuccess: () -> Unit) {
        val f = _form.value.copy(submitted = true)
        _form.value = f
        if (f.isSubmitting) return
        val invalid = f.loginIdError != null || f.passwordError != null || f.passwordConfirmError != null ||
                f.nicknameError != null || f.agreementError != null || f.idCheck != IdCheck.AVAILABLE ||
                !f.emailVerified
        if (invalid) return

        update { copy(isSubmitting = true) }
        viewModelScope.launch {
            authRepository.signup(
                f.loginId, f.password, f.nickname.trim(), f.agreements,
                email = EmailRules.normalize(f.email.email),
                emailVerificationToken = f.emailVerificationToken
            )
                .onSuccess { onSuccess() }
                .onFailure { e ->
                    val message = e.serverMessage()
                    // 이메일이 다른 아이디에 연결됐거나(409) 인증이 만료됐으면(400) 이메일 인증부터 다시
                    if (message?.contains("이메일") == true && (e.httpStatus == 409 || e.httpStatus == 400)) {
                        emailCode.invalidate(message)
                        update { copy(isSubmitting = false) }
                        return@launch
                    }
                    update {
                        when {
                            e.httpStatus == 409 -> copy(idCheck = IdCheck.TAKEN)
                            e.httpStatus == 400 && message?.contains("아이디") == true -> copy(serverLoginIdError = message)
                            e.httpStatus == 400 && message?.contains("비밀번호") == true -> copy(serverPasswordError = message)
                            e.httpStatus == 400 && message?.contains("닉네임") == true -> copy(serverNicknameError = message)
                            e.httpStatus == 400 && (message?.contains("14세") == true || message?.contains("동의") == true) ->
                                copy(generalError = message)
                            else -> copy(generalError = "가입하지 못했어요. 잠시 후 다시 시도해 주세요.")
                        }
                    }
                }
            update { copy(isSubmitting = false) }
        }
    }

    private inline fun update(block: SignupForm.() -> SignupForm) {
        _form.value = _form.value.block()
    }
}
