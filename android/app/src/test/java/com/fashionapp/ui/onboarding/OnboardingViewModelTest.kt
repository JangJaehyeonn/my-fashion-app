package com.fashionapp.ui.onboarding

import com.fashionapp.data.api.ClothesApi
import com.fashionapp.data.datastore.OnboardingStore
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ClothesUpdateRequest
import com.fashionapp.data.repository.AppOpenReporter
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OnboardingGate
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.ui.closet.FakeSampleClosetApi
import com.fashionapp.ui.navigation.FakeAppOpenStore
import com.fashionapp.ui.navigation.FakeEventApi
import com.fashionapp.ui.navigation.MainViewModel
import com.fashionapp.ui.navigation.MutableClock
import com.fashionapp.ui.navigation.NavEvent
import com.fashionapp.ui.navigation.fakeUserSessionReset
import com.fashionapp.ui.purchase.FakeCompressor
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MultipartBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** FR-22: when the onboarding shows, and how its progress moves while registering. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val api = OnboardingFakeClothesApi()
    private val store = FakeOnboardingStore()
    private val clock = MutableClock(Instant.parse("2026-11-23T01:00:00Z"))
    private val closetChanges = ClosetChanges()
    private val authApi = FakeAuthApi()
    private val gate = OnboardingGate(ClothesRepository(api), AuthRepository(authApi, FakeTokenStore()), store, clock)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun mainViewModel() = MainViewModel(
        AuthRepository(FakeAuthApi(), FakeTokenStore()),
        AppOpenReporter(FakeEventApi(), FakeAppOpenStore(), clock),
        gate,
        fakeUserSessionReset(gate)
    )

    private fun TestScope.navEvents(vm: MainViewModel): List<NavEvent> {
        val events = mutableListOf<NavEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.navEvent.collect { events += it } }
        return events
    }

    private val sampleApi = FakeSampleClosetApi().apply { onCreated = { api.count += 8 } }

    private fun TestScope.onboarding(): OnboardingViewModel {
        val vm = OnboardingViewModel(
            ClothesRepository(api), closetChanges, gate, FakeCompressor(), SampleClosetRepository(sampleApi)
        )
        advanceUntilIdle()
        return vm
    }

    private fun photo() = PickedPhoto(open = { "photo".byteInputStream() }, mimeType = "image/jpeg")

    // ---- display condition

    @Test
    fun `a new account with no clothes sees the onboarding after login`() = runTest(dispatcher) {
        api.count = 0
        val vm = mainViewModel()
        val events = navEvents(vm)

        vm.checkOnboarding()
        advanceUntilIdle()

        assertEquals(listOf(NavEvent.ToOnboarding), events)
    }

    @Test
    fun `an account with 5 or more clothes does not see the onboarding`() = runTest(dispatcher) {
        api.count = 5
        val vm = mainViewModel()
        val events = navEvents(vm)

        vm.checkOnboarding()
        advanceUntilIdle()

        assertTrue(events.isEmpty())
        assertEquals(false, gate.shouldShow())
    }

    @Test
    fun `4 clothes still shows the onboarding`() = runTest(dispatcher) {
        api.count = 4
        assertEquals(true, gate.shouldShow())
    }

    @Test
    fun `the onboarding is decided once per session, not on every tab switch`() = runTest(dispatcher) {
        api.count = 0
        val vm = mainViewModel()
        val events = navEvents(vm)

        vm.checkOnboarding()
        vm.checkOnboarding()
        advanceUntilIdle()
        vm.checkOnboarding()
        advanceUntilIdle()

        assertEquals(listOf(NavEvent.ToOnboarding), events)
    }

    @Test
    fun `a failed closet load does not show it and asks again next time`() = runTest(dispatcher) {
        api.failList = true
        val vm = mainViewModel()
        val events = navEvents(vm)

        vm.checkOnboarding()
        advanceUntilIdle()
        assertTrue(events.isEmpty())

        api.failList = false
        vm.checkOnboarding()
        advanceUntilIdle()
        assertEquals(listOf(NavEvent.ToOnboarding), events)
    }

    @Test
    fun `later goes home and does not show again the same day`() = runTest(dispatcher) {
        api.count = 2
        onboarding().later()
        advanceUntilIdle()
        assertEquals("2026-11-23", store.dismissedDate("u1"))

        // Even after logging out and in again on the same day
        val main = mainViewModel()
        val events = navEvents(main)
        main.checkOnboarding()
        advanceUntilIdle()
        assertTrue(events.isEmpty())
        assertEquals(false, gate.shouldShow())
    }

    @Test
    fun `later shows again the next day while the closet is still small`() = runTest(dispatcher) {
        api.count = 2
        store.setDismissedDate("u1", "2026-11-23")
        assertEquals(false, gate.shouldShow())

        clock.now = Instant.parse("2026-11-24T01:00:00Z")
        assertEquals(true, gate.shouldShow())
    }

    @Test
    fun `another user still sees the onboarding the same day after user A put it off`() = runTest(dispatcher) {
        api.count = 2
        authApi.profileId = "user-a"
        assertEquals(true, gate.shouldShow())
        gate.dismissToday()
        assertEquals(false, gate.shouldShow())

        // A logs out, B (empty closet) signs up on the same device the same day
        authApi.profileId = "user-b"
        api.count = 0
        assertEquals(true, gate.shouldShow())

        // A's record is kept, B has none
        assertEquals("2026-11-23", store.dismissedDate("user-a"))
        assertNull(store.dismissedDate("user-b"))
    }

    @Test
    fun `user A logging in again the same day does not see it, but sees it the next day`() = runTest(dispatcher) {
        api.count = 2
        authApi.profileId = "user-a"
        gate.shouldShow()
        gate.dismissToday()

        authApi.profileId = "user-b"
        assertEquals(true, gate.shouldShow())

        authApi.profileId = "user-a"
        assertEquals(false, gate.shouldShow())

        clock.now = Instant.parse("2026-11-24T01:00:00Z")
        assertEquals(true, gate.shouldShow())
    }

    @Test
    fun `unknown user leaves the decision for later`() = runTest(dispatcher) {
        api.count = 0
        authApi.profileId = null
        assertNull(gate.shouldShow())

        // "나중에 하기" without a known user writes nothing
        gate.dismissToday()
        assertTrue(store.dates.isEmpty())
    }

    @Test
    fun `old device-wide dismissal does not hide the onboarding`() = runTest(dispatcher) {
        api.count = 0
        store.dates["dismissed_date"] = "2026-11-23"
        assertEquals(true, gate.shouldShow())
    }

    @Test
    fun `main screen does not open the onboarding while the user is unknown`() = runTest(dispatcher) {
        api.count = 0
        authApi.profileId = null
        val vm = mainViewModel()
        val events = navEvents(vm)
        vm.checkOnboarding()
        advanceUntilIdle()
        assertTrue(events.isEmpty())

        authApi.profileId = "user-b"
        vm.checkOnboarding()
        advanceUntilIdle()
        assertEquals(listOf(NavEvent.ToOnboarding), events)
    }

    // ---- progress

    @Test
    fun `progress starts from the current closet size`() = runTest(dispatcher) {
        api.count = 3
        val state = onboarding().state.value

        assertEquals(3, state.closetCount)
        assertEquals("3/5", state.progressText)
        assertFalse(state.isComplete)
        assertEquals(OnboardingState.TITLE_START, state.title)
        assertEquals("옷 5벌만 등록하면 살까 말까를 쓸 수 있어요", state.title)
        assertTrue(state.canPick)
    }

    // ---- description under the title

    @Test
    fun `under 5 pieces the line under the title explains what 살까 말까 does`() = runTest(dispatcher) {
        api.count = 4
        val state = onboarding().state.value

        assertEquals(OnboardingState.DESCRIPTION_START, state.description)
        assertEquals(
            "매장에서 살까 고민되는 옷을 찍으면, 내 옷장에 비슷한 옷이 있는지와 사면 코디가 몇 개 늘어나는지 알려드려요.",
            state.description
        )
    }

    @Test
    fun `reaching 5 pieces switches the line to the shopping tab guide`() = runTest(dispatcher) {
        api.count = 4
        val vm = onboarding()
        assertEquals(OnboardingState.DESCRIPTION_START, vm.state.value.description)

        vm.registerAll(listOf(photo()))
        advanceUntilIdle()

        val done = vm.state.value
        assertTrue(done.isComplete)
        assertEquals("이제 살까 말까를 써볼 수 있어요", done.title)
        assertEquals(OnboardingState.DESCRIPTION_DONE, done.description)
        assertEquals("쇼핑 탭에서 고민되는 옷을 찍어 보세요.", done.description)
    }

    @Test
    fun `the description follows the closet size, including before it is loaded`() {
        assertEquals(OnboardingState.DESCRIPTION_START, OnboardingState(closetCount = null).description)
        assertEquals(OnboardingState.DESCRIPTION_START, OnboardingState(closetCount = 0).description)
        assertEquals(OnboardingState.DESCRIPTION_DONE, OnboardingState(closetCount = 5).description)
        assertEquals(OnboardingState.DESCRIPTION_DONE, OnboardingState(closetCount = 8).description)
    }

    @Test
    fun `each registration moves the progress and 5 pieces shows the completion`() = runTest(dispatcher) {
        api.count = 3
        api.holdRegistrations = true
        val vm = onboarding()

        vm.registerAll(listOf(photo(), photo()))
        advanceUntilIdle()
        assertEquals("3/5", vm.state.value.progressText)
        assertEquals(OnboardingUpload(1, 2), vm.state.value.upload)
        assertEquals("1/2벌째 등록하는 중…", vm.state.value.uploadText)
        assertFalse(vm.state.value.canPick)

        api.release.send(Unit)
        advanceUntilIdle()
        assertEquals("4/5", vm.state.value.progressText)
        assertEquals(OnboardingUpload(2, 2), vm.state.value.upload)
        assertFalse(vm.state.value.isComplete)

        api.release.send(Unit)
        advanceUntilIdle()
        val done = vm.state.value
        assertEquals("5/5", done.progressText)
        assertTrue(done.isComplete)
        assertEquals("이제 살까 말까를 써볼 수 있어요", done.title)
        assertNull(done.upload)
        assertNull(done.message)
        assertFalse(done.canPick)
        assertEquals(2, api.registered)
        // The closet tab reloads with the new pieces
        assertEquals(1, closetChanges.version.value)
    }

    @Test
    fun `progress never goes above the goal`() = runTest(dispatcher) {
        api.count = 4
        val vm = onboarding()

        vm.registerAll(listOf(photo(), photo(), photo()))
        advanceUntilIdle()

        assertEquals(7, vm.state.value.closetCount)
        assertEquals("5/5", vm.state.value.progressText)
        assertTrue(vm.state.value.isComplete)
    }

    @Test
    fun `a failed registration does not move the progress`() = runTest(dispatcher) {
        api.count = 1
        api.failRegister = true
        val vm = onboarding()

        vm.registerAll(listOf(photo()))
        advanceUntilIdle()

        assertEquals("1/5", vm.state.value.progressText)
        assertEquals(OnboardingViewModel.MSG_REGISTER_FAILED, vm.state.value.message)
        assertEquals(0, closetChanges.version.value)
        assertTrue(vm.state.value.canPick)
    }

    // ---- FR-32 sample closet button

    @Test
    fun `the sample button is usable on an empty closet and disabled while it is being created`() = runTest(dispatcher) {
        api.count = 0
        sampleApi.hold = true
        val vm = onboarding()
        assertTrue(vm.state.value.canUseSample)
        assertEquals("샘플 옷장으로 먼저 써보기", vm.state.value.sampleButtonText)

        vm.createSampleCloset()
        advanceUntilIdle()
        assertTrue(vm.state.value.isCreatingSample)
        assertFalse(vm.state.value.canUseSample)
        assertFalse(vm.state.value.canPick)
        assertEquals("샘플 옷장을 만드는 중…", vm.state.value.sampleButtonText)

        // A second tap while waiting sends nothing
        vm.createSampleCloset()
        vm.registerAll(listOf(photo()))
        advanceUntilIdle()
        assertEquals(1, sampleApi.createCalls)
        assertEquals(0, api.registered)

        sampleApi.release.send(Unit)
        advanceUntilIdle()
        val done = vm.state.value
        assertFalse(done.isCreatingSample)
        assertEquals(8, done.closetCount)
        assertTrue(done.isComplete)
        assertEquals("5/5", done.progressText)
        assertNull(done.message)
        // The closet is complete, so the button goes away (no third sample set)
        assertFalse(done.canUseSample)
        assertEquals(1, closetChanges.version.value)
    }

    @Test
    fun `the sample button is not usable before the closet is loaded or once the closet is complete`() = runTest(dispatcher) {
        assertFalse(OnboardingState(closetCount = null).canUseSample)
        assertFalse(OnboardingState(closetCount = 5).canUseSample)
        assertFalse(OnboardingState(closetCount = 2, upload = OnboardingUpload(1, 2)).canUseSample)
        assertTrue(OnboardingState(closetCount = 2).canUseSample)
    }

    @Test
    fun `a failed sample closet keeps the progress and shows a message`() = runTest(dispatcher) {
        api.count = 1
        sampleApi.fail = true
        val vm = onboarding()

        vm.createSampleCloset()
        advanceUntilIdle()

        assertEquals("1/5", vm.state.value.progressText)
        assertFalse(vm.state.value.isCreatingSample)
        assertEquals(OnboardingViewModel.MSG_SAMPLE_FAILED, vm.state.value.message)
        assertEquals("샘플 옷장을 만들지 못했어요. 다시 시도해주세요.", vm.state.value.message)
        assertTrue(vm.state.value.canUseSample)
        assertEquals(0, closetChanges.version.value)
    }

    // ---- FR-39: background removal fallback notice

    private fun TestScope.onboardingWith(compressor: FakeCompressor): OnboardingViewModel {
        val vm = OnboardingViewModel(ClothesRepository(api), closetChanges, gate, compressor, SampleClosetRepository(sampleApi))
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `a registration whose background could not be removed still registers and says so once`() = runTest(dispatcher) {
        api.count = 0
        val vm = onboardingWith(FakeCompressor().apply { backgroundFailures = 1 })

        vm.registerAll(listOf(photo()))
        advanceUntilIdle()

        assertEquals(1, api.registered)
        assertEquals("1/5", vm.state.value.progressText)
        assertEquals("배경을 지우지 못해 원본 사진으로 등록했어요", vm.state.value.message)
    }

    @Test
    fun `several photos tell at the end how many went up as the original`() = runTest(dispatcher) {
        api.count = 0
        val vm = onboardingWith(FakeCompressor().apply { backgroundFailures = 2 })

        vm.registerAll(listOf(photo(), photo(), photo()))
        advanceUntilIdle()

        assertEquals(3, api.registered)
        assertEquals("2벌은 원본 사진으로 등록했어요", vm.state.value.message)
    }

    @Test
    fun `removed backgrounds add no notice`() = runTest(dispatcher) {
        api.count = 0
        val vm = onboardingWith(FakeCompressor())

        vm.registerAll(listOf(photo(), photo()))
        advanceUntilIdle()

        assertNull(vm.state.value.message)
    }
}

/** A MainViewModel gate for tests that do not care about the onboarding (closet already big enough). */
internal fun fakeOnboardingGate(): OnboardingGate =
    OnboardingGate(
        ClothesRepository(OnboardingFakeClothesApi().apply { count = 5 }),
        AuthRepository(FakeAuthApi(), FakeTokenStore()),
        FakeOnboardingStore(),
        java.time.Clock.systemUTC()
    )

internal class FakeOnboardingStore : OnboardingStore {
    val dates = mutableMapOf<String, String>()
    override fun dismissedDate(userId: String): String? = dates[userId]
    override fun setDismissedDate(userId: String, date: String) {
        dates[userId] = date
    }
}

internal class OnboardingFakeClothesApi : ClothesApi {
    override suspend fun updateStatus(
        request: com.fashionapp.data.model.ClothesStatusRequest
    ): ApiResponse<com.fashionapp.data.model.ClothesStatusResult> = error("unused")

    var count = 0
    var failList = false
    var failRegister = false
    var holdRegistrations = false
    var registered = 0
    val release = Channel<Unit>(Channel.UNLIMITED)

    override suspend fun register(image: MultipartBody.Part): ApiResponse<Clothes> {
        if (holdRegistrations) release.receive()
        if (failRegister) throw RuntimeException("network")
        registered++
        return ApiResponse(true, piece("new$registered"), null)
    }

    override suspend fun getMyClothes(): ApiResponse<List<Clothes>> {
        if (failList) throw RuntimeException("network")
        return ApiResponse(true, (1..count).map { piece("c$it") }, null)
    }

    override suspend fun getSummary(): ApiResponse<ClosetSummary> = error("unused")
    override suspend fun update(id: String, request: ClothesUpdateRequest): ApiResponse<Clothes> = error("unused")
    override suspend fun reclassify(id: String): ApiResponse<Clothes> = error("unused")
    override suspend fun delete(id: String): ApiResponse<Unit> = error("unused")

    private fun piece(id: String) = Clothes(
        id = id, imageUrl = "/api/images/$id.jpg", category = ClothesCategory.TOP, color = "블랙", name = id, createdAt = null
    )
}
