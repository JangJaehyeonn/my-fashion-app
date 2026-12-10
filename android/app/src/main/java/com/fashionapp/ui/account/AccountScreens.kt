package com.fashionapp.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fashionapp.data.model.AuthRules
import com.fashionapp.ui.common.AuthTextField
import com.fashionapp.ui.common.ErrorRed
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/** Top bar with back + scrolling column, like the signup and password change screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(
        containerColor = WearonColors.Ivory,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WearonColors.Ivory)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
    }
}

@Composable
private fun PrimaryButton(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = WearonShapes.Card,
        colors = ButtonDefaults.buttonColors(containerColor = WearonColors.Ink, disabledContainerColor = WearonColors.Line)
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        } else {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Notice(text: String?, error: Boolean = false) {
    text?.let { Text(it, fontSize = 13.sp, color = if (error) ErrorRed else WearonColors.Ink) }
}

/** FR-38 아이디 찾기: email → "아이디 보내기" → the same notice whether or not an account matches. */
@Composable
fun FindIdScreen(onBack: () -> Unit, viewModel: FindIdViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val focusManager = LocalFocusManager.current
    fun send() {
        focusManager.clearFocus()
        viewModel.send()
    }
    AccountScaffold(title = "아이디 찾기", onBack = onBack) {
        Text("가입할 때 인증한 이메일로 아이디를 보내 드려요.", fontSize = 13.sp, color = WearonColors.SubText)
        AuthTextField(
            value = state.email,
            onValueChange = viewModel::onEmailChange,
            label = "이메일",
            contentType = ContentType.EmailAddress,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done,
            onImeAction = ::send
        )
        Notice(state.sentNotice)
        Notice(state.error, error = true)
        Spacer(Modifier.height(4.dp))
        PrimaryButton("아이디 보내기", enabled = state.canSend, busy = state.isSending, onClick = ::send)
    }
}

/**
 * FR-38 비밀번호 재설정: 아이디·이메일 → "인증번호 보내기" → the same notice → code · new password · confirm
 * → "비밀번호 바꾸기". [onDone] gets "비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요." and returns to login.
 */
@Composable
fun PasswordResetScreen(onBack: () -> Unit, onDone: (String) -> Unit, viewModel: PasswordResetViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val focusManager = LocalFocusManager.current
    fun submit() {
        focusManager.clearFocus()
        viewModel.submit(onDone)
    }
    AccountScaffold(title = "비밀번호 재설정", onBack = onBack) {
        AuthTextField(
            value = state.loginId,
            onValueChange = viewModel::onLoginIdChange,
            label = "아이디",
            contentType = ContentType.Username
        )
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuthTextField(
                value = state.email,
                onValueChange = viewModel::onEmailChange,
                label = "이메일",
                contentType = ContentType.EmailAddress,
                keyboardType = KeyboardType.Email,
                error = state.requestError,
                helper = state.sentNotice,
                modifier = Modifier.weight(1f)
            )
            OutlineActionButton(
                label = state.requestLabel,
                enabled = state.canRequest,
                busy = state.isSending,
                onClick = {
                    focusManager.clearFocus()
                    viewModel.requestCode()
                }
            )
        }
        if (state.codeRequested) {
            AuthTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChange,
                label = "인증번호 6자리",
                keyboardType = KeyboardType.NumberPassword,
                error = state.codeError,
                helper = "10분 안에 입력해 주세요."
            )
            AuthTextField(
                value = state.newPassword,
                onValueChange = viewModel::onNewPasswordChange,
                label = "새 비밀번호",
                contentType = ContentType.NewPassword,
                isPassword = true,
                error = state.newPasswordError,
                helper = AuthRules.PASSWORD_RULE
            )
            AuthTextField(
                value = state.confirm,
                onValueChange = viewModel::onConfirmChange,
                label = "새 비밀번호 확인",
                contentType = ContentType.NewPassword,
                isPassword = true,
                error = state.confirmError,
                imeAction = ImeAction.Done,
                onImeAction = ::submit
            )
            Text("바꾸면 모든 기기에서 다시 로그인해야 해요.", fontSize = 12.sp, color = WearonColors.SubText)
            Notice(state.submitError, error = true)
            Spacer(Modifier.height(4.dp))
            PrimaryButton("비밀번호 바꾸기", enabled = state.canSubmit, busy = state.isSubmitting, onClick = ::submit)
        }
    }
}

/** FR-38 마이 탭 이메일 등록·변경. Saved when the code is confirmed. */
@Composable
fun EmailRegisterScreen(onBack: () -> Unit, viewModel: EmailRegisterViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val focusManager = LocalFocusManager.current
    AccountScaffold(title = if (state.registeredEmail == null) "이메일 등록" else "이메일 변경", onBack = onBack) {
        Text(
            "아이디를 찾거나 비밀번호를 다시 정할 때 이 이메일로 메일을 보내요.",
            fontSize = 13.sp,
            color = WearonColors.SubText
        )
        state.registeredEmail?.let {
            Text("등록된 이메일: $it", fontSize = 13.sp, color = WearonColors.Ink)
        }
        if (state.saved) {
            Notice(MSG_EMAIL_REGISTERED)
            Spacer(Modifier.height(4.dp))
            PrimaryButton("완료", enabled = true, busy = false, onClick = onBack)
        } else {
            EmailCodeSection(
                state = state.code,
                onEmailChange = viewModel::onEmailChange,
                onCodeChange = viewModel::onCodeChange,
                onSend = viewModel::sendCode,
                onVerify = {
                    focusManager.clearFocus()
                    viewModel.verifyCode()
                }
            )
        }
    }
}
