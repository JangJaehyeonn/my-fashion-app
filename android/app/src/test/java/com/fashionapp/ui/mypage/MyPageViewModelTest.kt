package com.fashionapp.ui.mypage

import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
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

    @Test
    fun `a failed refresh keeps the shown profile without the notice`() = runTest(dispatcher) {
        vm.loadProfile()
        advanceUntilIdle()
        authApi.profileId = null

        vm.loadProfile()
        advanceUntilIdle()

        assertFalse(vm.profileFailed.value)
        assertNotNull(vm.profile.value)
    }
}
