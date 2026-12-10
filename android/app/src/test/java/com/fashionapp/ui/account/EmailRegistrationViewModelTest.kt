package com.fashionapp.ui.account

import com.fashionapp.data.model.EmailCodeRequest
import com.fashionapp.data.repository.AccountEmailRepository
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.EmailRegisterPrompt
import com.fashionapp.ui.login.LoginViewModel
import com.fashionapp.ui.mypage.EmailMenuLabel
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
import com.fashionapp.ui.signup.httpError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FR-38: the email prompt right after login and the My tab email registration. */
@OptIn(ExperimentalCoroutinesApi::class)
class EmailRegistrationViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val authApi = FakeAuthApi()
    private val emailApi = FakeAccountEmailApi()
    private val authRepository = AuthRepository(authApi, FakeTokenStore())
    private val prompt = EmailRegisterPrompt()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.login() {
        val vm = LoginViewModel(authRepository, prompt)
        vm.onLoginIdChange("wearon01")
        vm.onPasswordChange("abcd1234")
        var loggedIn = false
        vm.login { loggedIn = true }
        advanceUntilIdle()
        assertTrue(loggedIn)
    }

    // ---- 로그인 직후 안내

    @Test
    fun `id account without an email sees the prompt once after login`() = runTest(dispatcher) {
        authApi.profile = localProfile
        login()
        val promptVm = EmailPromptViewModel(prompt)
        assertTrue(promptVm.visible.value)

        // 나중에 하기: gone until the next login
        promptVm.onLater()
        assertFalse(promptVm.visible.value)

        login()
        assertTrue(promptVm.visible.value)
    }

    @Test
    fun `id account with a verified email does not see the prompt`() = runTest(dispatcher) {
        authApi.profile = localProfile.copy(email = "me@example.com", emailVerifiedAt = "2026-12-01T10:00:00")
        login()
        assertFalse(prompt.visible.value)
    }

    @Test
    fun `social accounts never see the prompt`() {
        assertFalse(EmailRegisterPrompt.needsEmail(localProfile.copy(provider = "google")))
        assertFalse(EmailRegisterPrompt.needsEmail(localProfile.copy(provider = "kakao")))
        assertFalse(EmailRegisterPrompt.needsEmail(null))
        assertTrue(EmailRegisterPrompt.needsEmail(localProfile))
    }

    @Test
    fun `prompt register button closes the sheet and opens registration`() = runTest(dispatcher) {
        authApi.profile = localProfile
        login()
        val promptVm = EmailPromptViewModel(prompt)
        var opened = false

        promptVm.onRegister { opened = true }

        assertTrue(opened)
        assertFalse(promptVm.visible.value)
    }

    @Test
    fun `session end clears the prompt`() = runTest(dispatcher) {
        authApi.profile = localProfile
        login()
        prompt.clear()
        assertFalse(prompt.visible.value)
    }

    // ---- 마이 탭 이메일 등록

    private fun TestScope.registerVm(): EmailRegisterViewModel {
        val vm = EmailRegisterViewModel(authRepository, AccountEmailRepository(emailApi), prompt)
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `email is saved only after the mailed code is confirmed`() = runTest(dispatcher) {
        authApi.profile = localProfile
        val vm = registerVm()
        assertNull(vm.state.value.registeredEmail)

        vm.onEmailChange("Me@Example.com")
        vm.sendCode()
        advanceUntilIdle()
        assertEquals(listOf("Me@Example.com"), emailApi.registerCodes)
        assertTrue(emailApi.registerRequests.isEmpty())
        assertFalse(vm.state.value.saved)

        vm.onCodeChange("123456")
        vm.verifyCode()
        advanceUntilIdle()

        assertEquals(listOf(EmailCodeRequest("Me@Example.com", "123456")), emailApi.registerRequests)
        assertTrue(vm.state.value.saved)
        assertEquals("me@example.com", vm.state.value.registeredEmail)
    }

    @Test
    fun `wrong code does not save the email`() = runTest(dispatcher) {
        authApi.profile = localProfile
        val vm = registerVm()
        vm.onEmailChange("me@example.com")
        vm.sendCode()
        advanceUntilIdle()
        emailApi.verifyError = httpError(400, "인증번호가 맞지 않아요.")

        vm.onCodeChange("000000")
        vm.verifyCode()
        advanceUntilIdle()

        assertFalse(vm.state.value.saved)
        assertEquals("인증번호가 맞지 않아요.", vm.state.value.code.codeError)
    }

    @Test
    fun `registration screen shows the email already linked`() = runTest(dispatcher) {
        authApi.profile = localProfile.copy(email = "me@example.com", emailVerifiedAt = "2026-12-01T10:00:00")
        val vm = registerVm()
        assertEquals("me@example.com", vm.state.value.registeredEmail)
    }

    @Test
    fun `opening registration from the prompt does not show the prompt again`() = runTest(dispatcher) {
        authApi.profile = localProfile
        login()
        assertTrue(prompt.visible.value)
        registerVm()
        assertFalse(prompt.visible.value)
    }

    @Test
    fun `my tab row shows the email prefix or 미등록`() {
        assertEquals("이메일 등록", EmailMenuLabel.label(localProfile))
        assertEquals("미등록", EmailMenuLabel.value(localProfile))

        val registered = localProfile.copy(email = "wearon.me@example.com", emailVerifiedAt = "2026-12-01T10:00:00")
        assertEquals("이메일 변경", EmailMenuLabel.label(registered))
        assertEquals("wearon.me", EmailMenuLabel.value(registered))
    }
}
