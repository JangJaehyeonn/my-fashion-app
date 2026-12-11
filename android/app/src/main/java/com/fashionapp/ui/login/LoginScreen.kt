package com.fashionapp.ui.login

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fashionapp.BuildConfig
import com.fashionapp.ui.common.AuthTextField
import com.fashionapp.ui.common.ErrorRed
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonBrushes
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/**
 * 로그인 (FR-41): 위쪽 HeroGradient 영역(로고·한 줄 소개·장점 칩 3개) + 아래 흰 시트(FR-38 로그인 요소).
 * [message]·[isLoggingIn]은 OAuth 딥링크 처리 결과(MainViewModel), 아이디 로그인 상태는 [LoginViewModel].
 */
@Composable
fun LoginScreen(
    message: String? = null,
    isLoggingIn: Boolean = false,
    onLoginStart: () -> Unit = {},
    onLoggedIn: () -> Unit = {},
    onSignUp: (() -> Unit)? = null,
    onFindId: (() -> Unit)? = null,
    onResetPassword: (() -> Unit)? = null,
    // FR-38: e.g. "비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요." after a password reset
    notice: String? = null,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val oauth2BaseUrl = BuildConfig.OAUTH2_BASE_URL
    val loginId by viewModel.loginId.collectAsState()
    val password by viewModel.password.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val error by viewModel.error.collectAsState()
    val busy = isLoading || isLoggingIn

    // client=app: 로그인이 실패하면 서버가 웹이 아니라 앱 딥링크(?error=...)로 돌려보내도록 표시
    fun launchLogin(provider: String) {
        onLoginStart()
        CustomTabsIntent.Builder().build().launchUrl(
            context,
            Uri.parse("$oauth2BaseUrl/oauth2/authorization/$provider?client=app")
        )
    }

    fun submit() {
        focusManager.clearFocus()
        onLoginStart()
        viewModel.login(onLoggedIn)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WearonColors.White)
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        LoginHero(Modifier.fillMaxWidth().height(loginHeroHeightDp(LocalConfiguration.current.screenHeightDp).dp))
        // FR-41: white sheet with 24dp top corners over the bottom of the gradient
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = -SHEET_OVERLAP)
                .clip(WearonShapes.Sheet)
                .background(WearonColors.White)
                .padding(start = 32.dp, end = 32.dp, top = 32.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LoginForm(
                loginId = loginId,
                password = password,
                busy = busy,
                error = error,
                message = message,
                notice = notice,
                viewModel = viewModel,
                onSubmit = ::submit,
                onSignUp = onSignUp,
                onFindId = onFindId,
                onResetPassword = onResetPassword,
                onOAuth = ::launchLogin
            )
        }
    }
}

private const val HERO_HEIGHT_RATIO = 0.28f
private const val HERO_MAX_HEIGHT_DP = 240
private val SHEET_OVERLAP = 24.dp

/** FR-41 chip height on the login gradient (ui-spec: 32dp). */
internal const val LOGIN_CHIP_HEIGHT_DP = 32

/**
 * FR-41 hero height: about 28% of the screen height, capped at 240dp, so the Google·Kakao buttons
 * fit without scrolling on the reference device (about 780dp tall).
 */
internal fun loginHeroHeightDp(screenHeightDp: Int): Int =
    minOf(Math.round(screenHeightDp * HERO_HEIGHT_RATIO), HERO_MAX_HEIGHT_DP)

/** FR-41 strengths shown as chips on the login gradient. */
internal val LOGIN_STRENGTHS = listOf(
    "매장에서 찍으면 살까 말까 판정",
    "+N 코디로 얼마나 입을지 숫자로",
    "날씨에 맞춘 오늘 코디"
)

internal const val LOGIN_TAGLINE = "잘 사게 도와주는 AI 옷장"

/** FR-41 top area: HeroGradient with the logo, one-line intro and three strength chips (Ink text only). */
@Composable
private fun LoginHero(modifier: Modifier) {
    Column(
        modifier = modifier
            .background(WearonBrushes.Hero)
            .padding(start = 28.dp, end = 28.dp, bottom = SHEET_OVERLAP + 20.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Light, color = WearonColors.Ink)) { append("Wear") }
                withStyle(SpanStyle(fontWeight = FontWeight.Black, color = WearonColors.LogoOn)) { append("on") }
            },
            fontSize = 40.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(LOGIN_TAGLINE, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Ink)
        Spacer(Modifier.height(14.dp))
        // FR-41 (2026-12-11): one horizontally scrolling row of 32dp chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LOGIN_STRENGTHS.forEach { label -> StrengthChip(label) }
        }
    }
}

/** Semi-transparent white (60%) pill with Ink text, fixed at [LOGIN_CHIP_HEIGHT_DP]. */
@Composable
private fun StrengthChip(label: String) {
    Box(
        modifier = Modifier
            .height(LOGIN_CHIP_HEIGHT_DP.dp)
            .clip(WearonShapes.Pill)
            .background(WearonColors.White.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = WearonColors.Ink, maxLines = 1, softWrap = false)
    }
}

/** Existing login elements (FR-38): id/password, recovery links, sign-up and OAuth buttons. */
@Composable
private fun LoginForm(
    loginId: String,
    password: String,
    busy: Boolean,
    error: String?,
    message: String?,
    notice: String?,
    viewModel: LoginViewModel,
    onSubmit: () -> Unit,
    onSignUp: (() -> Unit)?,
    onFindId: (() -> Unit)?,
    onResetPassword: (() -> Unit)?,
    onOAuth: (String) -> Unit
) {
    AuthTextField(
        value = loginId,
        onValueChange = viewModel::onLoginIdChange,
        label = "아이디",
        contentType = ContentType.Username,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(10.dp))
    AuthTextField(
        value = password,
        onValueChange = viewModel::onPasswordChange,
        label = "비밀번호",
        contentType = ContentType.Password,
        isPassword = true,
        enabled = !busy,
        imeAction = ImeAction.Done,
        onImeAction = onSubmit,
        modifier = Modifier.fillMaxWidth()
    )

    // 아이디 로그인 오류가 우선, 없으면 OAuth 결과 안내 — 버튼 위치가 흔들리지 않게 고정 높이
    Box(modifier = Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
        when {
            busy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            error != null -> Text(text = error, fontSize = 13.sp, color = ErrorRed, textAlign = TextAlign.Center)
            message != null -> Text(text = message, fontSize = 13.sp, color = ErrorRed, textAlign = TextAlign.Center)
            notice != null -> Text(text = notice, fontSize = 13.sp, color = WearonColors.Ink, textAlign = TextAlign.Center)
        }
    }

    GradientButton(
        onClick = onSubmit,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Text("로그인", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }

    // FR-38: 흐린 글자 "아이디 찾기 · 비밀번호 재설정"
    if (onFindId != null && onResetPassword != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecoveryLink("아이디 찾기", enabled = !busy, onClick = onFindId)
            Text("·", fontSize = 13.sp, color = WearonColors.SubText)
            RecoveryLink("비밀번호 재설정", enabled = !busy, onClick = onResetPassword)
        }
    }

    if (onSignUp != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "아이디로 가입하기",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = WearonColors.Ink,
            modifier = Modifier.clickable(enabled = !busy, onClick = onSignUp).padding(8.dp)
        )
    }

    Spacer(modifier = Modifier.height(20.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.weight(1f).height(1.dp).background(WearonColors.Line))
        Text("또는", fontSize = 12.sp, color = WearonColors.SubText, modifier = Modifier.padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(WearonColors.Line))
    }
    Spacer(modifier = Modifier.height(20.dp))

    // Google 로그인
    Button(
        onClick = { onOAuth("google") },
        enabled = !busy,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = WearonShapes.Pill,
        border = BorderStroke(1.dp, WearonColors.Line),
        colors = ButtonDefaults.buttonColors(
            containerColor = WearonColors.White,
            contentColor = WearonColors.Ink
        )
    ) {
        Text(text = "Google로 계속하기", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Kakao 로그인
    Button(
        onClick = { onOAuth("kakao") },
        enabled = !busy,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = WearonShapes.Pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = WearonColors.KakaoYellow,
            contentColor = WearonColors.Ink
        )
    ) {
        Text(text = "카카오로 계속하기", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Faint text link with a 44dp touch height. */
@Composable
private fun RecoveryLink(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.heightIn(min = 44.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 13.sp, color = WearonColors.SubText)
    }
}
