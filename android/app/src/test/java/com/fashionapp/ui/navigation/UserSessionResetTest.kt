package com.fashionapp.ui.navigation

import com.fashionapp.data.model.Agreements
import com.fashionapp.data.repository.AppOpenReporter
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.FittingGarmentHandoff
import com.fashionapp.data.repository.HandoffGarment
import com.fashionapp.data.repository.OnboardingGate
import com.fashionapp.data.repository.UserSessionReset
import com.fashionapp.ui.onboarding.FakeOnboardingStore
import com.fashionapp.ui.onboarding.OnboardingFakeClothesApi
import com.fashionapp.ui.onboarding.fakeOnboardingGate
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** FR-19 (#114): the session end empties every per-user singleton so the next account sees nothing of the previous one. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserSessionResetTest {

    private val dispatcher = StandardTestDispatcher()
    private val authApi = FakeAuthApi()
    private val tokens = FakeTokenStore()
    private val store = FakeOnboardingStore()
    private val clock = MutableClock(Instant.parse("2026-12-10T01:00:00Z"))
    private val closetChanges = ClosetChanges()
    private val handoff = FittingGarmentHandoff()
    private val gate = OnboardingGate(
        ClothesRepository(OnboardingFakeClothesApi()), AuthRepository(authApi, tokens), store, clock
    )
    private val reset = UserSessionReset(closetChanges, handoff, gate)

    private val vm by lazy {
        MainViewModel(
            AuthRepository(authApi, tokens),
            AppOpenReporter(FakeEventApi(), FakeAppOpenStore(), clock),
            gate,
            reset
        )
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** User A bought a piece (NEW badge), handed a photo to fitting and was seen by the onboarding gate. */
    private suspend fun leaveUserAState() {
        authApi.profileId = "user-a"
        closetChanges.notifyBought("a-clothes-1")
        handoff.put(HandoffGarment(byteArrayOf(1, 2, 3), "A의 셔츠"))
        gate.shouldShow()
    }

    @Test
    fun `clearing leaves none of the previous user's values`() = runTest(dispatcher) {
        leaveUserAState()
        assertEquals(setOf("a-clothes-1"), closetChanges.boughtIds.value)

        reset.clearUserState()

        assertTrue(closetChanges.boughtIds.value.isEmpty())
        assertNull(handoff.take())
        // The gate no longer remembers A: B's "나중에 하기" is saved for B, never for A
        authApi.profileId = "user-b"
        gate.dismissToday()
        assertNull(store.dismissedDate("user-a"))
        assertEquals("2026-12-10", store.dismissedDate("user-b"))
    }

    @Test
    fun `without clearing the gate would save B's choice for A (the bug this guards)`() = runTest(dispatcher) {
        leaveUserAState()
        authApi.profileId = "user-b"
        gate.dismissToday()
        assertEquals("2026-12-10", store.dismissedDate("user-a"))
    }

    @Test
    fun `ending the session clears the singletons and the age check`() = runTest(dispatcher) {
        leaveUserAState()
        vm.onAgeGateAllChange(true)

        vm.endSession()

        assertTrue(closetChanges.boughtIds.value.isEmpty())
        assertNull(handoff.take())
        assertEquals(Agreements(), vm.ageGateAgreements.value)
    }

    @Test
    fun `declining under 14 ends the session before going to login`() = runTest(dispatcher) {
        tokens.saveTokens("access", "refresh")
        leaveUserAState()

        vm.declineUnder14()
        advanceUntilIdle()

        assertTrue(closetChanges.boughtIds.value.isEmpty())
        assertNull(handoff.take())
        assertNull(tokens.accessToken.value)
    }

    @Test
    fun `starting without a token (expired or logged out) clears what the process kept`() = runTest(dispatcher) {
        leaveUserAState()
        var loggedIn: Boolean? = null

        vm.checkLoginState { loggedIn = it }
        advanceUntilIdle()

        assertEquals(false, loggedIn)
        assertTrue(closetChanges.boughtIds.value.isEmpty())
        assertNull(handoff.take())
    }

    @Test
    fun `starting with a token keeps the signed-in user's state`() = runTest(dispatcher) {
        tokens.saveTokens("access", "refresh")
        closetChanges.notifyBought("a-clothes-1")
        var loggedIn: Boolean? = null

        vm.checkLoginState { loggedIn = it }
        advanceUntilIdle()

        assertEquals(true, loggedIn)
        assertFalse(closetChanges.boughtIds.value.isEmpty())
    }
}

/** A session reset for MainViewModel tests that do not look at it. */
internal fun fakeUserSessionReset(gate: OnboardingGate = fakeOnboardingGate()): UserSessionReset =
    UserSessionReset(ClosetChanges(), FittingGarmentHandoff(), gate)
