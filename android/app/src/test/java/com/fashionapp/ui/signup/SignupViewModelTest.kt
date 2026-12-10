package com.fashionapp.ui.signup

import com.fashionapp.data.model.AgreementItem
import com.fashionapp.data.model.Agreements
import com.fashionapp.data.model.MSG_AGREE_REQUIRED
import com.fashionapp.data.model.SignupRequest
import com.fashionapp.data.repository.AccountEmailRepository
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.ui.account.FakeAccountEmailApi
import com.fashionapp.ui.account.MSG_CODE_SENT
import com.fashionapp.ui.account.MSG_EMAIL_VERIFIED
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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

@OptIn(ExperimentalCoroutinesApi::class)
class SignupViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val api = FakeAuthApi()
    private val emailApi = FakeAccountEmailApi()
    private val tokens = FakeTokenStore()
    private val vm by lazy { SignupViewModel(AuthRepository(api, tokens), AccountEmailRepository(emailApi)) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.fillValidFields() {
        vm.onLoginIdChange("wearon01")
        vm.checkLoginId()
        advanceUntilIdle()
        vm.onPasswordChange("abcd1234")
        vm.onPasswordConfirmChange("abcd1234")
        vm.onNicknameChange(" 웨어온 ")
        verifyEmail()
    }

    // FR-38: email → code by mail → confirmed code
    private fun TestScope.verifyEmail(email: String = "Me@Example.com") {
        vm.onEmailChange(email)
        vm.sendEmailCode()
        advanceUntilIdle()
        vm.onEmailCodeChange("123456")
        vm.verifyEmailCode()
        advanceUntilIdle()
    }

    @Test
    fun `signup button is enabled only after every required agreement is checked`() = runTest(dispatcher) {
        verifyEmail()
        assertFalse(vm.form.value.canSubmit)

        vm.onAgreementChange(AgreementItem.TERMS, true)
        assertFalse(vm.form.value.canSubmit)
        vm.onAgreementChange(AgreementItem.PRIVACY, true)
        assertFalse(vm.form.value.canSubmit)
        vm.onAgreementChange(AgreementItem.AGE_OVER_14, true)
        assertTrue(vm.form.value.canSubmit)

        vm.onAgreementChange(AgreementItem.TERMS, false)
        assertFalse(vm.form.value.canSubmit)
    }

    @Test
    fun `all agreement checks and clears every item consistently`() = runTest(dispatcher) {
        verifyEmail()
        vm.onAllAgreementsChange(true)
        assertEquals(Agreements(terms = true, privacy = true, ageOver14 = true), vm.form.value.agreements)
        assertTrue(vm.form.value.agreements.all)
        assertTrue(vm.form.value.canSubmit)

        // Unchecking one item also unchecks "전체 동의"
        vm.onAgreementChange(AgreementItem.AGE_OVER_14, false)
        assertFalse(vm.form.value.agreements.all)
        assertTrue(vm.form.value.agreements.terms)
        assertTrue(vm.form.value.agreements.privacy)

        // Checking every item one by one turns "전체 동의" back on
        vm.onAgreementChange(AgreementItem.AGE_OVER_14, true)
        assertTrue(vm.form.value.agreements.all)

        vm.onAllAgreementsChange(false)
        assertEquals(Agreements(), vm.form.value.agreements)
        assertFalse(vm.form.value.canSubmit)
    }

    @Test
    fun `submit sends all three agreements in the signup body`() = runTest(dispatcher) {
        fillValidFields()
        vm.onAllAgreementsChange(true)
        var signedUp = false

        vm.submit { signedUp = true }
        assertTrue(vm.form.value.isSubmitting)
        assertFalse(vm.form.value.canSubmit)
        advanceUntilIdle()

        assertTrue(signedUp)
        assertEquals(
            listOf(
                SignupRequest(
                    "wearon01", "abcd1234", "웨어온", ageOver14 = true, termsAgreed = true, privacyAgreed = true,
                    email = "Me@Example.com", emailVerificationToken = "proof-token"
                )
            ),
            api.signupRequests
        )
        assertEquals("access", tokens.accessToken.value)
        assertFalse(vm.form.value.isSubmitting)
    }

    @Test
    fun `submit without every agreement does not call the server and shows a guide`() = runTest(dispatcher) {
        fillValidFields()
        vm.onAgreementChange(AgreementItem.TERMS, true)
        vm.onAgreementChange(AgreementItem.AGE_OVER_14, true)

        vm.submit { error("must not sign up") }
        advanceUntilIdle()

        assertTrue(api.signupRequests.isEmpty())
        assertEquals(MSG_AGREE_REQUIRED, vm.form.value.agreementError)

        vm.onAgreementChange(AgreementItem.PRIVACY, true)
        assertNull(vm.form.value.agreementError)
    }

    @Test
    fun `server rejection for missing agreement shows the server message`() = runTest(dispatcher) {
        fillValidFields()
        vm.onAllAgreementsChange(true)
        api.signupError = httpError(400, "이용약관과 개인정보처리방침에 동의해 주세요.")

        vm.submit { error("must not sign up") }
        advanceUntilIdle()

        assertEquals("이용약관과 개인정보처리방침에 동의해 주세요.", vm.form.value.generalError)
        assertFalse(vm.form.value.isSubmitting)
        assertTrue(vm.form.value.canSubmit)
    }

    // ---- FR-38 email verification

    @Test
    fun `signup button stays off until the email code is confirmed`() = runTest(dispatcher) {
        vm.onAllAgreementsChange(true)
        vm.onEmailChange("me@example.com")
        assertFalse(vm.form.value.canSubmit)

        vm.sendEmailCode()
        advanceUntilIdle()
        assertEquals(listOf("me@example.com"), emailApi.sentSignupCodes)
        assertTrue(vm.form.value.email.codeSent)
        assertEquals(MSG_CODE_SENT, vm.form.value.email.notice)
        assertFalse(vm.form.value.canSubmit)

        vm.onEmailCodeChange("12a3456789")
        assertEquals("123456", vm.form.value.email.code)
        vm.verifyEmailCode()
        advanceUntilIdle()

        assertTrue(vm.form.value.email.verified)
        assertEquals(MSG_EMAIL_VERIFIED, vm.form.value.email.notice)
        assertEquals("proof-token", vm.form.value.emailVerificationToken)
        assertTrue(vm.form.value.canSubmit)
    }

    @Test
    fun `resend shows the seconds left and works again after a minute`() = runTest(dispatcher) {
        vm.onEmailChange("me@example.com")
        assertEquals("인증번호 보내기", vm.form.value.email.sendLabel)
        vm.sendEmailCode()
        runCurrent()

        assertEquals("다시 보내기 (60초)", vm.form.value.email.sendLabel)
        assertFalse(vm.form.value.email.canSend)
        advanceTimeBy(30_001)
        assertEquals("다시 보내기 (30초)", vm.form.value.email.sendLabel)
        vm.sendEmailCode()
        runCurrent()
        assertEquals(1, emailApi.sentSignupCodes.size)

        advanceUntilIdle()
        assertEquals("다시 보내기", vm.form.value.email.sendLabel)
        assertTrue(vm.form.value.email.canSend)
    }

    @Test
    fun `wrong code shows the server message and keeps signup off`() = runTest(dispatcher) {
        vm.onAllAgreementsChange(true)
        vm.onEmailChange("me@example.com")
        vm.sendEmailCode()
        advanceUntilIdle()
        emailApi.verifyError = httpError(400, "인증번호가 맞지 않아요.")

        vm.onEmailCodeChange("000000")
        vm.verifyEmailCode()
        advanceUntilIdle()

        assertEquals("인증번호가 맞지 않아요.", vm.form.value.email.codeError)
        assertFalse(vm.form.value.email.verified)
        assertFalse(vm.form.value.canSubmit)
    }

    @Test
    fun `email linked to another id account cannot get a code`() = runTest(dispatcher) {
        emailApi.sendError = httpError(409, "이미 다른 아이디에 연결된 이메일이에요.")
        vm.onEmailChange("taken@example.com")
        vm.sendEmailCode()
        advanceUntilIdle()

        assertEquals("이미 다른 아이디에 연결된 이메일이에요.", vm.form.value.emailError)
        assertFalse(vm.form.value.email.codeSent)
    }

    @Test
    fun `mail unavailable shows the 503 message`() = runTest(dispatcher) {
        emailApi.sendError = httpError(503, "지금은 메일을 보낼 수 없어요")
        vm.onEmailChange("me@example.com")
        vm.sendEmailCode()
        advanceUntilIdle()

        assertEquals("지금은 메일을 보낼 수 없어요", vm.form.value.emailError)
    }

    @Test
    fun `changing the email after verification asks for a new code`() = runTest(dispatcher) {
        verifyEmail()
        vm.onAllAgreementsChange(true)
        assertTrue(vm.form.value.canSubmit)

        vm.onEmailChange("other@example.com")

        assertFalse(vm.form.value.email.verified)
        assertNull(vm.form.value.emailVerificationToken)
        assertFalse(vm.form.value.canSubmit)
    }

    @Test
    fun `submit without a verified email does not call the server`() = runTest(dispatcher) {
        vm.onLoginIdChange("wearon01")
        vm.checkLoginId()
        advanceUntilIdle()
        vm.onPasswordChange("abcd1234")
        vm.onPasswordConfirmChange("abcd1234")
        vm.onNicknameChange("웨어온")
        vm.onAllAgreementsChange(true)

        vm.submit { error("must not sign up") }
        advanceUntilIdle()

        assertTrue(api.signupRequests.isEmpty())
        assertEquals(MSG_EMAIL_VERIFY_REQUIRED, vm.form.value.emailError)
    }

    @Test
    fun `server saying the email is already linked sends the user back to verification`() = runTest(dispatcher) {
        fillValidFields()
        vm.onAllAgreementsChange(true)
        api.signupError = httpError(409, "이미 다른 아이디에 연결된 이메일이에요.")

        vm.submit { error("must not sign up") }
        advanceUntilIdle()

        assertEquals("이미 다른 아이디에 연결된 이메일이에요.", vm.form.value.emailError)
        assertFalse(vm.form.value.email.verified)
        assertEquals(IdCheck.AVAILABLE, vm.form.value.idCheck)
        assertFalse(vm.form.value.canSubmit)
        assertFalse(vm.form.value.isSubmitting)
    }
}
