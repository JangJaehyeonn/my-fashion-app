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
    fun `FR-42 an account with a top, a bottom and shoes does not see the onboarding`() = runTest(dispatcher) {
        api.count = 3
        val vm = mainViewModel()
        val events = navEvents(vm)

        vm.checkOnboarding()
        advanceUntilIdle()

        assertTrue(events.isEmpty())
        assertEquals(false, gate.shouldShow())
    }

    @Test
    fun `FR-42 many clothes without shoes still show the onboarding`() = runTest(dispatcher) {
        api.categories = listOf(ClothesCategory.TOP, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.OUTER, ClothesCategory.ETC)
        assertEquals(true, gate.shouldShow())
    }

    @Test
    fun `FR-42 an unclassified piece does not fill a slot`() = runTest(dispatcher) {
        api.categories = listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.UNCLASSIFIED)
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
    fun `FR-42 an empty closet shows three empty slots, the goal title and both kinds of guidance`() = runTest(dispatcher) {
        api.count = 0
        val state = onboarding().state.value

        assertEquals("0 / 3", state.progressText)
        assertEquals(
            listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES),
            state.slots.map { it.category }
        )
        assertTrue(state.slots.none { it.isFilled })
        assertEquals("상의·하의·신발 1벌씩이면 첫 코디가 생겨요", state.title)
        assertEquals("옷장을 다 옮기지 않아도 돼요. 3벌이면 살까 말까와 오늘 코디를 바로 써볼 수 있어요.", state.description)
        assertEquals("상의·하의·신발을 1벌씩 등록하면 코디가 생겨요", state.hint)
        assertEquals("상의 등록하기", state.primaryButtonText)
        assertFalse(state.isComplete)
        assertTrue(state.canPick)
    }

    @Test
    fun `FR-42 slots show the photo of the first piece of each kind and the hint names what is missing`() = runTest(dispatcher) {
        api.categories = listOf(ClothesCategory.BOTTOM, ClothesCategory.OUTER, ClothesCategory.UNCLASSIFIED)
        val state = onboarding().state.value

        assertEquals("1 / 3", state.progressText)
        assertEquals(listOf(null, "/api/images/c1.jpg", null), state.slots.map { it.imageUrl })
        assertEquals(listOf(ClothesCategory.TOP, ClothesCategory.SHOES), state.missing)
        assertEquals("상의·신발을 1벌씩 등록하면 코디가 생겨요", state.hint)
        assertEquals("상의 등록하기", state.primaryButtonText)
    }

    @Test
    fun `FR-42 with one kind missing the hint says one more piece makes a combo`() = runTest(dispatcher) {
        api.count = 2
        val state = onboarding().state.value

        assertEquals("2 / 3", state.progressText)
        assertEquals("지금 신발 1벌만 등록하면 코디 1개가 생겨요", state.hint)
        assertEquals("신발 등록하기", state.primaryButtonText)
    }

    @Test
    fun `FR-42 each registration fills its slot and the third kind completes the onboarding`() = runTest(dispatcher) {
        api.count = 0
        api.holdRegistrations = true
        api.registerCategories += listOf(ClothesCategory.TOP, ClothesCategory.SHOES, ClothesCategory.BOTTOM)
        val vm = onboarding()

        vm.registerAll(listOf(photo(), photo(), photo()))
        advanceUntilIdle()
        assertEquals("0 / 3", vm.state.value.progressText)
        assertEquals(OnboardingUpload(1, 3), vm.state.value.upload)
        assertEquals("1/3벌째 등록하는 중…", vm.state.value.uploadText)
        assertFalse(vm.state.value.canPick)

        api.release.send(Unit)
        advanceUntilIdle()
        assertEquals("1 / 3", vm.state.value.progressText)
        assertEquals("/api/images/new1.jpg", vm.state.value.slots.first().imageUrl)

        api.release.send(Unit)
        advanceUntilIdle()
        assertEquals("2 / 3", vm.state.value.progressText)
        assertEquals("지금 하의 1벌만 등록하면 코디 1개가 생겨요", vm.state.value.hint)
        assertFalse(vm.state.value.isComplete)

        api.release.send(Unit)
        advanceUntilIdle()
        val done = vm.state.value
        assertEquals("3 / 3", done.progressText)
        // The screen closes the onboarding and opens the 코디 tab on this flag
        assertTrue(done.isComplete)
        assertNull(done.hint)
        assertNull(done.upload)
        assertNull(done.message)
        assertFalse(done.canPick)
        assertEquals(3, api.registered)
        // The closet tab reloads with the new pieces
        assertEquals(1, closetChanges.version.value)
    }

    @Test
    fun `FR-42 more pieces of a kind already there do not move the progress`() = runTest(dispatcher) {
        api.count = 1
        api.registerCategories += listOf(ClothesCategory.TOP, ClothesCategory.OUTER)
        val vm = onboarding()

        vm.registerAll(listOf(photo(), photo()))
        advanceUntilIdle()

        assertEquals("1 / 3", vm.state.value.progressText)
        assertEquals("/api/images/c1.jpg", vm.state.value.slots.first().imageUrl)
        assertFalse(vm.state.value.isComplete)
    }

    @Test
    fun `FR-42 a closet that already has all three kinds is complete as soon as it loads`() = runTest(dispatcher) {
        api.count = 3
        assertTrue(onboarding().state.value.isComplete)
        assertFalse(OnboardingState(closet = null).isComplete)
    }

    @Test
    fun `a failed registration does not move the progress`() = runTest(dispatcher) {
        api.count = 1
        api.failRegister = true
        val vm = onboarding()

        vm.registerAll(listOf(photo()))
        advanceUntilIdle()

        assertEquals("1 / 3", vm.state.value.progressText)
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
        assertEquals(8, done.closet?.size)
        assertTrue(done.isComplete)
        assertEquals("3 / 3", done.progressText)
        assertNull(done.message)
        // The closet is complete, so the button goes away (no third sample set)
        assertFalse(done.canUseSample)
        assertEquals(1, closetChanges.version.value)
    }

    @Test
    fun `the sample button is not usable before the closet is loaded or once the closet is complete`() = runTest(dispatcher) {
        val full = listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES).map { piece(it) }
        val two = full.take(2)
        assertFalse(OnboardingState(closet = null).canUseSample)
        assertFalse(OnboardingState(closet = full).canUseSample)
        assertFalse(OnboardingState(closet = two, upload = OnboardingUpload(1, 2)).canUseSample)
        assertTrue(OnboardingState(closet = two).canUseSample)
    }

    @Test
    fun `a failed sample closet keeps the progress and shows a message`() = runTest(dispatcher) {
        api.count = 1
        sampleApi.fail = true
        val vm = onboarding()

        vm.createSampleCloset()
        advanceUntilIdle()

        assertEquals("1 / 3", vm.state.value.progressText)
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
        assertEquals("1 / 3", vm.state.value.progressText)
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

    private fun piece(category: ClothesCategory) = Clothes(
        id = category.name, imageUrl = "/api/images/${category.name}.jpg", category = category, color = "블랙",
        name = null, createdAt = null
    )

    @Test
    fun `removed backgrounds add no notice`() = runTest(dispatcher) {
        api.count = 0
        val vm = onboardingWith(FakeCompressor())

        vm.registerAll(listOf(photo(), photo()))
        advanceUntilIdle()

        assertNull(vm.state.value.message)
    }
}

/** A MainViewModel gate for tests that do not care about the onboarding (closet already makes a combo). */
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

    /** Closet of [count] pieces whose kinds go top, bottom, shoes, top… (so 3 or more make a first combo). */
    var count = 0
    /** Exact kinds of the closet pieces; overrides [count] when set. */
    var categories: List<ClothesCategory>? = null
    /** Kinds of the next registered pieces, in order; top when empty. */
    val registerCategories = ArrayDeque<ClothesCategory>()
    var failList = false
    var failRegister = false
    var holdRegistrations = false
    var registered = 0
    val release = Channel<Unit>(Channel.UNLIMITED)

    override suspend fun register(image: MultipartBody.Part): ApiResponse<Clothes> {
        if (holdRegistrations) release.receive()
        if (failRegister) throw RuntimeException("network")
        registered++
        return ApiResponse(true, piece("new$registered", registerCategories.removeFirstOrNull() ?: ClothesCategory.TOP), null)
    }

    override suspend fun getMyClothes(): ApiResponse<List<Clothes>> {
        if (failList) throw RuntimeException("network")
        val kinds = categories ?: (0 until count).map { CYCLE[it % CYCLE.size] }
        return ApiResponse(true, kinds.mapIndexed { index, kind -> piece("c${index + 1}", kind) }, null)
    }

    override suspend fun getSummary(): ApiResponse<ClosetSummary> = error("unused")
    override suspend fun getNextBest(): ApiResponse<List<com.fashionapp.data.model.NextBest>> = error("unused")
    override suspend fun update(id: String, request: ClothesUpdateRequest): ApiResponse<Clothes> = error("unused")
    override suspend fun reclassify(id: String): ApiResponse<Clothes> = error("unused")
    override suspend fun delete(id: String): ApiResponse<Unit> = error("unused")

    private fun piece(id: String, category: ClothesCategory) = Clothes(
        id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = id, createdAt = null,
        classificationFailed = category == ClothesCategory.UNCLASSIFIED
    )

    private companion object {
        val CYCLE = listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)
    }
}
