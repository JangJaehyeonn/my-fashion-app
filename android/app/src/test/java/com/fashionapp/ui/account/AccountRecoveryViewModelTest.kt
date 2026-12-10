package com.fashionapp.ui.account

import com.fashionapp.data.model.PasswordResetCodeRequest
import com.fashionapp.data.model.PasswordResetRequest
import com.fashionapp.data.repository.AccountEmailRepository
import com.fashionapp.ui.signup.httpError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FR-38 아이디 찾기·비밀번호 재설정 screens. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountRecoveryViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val api = FakeAccountEmailApi()
    private val repository = AccountEmailRepository(api)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    // ---- 아이디 찾기

    @Test
    fun `find id shows the same notice for any valid email`() = runTest(dispatcher) {
        val vm = FindIdViewModel(repository)
        assertFalse(vm.state.value.canSend)

        vm.onEmailChange(" me@example.com ")
        assertTrue(vm.state.value.canSend)
        vm.send()
        advanceUntilIdle()

        assertEquals(listOf("me@example.com"), api.findIdRequests)
        assertEquals(MSG_MAIL_SENT_IF_MATCH, vm.state.value.sentNotice)
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.isSending)
    }

    @Test
    fun `find id with a malformed email does not call the server`() = runTest(dispatcher) {
        val vm = FindIdViewModel(repository)
        vm.onEmailChange("not-an-email")
        vm.send()
        advanceUntilIdle()

        assertTrue(api.findIdRequests.isEmpty())
        assertEquals("이메일 주소를 확인해 주세요.", vm.state.value.error)
    }

    @Test
    fun `find id shows the send limit and mail unavailable messages`() = runTest(dispatcher) {
        val vm = FindIdViewModel(repository)
        vm.onEmailChange("me@example.com")
        api.sendError = httpError(429, "메일은 1분에 한 번 보낼 수 있어요. 잠시 후 다시 시도해 주세요.")
        vm.send()
        advanceUntilIdle()
        assertEquals("메일은 1분에 한 번 보낼 수 있어요. 잠시 후 다시 시도해 주세요.", vm.state.value.error)
        assertNull(vm.state.value.sentNotice)

        api.sendError = httpError(503, "지금은 메일을 보낼 수 없어요")
        vm.send()
        advanceUntilIdle()
        assertEquals("지금은 메일을 보낼 수 없어요", vm.state.value.error)
    }

    // ---- 비밀번호 재설정

    private fun TestScope.requestResetCode(vm: PasswordResetViewModel) {
        vm.onLoginIdChange("wearon01")
        vm.onEmailChange("me@example.com")
        vm.requestCode()
        advanceUntilIdle()
    }

    @Test
    fun `reset code request shows the same notice and opens the code step`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        assertFalse(vm.state.value.codeRequested)

        vm.onLoginIdChange("wearon01")
        vm.onEmailChange("me@example.com")
        vm.requestCode()
        runCurrent()

        assertEquals(listOf(PasswordResetCodeRequest("wearon01", "me@example.com")), api.resetCodeRequests)
        assertTrue(vm.state.value.codeRequested)
        assertEquals(MSG_MAIL_SENT_IF_MATCH, vm.state.value.sentNotice)
        assertEquals("다시 보내기 (60초)", vm.state.value.requestLabel)
        assertFalse(vm.state.value.canRequest)

        advanceUntilIdle()
        assertTrue(vm.state.value.canRequest)
    }

    @Test
    fun `reset code needs a login id and an email`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        vm.onEmailChange("me@example.com")
        vm.requestCode()
        assertEquals("아이디를 입력해 주세요.", vm.state.value.requestError)

        vm.onLoginIdChange("wearon01")
        vm.onEmailChange("bad")
        vm.requestCode()
        advanceUntilIdle()
        assertEquals("이메일 주소를 확인해 주세요.", vm.state.value.requestError)
        assertTrue(api.resetCodeRequests.isEmpty())
    }

    @Test
    fun `password is reset with code and a new password that follows the signup rule`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        requestResetCode(vm)

        // Too short, then not matching: nothing is sent
        vm.onCodeChange("123456")
        vm.onNewPasswordChange("abc1")
        vm.onConfirmChange("abc1")
        vm.submit { error("must not finish") }
        assertEquals("비밀번호는 영문과 숫자를 포함해 8~64자여야 해요.", vm.state.value.newPasswordError)
        vm.onNewPasswordChange("newpass123")
        vm.submit { error("must not finish") }
        assertEquals("비밀번호가 일치하지 않아요.", vm.state.value.confirmError)
        advanceUntilIdle()
        assertTrue(api.resetRequests.isEmpty())

        vm.onConfirmChange("newpass123")
        var notice: String? = null
        vm.submit { notice = it }
        advanceUntilIdle()

        assertEquals(listOf(PasswordResetRequest("wearon01", "me@example.com", "123456", "newpass123")), api.resetRequests)
        assertEquals(MSG_PASSWORD_RESET_DONE, notice)
        assertEquals("", vm.state.value.newPassword)
    }

    @Test
    fun `wrong or expired reset code shows the server message`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        requestResetCode(vm)
        api.resetError = httpError(400, "인증번호를 더 쓸 수 없어요. 인증번호를 다시 받아 주세요.")

        vm.onCodeChange("654321")
        vm.onNewPasswordChange("newpass123")
        vm.onConfirmChange("newpass123")
        vm.submit { error("must not finish") }
        advanceUntilIdle()

        assertEquals("인증번호를 더 쓸 수 없어요. 인증번호를 다시 받아 주세요.", vm.state.value.submitError)
        assertFalse(vm.state.value.isSubmitting)
    }

    @Test
    fun `code must be six digits`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        requestResetCode(vm)
        vm.onCodeChange("12 34")
        assertEquals("1234", vm.state.value.code)
        vm.onNewPasswordChange("newpass123")
        vm.onConfirmChange("newpass123")

        vm.submit { error("must not finish") }
        advanceUntilIdle()

        assertEquals("인증번호 6자리를 입력해 주세요.", vm.state.value.codeError)
        assertTrue(api.resetRequests.isEmpty())
    }

    @Test
    fun `changing the login id starts the reset over`() = runTest(dispatcher) {
        val vm = PasswordResetViewModel(repository)
        requestResetCode(vm)
        vm.onCodeChange("123456")

        vm.onLoginIdChange("someone")

        assertFalse(vm.state.value.codeRequested)
        assertEquals("", vm.state.value.code)
        assertEquals("me@example.com", vm.state.value.email)
        assertTrue(vm.state.value.canRequest)
    }
}
