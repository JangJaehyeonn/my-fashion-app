package com.fashionapp.ui.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.ui.common.AuthTextField
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/**
 * FR-38 (ui-spec 로그인·가입): email + outlined "인증번호 보내기" (then "다시 보내기" with the seconds left),
 * 6-digit code + "확인". Once confirmed, a check icon and "인증됐어요" sit right of the email.
 */
@Composable
fun EmailCodeSection(
    state: EmailCodeState,
    onEmailChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onSend: () -> Unit,
    onVerify: () -> Unit,
    emailError: String? = state.emailError,
    enabled: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuthTextField(
                value = state.email,
                onValueChange = onEmailChange,
                label = "이메일",
                contentType = ContentType.EmailAddress,
                keyboardType = KeyboardType.Email,
                error = emailError,
                helper = if (state.verified) null else state.notice,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            )
            if (state.verified) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp).height(52.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = WearonColors.Ink, modifier = Modifier.size(18.dp))
                    Text(MSG_EMAIL_VERIFIED, fontSize = 13.sp, color = WearonColors.Ink, modifier = Modifier.padding(start = 4.dp))
                }
            } else {
                OutlineActionButton(
                    label = state.sendLabel,
                    enabled = enabled && state.canSend,
                    busy = state.isSending,
                    onClick = onSend
                )
            }
        }
        if (state.codeSent && !state.verified) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AuthTextField(
                    value = state.code,
                    onValueChange = onCodeChange,
                    label = "인증번호 6자리",
                    keyboardType = KeyboardType.NumberPassword,
                    error = state.codeError,
                    helper = "10분 안에 입력해 주세요.",
                    imeAction = ImeAction.Done,
                    onImeAction = onVerify,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                )
                OutlineActionButton(
                    label = "확인",
                    enabled = enabled && state.canVerify,
                    busy = state.isVerifying,
                    onClick = onVerify
                )
            }
        }
    }
}

@Composable
fun OutlineActionButton(label: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = WearonShapes.Card,
        border = BorderStroke(1.dp, if (enabled) WearonColors.Ink else WearonColors.Line),
        modifier = Modifier.padding(top = 8.dp).height(52.dp)
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
        } else {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = WearonColors.Ink)
        }
    }
}
