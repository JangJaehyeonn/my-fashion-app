package com.fashionapp.ui.account

import androidx.lifecycle.ViewModel
import com.fashionapp.data.repository.EmailRegisterPrompt
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

const val EMAIL_PROMPT_TITLE = "비밀번호를 잊었을 때를 대비해 이메일을 등록해 주세요"
const val EMAIL_PROMPT_BODY = "등록한 이메일로 아이디를 찾고 비밀번호를 다시 정할 수 있어요."
const val EMAIL_PROMPT_REGISTER = "이메일 등록"
const val EMAIL_PROMPT_LATER = "나중에 하기"

/** FR-38 bottom sheet shown once after login to id accounts without an email. */
@HiltViewModel
class EmailPromptViewModel @Inject constructor(
    private val prompt: EmailRegisterPrompt
) : ViewModel() {

    val visible = prompt.visible

    /** "이메일 등록": the sheet closes and the registration screen opens. */
    fun onRegister(open: () -> Unit) {
        prompt.dismiss()
        open()
    }

    /** "나중에 하기": not again until the next login. */
    fun onLater() = prompt.dismiss()
}
