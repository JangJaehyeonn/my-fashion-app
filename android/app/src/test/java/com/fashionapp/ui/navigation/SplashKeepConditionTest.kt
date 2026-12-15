package com.fashionapp.ui.navigation

import com.fashionapp.data.repository.AppOpenReporter
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.FittingGarmentHandoff
import com.fashionapp.data.repository.OnboardingGate
import com.fashionapp.data.repository.UserSessionReset
import com.fashionapp.ui.onboarding.FakeOnboardingStore
import com.fashionapp.ui.onboarding.OnboardingFakeClothesApi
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** FR-22 (#174): the splash stays until the first screen is decided, never longer than 2 seconds. */
@OptIn(ExperimentalCoroutinesApi::class)
class SplashKeepConditionTest {

    private var now = 10_000L
    private var ready = false
    private fun condition() = SplashKeepCondition(isReady = { ready }, nowMillis = { now })

    @Test
    fun `keeps the splash while the first screen is not decided`() {
        val keep = condition()
        now += 500
        assertTrue(keep.shouldKeepOnScreen())
    }

    @Test
    fun `releases the splash as soon as the first screen is ready`() {
        val keep = condition()
        now += 300
        ready = true
        assertFalse(keep.shouldKeepOnScreen())
    }

    @Test
    fun `releases the splash after 2 seconds even when not ready`() {
        val keep = condition()
        now += 1_999
        assertTrue(keep.shouldKeepOnScreen())
        now += 1
        assertFalse(keep.shouldKeepOnScreen())
    }

    @Test
    fun `the cap is 2 seconds`() {
        assertEquals(2_000L, SplashKeepCondition.MAX_SPLASH_MILLIS)
    }

    // ---- MainViewModel.startReady drives isReady

    private val dispatcher = StandardTestDispatcher()
    private val authApi = FakeAuthApi()
    private val tokens = FakeTokenStore()
    private val clock = MutableClock(Instant.parse("2026-12-15T01:00:00Z"))
    private val gate = OnboardingGate(
        ClothesRepository(OnboardingFakeClothesApi()), AuthRepository(authApi, tokens), FakeOnboardingStore(), clock
    )
    private val vm by lazy {
        MainViewModel(
            AuthRepository(authApi, tokens),
            AppOpenReporter(FakeEventApi(), FakeAppOpenStore(), clock),
            gate,
            UserSessionReset(ClosetChanges(), FittingGarmentHandoff(), gate)
        )
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `start is not ready before the login state check`() {
        assertFalse(vm.startReady.value)
    }

    @Test
    fun `start is ready after the login check without a token`() = runTest(dispatcher) {
        vm.checkLoginState { }
        advanceUntilIdle()
        assertTrue(vm.startReady.value)
    }

    @Test
    fun `start is ready after the login check with a token and the first screen is already set`() = runTest(dispatcher) {
        tokens.saveTokens("access", "refresh")
        var decidedBeforeReady: Boolean? = null

        vm.checkLoginState { decidedBeforeReady = !vm.startReady.value }
        advanceUntilIdle()

        assertEquals(true, decidedBeforeReady)
        assertTrue(vm.startReady.value)
    }

    @Test
    fun `the splash condition releases once the view model is ready`() = runTest(dispatcher) {
        val keep = SplashKeepCondition(isReady = { vm.startReady.value }, nowMillis = { now })
        assertTrue(keep.shouldKeepOnScreen())

        vm.checkLoginState { }
        advanceUntilIdle()

        assertFalse(keep.shouldKeepOnScreen())
    }
}
