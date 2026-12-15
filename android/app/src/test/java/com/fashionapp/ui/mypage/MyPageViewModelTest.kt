package com.fashionapp.ui.mypage

import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.ui.common.NetworkErrors
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
import com.fashionapp.ui.signup.httpError
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FR-39: a failed profile load is a notice with retry, not a nameless "사용자" profile. */
@OptIn(ExperimentalCoroutinesApi::class)
class MyPageViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val authApi = FakeAuthApi()
    private val vm by lazy { MyPageViewModel(AuthRepository(authApi, FakeTokenStore())) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a failed profile load shows the failure notice and resume reloads it`() = runTest(dispatcher) {
        val id = authApi.profileId
        authApi.profileId = null
        vm.loadProfile()
        advanceUntilIdle()
        assertTrue(vm.profileFailed.value)
        assertEquals("프로필을 불러오지 못했어요", MSG_PROFILE_FAILED)

        authApi.profileId = id
        vm.onResume()
        advanceUntilIdle()

        assertFalse(vm.profileFailed.value)
        assertNotNull(vm.profile.value)
    }

    // ---- FR-39 (#173): connection wording and no body profile card on failure

    @Test
    fun `a lost connection says so and hides the body profile card`() = runTest(dispatcher) {
        authApi.profileError = UnknownHostException("offline")
        vm.loadProfile()
        advanceUntilIdle()

        assertTrue(vm.profileFailed.value)
        assertEquals(NetworkErrors.MSG_NETWORK, vm.profileNotice.value)
        assertEquals("인터넷 연결을 확인하고 다시 시도해 주세요.", vm.profileNotice.value)
        assertFalse(vm.showBodyProfileCard.value)
    }

    @Test
    fun `a server error says the server is unstable and hides the body profile card`() = runTest(dispatcher) {
        authApi.profileError = httpError(500, "Internal Server Error")
        vm.loadProfile()
        advanceUntilIdle()

        assertEquals("서버가 잠시 불안정해요. 잠시 후 다시 시도해 주세요.", vm.profileNotice.value)
        assertFalse(vm.showBodyProfileCard.value)
    }

    @Test
    fun `other failures keep the generic notice, and a retry brings the card back`() = runTest(dispatcher) {
        authApi.profileError = RuntimeException("boom")
        vm.loadProfile()
        advanceUntilIdle()
        assertEquals(MSG_PROFILE_FAILED, vm.profileNotice.value)
        assertFalse(vm.showBodyProfileCard.value)

        authApi.profileError = null
        vm.loadProfile()
        advanceUntilIdle()

        assertFalse(vm.profileFailed.value)
        assertTrue(vm.showBodyProfileCard.value)
    }

    @Test
    fun `a failed refresh keeps the shown profile without the notice`() = runTest(dispatcher) {
        vm.loadProfile()
        advanceUntilIdle()
        authApi.profileId = null

        vm.loadProfile()
        advanceUntilIdle()

        assertFalse(vm.profileFailed.value)
        assertNotNull(vm.profile.value)
        assertTrue(vm.showBodyProfileCard.value)
    }
}
