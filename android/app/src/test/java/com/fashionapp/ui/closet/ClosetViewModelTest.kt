package com.fashionapp.ui.closet

import com.fashionapp.data.api.ClothesApi
import com.fashionapp.data.api.WearApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ClothesStatusRequest
import com.fashionapp.data.model.ClothesStatusResult
import com.fashionapp.data.model.ClothesUpdateRequest
import com.fashionapp.data.model.NextBest
import com.fashionapp.ui.onboarding.PickedPhoto
import com.fashionapp.data.model.WearRecordRequest
import com.fashionapp.data.model.WearRecordResult
import com.fashionapp.data.model.WearSummary
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.ProductPageRepository
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.common.ComboHint
import com.fashionapp.ui.navigation.MutableClock
import com.fashionapp.ui.purchase.FakeCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import com.fashionapp.ui.common.NetworkErrors
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import retrofit2.HttpException
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class ClosetViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val clothesApi = ClosetFakeClothesApi()
    private val wearApi = FakeWearApi()
    private val closetChanges = ClosetChanges()
    private val sampleApi = FakeSampleClosetApi()

    // Fixed "today" (UTC clock): shirt, registered 2026-11-01, is exactly 30 days old
    private val clock = MutableClock(Instant.parse("2026-12-01T03:00:00Z"))
    private val today = LocalDate.of(2026, 12, 1)

    // Server values: combos and wear counts are shown as sent
    private val knit = piece("knit", ClothesCategory.TOP, combos = 6, wears = 3, lastWorn = "2026-11-10", created = "2026-10-01T10:00:00")
    private val shirt = piece("shirt", ClothesCategory.TOP, combos = 2, wears = 0, lastWorn = null, created = "2026-11-01T10:00:00")
    private val jeans = piece("jeans", ClothesCategory.BOTTOM, combos = 6, wears = 1, lastWorn = "2026-11-20", created = "2026-09-01T10:00:00")
    private val boots = piece("boots", ClothesCategory.SHOES, combos = 4, wears = 1, lastWorn = "2026-10-02", created = "2026-11-15T10:00:00")
    private val unknown = piece("unknown", ClothesCategory.UNCLASSIFIED, combos = 0, wears = 0, lastWorn = null, created = "2026-11-20T10:00:00")
        .copy(classificationFailed = true)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun piece(
        id: String, category: ClothesCategory, combos: Int, wears: Int, lastWorn: String?, created: String
    ) = Clothes(
        id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = id,
        createdAt = created, comboCount = combos, wearCount = wears, lastWornAt = lastWorn, status = "AVAILABLE"
    )

    private fun TestScope.loaded(): ClosetViewModel {
        clothesApi.clothes = listOf(knit, shirt, jeans, boots, unknown)
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), closetChanges, WearRepository(wearApi),
            FakeCompressor(), SampleClosetRepository(sampleApi), clock
        )
        // WhileSubscribed state flows only compute while collected
        vm.filteredClothes.launchIn(backgroundScope)
        vm.grid.launchIn(backgroundScope)
        vm.summary.launchIn(backgroundScope)
        vm.countByCategory.launchIn(backgroundScope)
        vm.body.launchIn(backgroundScope)
        vm.nextBestRows.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    private fun ClosetViewModel.ids() = filteredClothes.value.map { it.id }

    @Test
    fun `default sort is most combos first with newer pieces first on ties`() = runTest(dispatcher) {
        val vm = loaded()
        assertEquals(ClosetSort.MOST_COMBOS, vm.sort.value)
        assertEquals(listOf("knit", "jeans", "boots", "shirt", "unknown"), vm.ids())
    }

    @Test
    fun `least worn sort puts fewest wears first, then the one worn longest ago`() = runTest(dispatcher) {
        val vm = loaded()
        vm.selectSort(ClosetSort.LEAST_WORN)
        advanceUntilIdle()
        // 0 wears: unknown (newer) then shirt; 1 wear: boots (worn 10-02) before jeans (worn 11-20)
        assertEquals(listOf("unknown", "shirt", "boots", "jeans", "knit"), vm.ids())
    }

    @Test
    fun `recent sort puts the newest registration first`() = runTest(dispatcher) {
        val vm = loaded()
        vm.selectSort(ClosetSort.RECENT)
        advanceUntilIdle()
        assertEquals(listOf("unknown", "boots", "shirt", "knit", "jeans"), vm.ids())
    }

    @Test
    fun `category chip filters and keeps the chosen sort, counts come from all pieces`() = runTest(dispatcher) {
        val vm = loaded()
        vm.selectSort(ClosetSort.LEAST_WORN)
        vm.selectCategory(ClothesCategory.TOP)
        advanceUntilIdle()
        assertEquals(listOf("shirt", "knit"), vm.ids())

        val counts = vm.countByCategory.value
        assertEquals(5, counts[null])
        assertEquals(2, counts[ClothesCategory.TOP])
        assertEquals(1, counts[ClothesCategory.BOTTOM])
        assertEquals(0, counts[ClothesCategory.OUTER])

        vm.selectCategory(null)
        advanceUntilIdle()
        assertEquals(5, vm.filteredClothes.value.size)
    }

    @Test
    fun `summary row shows server combos and month wears and counts classified never-worn pieces`() = runTest(dispatcher) {
        val vm = loaded()
        // shirt only: unknown is unclassified so it is not "잘 안 입는 옷"
        assertEquals(ClosetSummaryRow(comboCount = 12, monthWearCount = 7, unwornCount = 1), vm.summary.value)
    }

    @Test
    fun `summary stays empty when the server totals fail`() = runTest(dispatcher) {
        clothesApi.failSummary = true
        wearApi.fail = true
        val vm = loaded()
        assertNull(vm.summary.value.comboCount)
        assertNull(vm.summary.value.monthWearCount)
        assertEquals(1, vm.summary.value.unwornCount)
    }

    @Test
    fun `tapping 잘 안 입는 옷 shows all categories least worn first`() = runTest(dispatcher) {
        val vm = loaded()
        vm.selectCategory(ClothesCategory.BOTTOM)
        vm.selectSort(ClosetSort.RECENT)
        vm.showUnworn()
        advanceUntilIdle()
        assertNull(vm.selectedCategory.value)
        assertEquals(ClosetSort.LEAST_WORN, vm.sort.value)
        assertEquals(listOf("unknown", "shirt", "boots", "jeans", "knit"), vm.ids())
    }

    @Test
    fun `a piece bought through 살래요 reloads the closet and gets the NEW badge`() = runTest(dispatcher) {
        val vm = loaded()
        val bought = piece("bought", ClothesCategory.OUTER, combos = 3, wears = 2, lastWorn = "2026-11-21", created = "2026-11-22T10:00:00")
        clothesApi.clothes = clothesApi.clothes + bought

        closetChanges.notifyBought("bought")
        advanceUntilIdle()

        assertEquals(6, vm.filteredClothes.value.size)
        assertEquals(setOf("bought"), vm.boughtIds.value)
        assertEquals(ClothesBadge.NEW, ClosetList.badge(bought, vm.boughtIds.value, today))
        assertNull(ClosetList.badge(knit, vm.boughtIds.value, today))
    }

    // ---- card badges and labels ----

    @Test
    fun `only one top-left badge in priority order laundry, unclassified, unworn, new`() {
        val bought = setOf("x")
        val base = piece("x", ClothesCategory.TOP, combos = 1, wears = 0, lastWorn = null, created = "2026-11-01T00:00:00")

        assertEquals(ClothesBadge.LAUNDRY, ClosetList.badge(base.copy(status = "LAUNDRY", classificationFailed = true), bought, today))
        assertEquals(ClothesBadge.UNCLASSIFIED, ClosetList.badge(base.copy(category = ClothesCategory.UNCLASSIFIED), bought, today))
        assertEquals(ClothesBadge.UNWORN, ClosetList.badge(base, bought, today))
        assertEquals(ClothesBadge.NEW, ClosetList.badge(base.copy(wearCount = 1), bought, today))
        assertNull(ClosetList.badge(base.copy(wearCount = 1), emptySet(), today))
        // Unknown wear count is not treated as zero
        assertNull(ClosetList.badge(base.copy(wearCount = null), emptySet(), today))
    }

    // ---- "잘 안 입는 옷" grace period: 30 days after createdAt (ui-spec) ----

    private fun neverWorn(id: String, created: String?) = piece(id, ClothesCategory.TOP, combos = 1, wears = 0, lastWorn = null, created = "x")
        .copy(createdAt = created)

    @Test
    fun `a never-worn piece registered 29 days ago has no unworn badge and is not counted`() = runTest(dispatcher) {
        val vm = loaded()
        val day29 = neverWorn("day29", "2026-11-02T23:59:00")
        clothesApi.clothes = listOf(day29)
        vm.loadClothes()
        advanceUntilIdle()

        assertNull(ClosetList.badge(day29, emptySet(), vm.today.value))
        assertEquals(0, vm.summary.value.unwornCount)
    }

    @Test
    fun `a never-worn piece registered 30 days ago gets the badge and is counted`() = runTest(dispatcher) {
        val vm = loaded()
        val day30 = neverWorn("day30", "2026-11-01T00:00:00")
        clothesApi.clothes = listOf(day30)
        vm.loadClothes()
        advanceUntilIdle()

        assertEquals(ClothesBadge.UNWORN, ClosetList.badge(day30, emptySet(), vm.today.value))
        assertEquals(1, vm.summary.value.unwornCount)
    }

    @Test
    fun `a piece just registered is not unworn, and becomes unworn once the clock passes 30 days`() = runTest(dispatcher) {
        val vm = loaded()
        val fresh = neverWorn("fresh", "2026-12-01T09:00:00")
        clothesApi.clothes = listOf(fresh)
        vm.loadClothes()
        advanceUntilIdle()
        assertNull(ClosetList.badge(fresh, emptySet(), vm.today.value))
        assertEquals(0, vm.summary.value.unwornCount)

        clock.now = Instant.parse("2026-12-31T03:00:00Z")
        vm.loadClothes()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 12, 31), vm.today.value)
        assertEquals(ClothesBadge.UNWORN, ClosetList.badge(fresh, emptySet(), vm.today.value))
        assertEquals(1, vm.summary.value.unwornCount)
    }

    @Test
    fun `a piece worn at least once is never unworn whatever its registration date`() = runTest(dispatcher) {
        val vm = loaded()
        val old = piece("old", ClothesCategory.TOP, combos = 1, wears = 1, lastWorn = "2025-01-01", created = "2024-01-01T00:00:00")
        val fresh = piece("fresh", ClothesCategory.TOP, combos = 1, wears = 1, lastWorn = "2026-12-01", created = "2026-12-01T00:00:00")
        clothesApi.clothes = listOf(old, fresh)
        vm.loadClothes()
        advanceUntilIdle()

        assertNull(ClosetList.badge(old, emptySet(), today))
        assertNull(ClosetList.badge(fresh, emptySet(), today))
        assertEquals(0, vm.summary.value.unwornCount)
    }

    @Test
    fun `a piece without a readable createdAt is not unworn`() = runTest(dispatcher) {
        val vm = loaded()
        val noDate = neverWorn("noDate", null)
        val badDate = neverWorn("badDate", "unknown")
        clothesApi.clothes = listOf(noDate, badDate)
        vm.loadClothes()
        advanceUntilIdle()

        assertNull(ClosetList.badge(noDate, emptySet(), today))
        assertNull(ClosetList.badge(badDate, emptySet(), today))
        assertEquals(0, vm.summary.value.unwornCount)
    }

    @Test
    fun `old never-worn laundry, unclassified and sample pieces keep their own badge first`() {
        val old = neverWorn("old", "2026-01-01T00:00:00")
        assertEquals(ClothesBadge.UNWORN, ClosetList.badge(old, setOf("old"), today))
        assertEquals(ClothesBadge.LAUNDRY, ClosetList.badge(old.copy(status = "LAUNDRY"), setOf("old"), today))
        assertEquals(ClothesBadge.UNCLASSIFIED, ClosetList.badge(old.copy(classificationFailed = true), setOf("old"), today))
        assertEquals(ClothesBadge.SAMPLE, ClosetList.badge(old.copy(isSample = true), setOf("old"), today))
        // A just-bought piece that is not yet unworn keeps NEW
        val boughtToday = neverWorn("new", "2026-12-01T10:00:00")
        assertEquals(ClothesBadge.NEW, ClosetList.badge(boughtToday, setOf("new"), today))
    }

    @Test
    fun `combo badge and wear line use the server values`() {
        assertEquals("코디 6개", ClosetList.comboLabel(knit))
        assertEquals("코디 0개", ClosetList.comboLabel(knit.copy(comboCount = 0)))
        assertEquals("코디 계산 전", ClosetList.comboLabel(unknown))
        assertEquals("착용 3회", ClosetList.wearLabel(knit))
        assertEquals("아직 안 입었어요", ClosetList.wearLabel(shirt))
        assertNull(ClosetList.wearLabel(knit.copy(wearCount = null)))
    }

    // ---- FR-30 laundry basket ----

    private fun TestScope.withLaundry(): ClosetViewModel {
        val vm = loaded()
        clothesApi.clothes = listOf(knit.copy(status = "LAUNDRY"), shirt, jeans.copy(status = "LAUNDRY"), boots, unknown)
        vm.laundryCount.launchIn(backgroundScope)
        vm.loadClothes()
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `the laundry chip counts pieces in the laundry and is hidden without any`() = runTest(dispatcher) {
        val plain = loaded()
        plain.laundryCount.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals(0, plain.laundryCount.value)

        val vm = withLaundry()
        assertEquals(2, vm.laundryCount.value)
        assertEquals(ClothesBadge.LAUNDRY, ClosetList.badge(vm.filteredClothes.value.first { it.id == "knit" }, emptySet(), today))
    }

    @Test
    fun `the laundry chip shows only pieces in the laundry and a category chip goes back`() = runTest(dispatcher) {
        val vm = withLaundry()
        vm.selectCategory(ClothesCategory.TOP)

        vm.showLaundry()
        advanceUntilIdle()
        assertTrue(vm.laundryOnly.value)
        assertNull(vm.selectedCategory.value)
        assertEquals(setOf("knit", "jeans"), vm.ids().toSet())

        vm.selectCategory(null)
        advanceUntilIdle()
        assertFalse(vm.laundryOnly.value)
        assertEquals(5, vm.ids().size)
    }

    @Test
    fun `finishing the laundry makes every laundry piece available in one request and removes the badge`() = runTest(dispatcher) {
        val vm = withLaundry()
        vm.showLaundry()
        advanceUntilIdle()

        vm.finishLaundry()
        advanceUntilIdle()

        assertEquals(listOf(ClothesStatusRequest(listOf("knit", "jeans"), "AVAILABLE")), clothesApi.statusRequests)
        assertEquals(0, vm.laundryCount.value)
        assertFalse(vm.laundryOnly.value)
        assertTrue(vm.filteredClothes.value.none { ClosetList.badge(it, emptySet(), today) == ClothesBadge.LAUNDRY })
        assertEquals("세탁을 끝냈어요. 2벌을 다시 입을 수 있어요", vm.message.value)
    }

    @Test
    fun `a failed laundry finish keeps the basket and shows a message`() = runTest(dispatcher) {
        val vm = withLaundry()
        vm.showLaundry()
        clothesApi.failStatus = true

        vm.finishLaundry()
        advanceUntilIdle()

        assertEquals(2, vm.laundryCount.value)
        assertTrue(vm.laundryOnly.value)
        assertEquals("세탁 끝 처리에 실패했어요. 다시 시도해 주세요.", vm.message.value)
    }


    private fun ClosetViewModel.scrollVersion() = grid.value.scrollToTopVersion

    @Test
    fun `changing a chip, the sort or tapping 잘 안 입는 옷 asks the grid to scroll to the top`() = runTest(dispatcher) {
        val vm = withLaundry()
        assertEquals(0, vm.scrollVersion())

        vm.selectCategory(ClothesCategory.TOP)
        advanceUntilIdle()
        assertEquals(1, vm.scrollVersion())
        // The new list and the new version arrive together
        assertEquals(listOf("knit", "shirt"), vm.ids())

        vm.selectSort(ClosetSort.RECENT)
        advanceUntilIdle()
        assertEquals(2, vm.scrollVersion())

        vm.showLaundry()
        advanceUntilIdle()
        assertEquals(3, vm.scrollVersion())

        vm.showUnworn()
        advanceUntilIdle()
        assertEquals(4, vm.scrollVersion())
    }

    @Test
    fun `tapping the same filter again or refreshing the data keeps the scroll position`() = runTest(dispatcher) {
        val vm = withLaundry()
        vm.selectCategory(ClothesCategory.TOP)
        advanceUntilIdle()
        val version = vm.scrollVersion()

        vm.selectCategory(ClothesCategory.TOP)
        vm.selectSort(ClosetSort.MOST_COMBOS)
        advanceUntilIdle()
        assertEquals(version, vm.scrollVersion())

        vm.showLaundry()
        advanceUntilIdle()
        vm.showLaundry()
        advanceUntilIdle()
        assertEquals(version + 1, vm.scrollVersion())

        vm.showUnworn()
        advanceUntilIdle()
        vm.showUnworn()
        advanceUntilIdle()
        assertEquals(version + 2, vm.scrollVersion())

        // Data-only refreshes: reload, 살래요 elsewhere, a new piece on the server
        clothesApi.clothes = clothesApi.clothes + piece("coat", ClothesCategory.OUTER, combos = 1, wears = 0, lastWorn = null, created = "2026-11-25T10:00:00")
        vm.loadClothes()
        closetChanges.notifyChanged()
        advanceUntilIdle()
        assertEquals(version + 2, vm.scrollVersion())
        assertTrue("coat" in vm.ids())
    }
    // ---- FR-32 sample closet ----

    private fun sample(id: String, category: ClothesCategory) =
        piece(id, category, combos = 3, wears = 0, lastWorn = null, created = "2026-11-30T10:00:00").copy(isSample = true)

    private fun TestScope.withSamples(): ClosetViewModel {
        val vm = loaded()
        clothesApi.clothes = listOf(knit, sample("s-top", ClothesCategory.TOP), sample("s-shoes", ClothesCategory.SHOES))
        sampleApi.samples = 2
        vm.sampleNotice.launchIn(backgroundScope)
        vm.loadClothes()
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `the sample notice shows the sample count and is hidden without samples`() = runTest(dispatcher) {
        val plain = loaded()
        plain.sampleNotice.launchIn(backgroundScope)
        advanceUntilIdle()
        assertNull(plain.sampleNotice.value)

        val vm = withSamples()
        assertEquals("샘플 옷 2벌 · 내 옷을 등록하면 지워 주세요", vm.sampleNotice.value)
    }

    @Test
    fun `a sample piece gets the sample badge after laundry and unclassified, before unworn and new`() {
        val base = sample("x", ClothesCategory.TOP)
        val bought = setOf("x")

        assertEquals(ClothesBadge.SAMPLE, ClosetList.badge(base, bought, today))
        assertEquals("샘플", ClothesBadge.SAMPLE.label)
        assertEquals(ClothesBadge.LAUNDRY, ClosetList.badge(base.copy(status = "LAUNDRY"), bought, today))
        assertEquals(ClothesBadge.UNCLASSIFIED, ClosetList.badge(base.copy(classificationFailed = true), bought, today))
        assertEquals(ClothesBadge.UNWORN, ClosetList.badge(base.copy(isSample = false, createdAt = "2026-11-01T10:00:00"), bought, today))
    }

    @Test
    fun `deleting samples removes only sample pieces, hides the notice and shows the count`() = runTest(dispatcher) {
        val vm = withSamples()
        // Like the server: only the real piece is left
        clothesApi.clothes = listOf(knit)

        vm.deleteSamples()
        advanceUntilIdle()

        assertEquals(1, sampleApi.deleteCalls)
        assertEquals(listOf("knit"), vm.ids())
        assertNull(vm.sampleNotice.value)
        assertFalse(vm.isDeletingSamples.value)
        assertEquals("샘플 옷 2벌을 지웠어요", vm.message.value)
    }

    @Test
    fun `a failed sample delete keeps the samples and shows a retry message`() = runTest(dispatcher) {
        val vm = withSamples()
        sampleApi.fail = true

        vm.deleteSamples()
        advanceUntilIdle()

        assertEquals(setOf("knit", "s-top", "s-shoes"), vm.ids().toSet())
        assertEquals("샘플 옷 2벌 · 내 옷을 등록하면 지워 주세요", vm.sampleNotice.value)
        assertFalse(vm.isDeletingSamples.value)
        assertEquals("샘플을 지우지 못했어요. 다시 시도해 주세요.", vm.message.value)
    }

    @Test
    fun `deleting samples twice while waiting or without samples sends one request at most`() = runTest(dispatcher) {
        val vm = withSamples()
        sampleApi.hold = true

        vm.deleteSamples()
        advanceUntilIdle()
        assertTrue(vm.isDeletingSamples.value)
        vm.deleteSamples()
        advanceUntilIdle()
        assertEquals(1, sampleApi.deleteCalls)

        clothesApi.clothes = listOf(knit)
        sampleApi.release.send(Unit)
        advanceUntilIdle()
        vm.deleteSamples()
        advanceUntilIdle()
        assertEquals(1, sampleApi.deleteCalls)
    }

    // ---- FR-19 load failure is not an empty closet ----

    private fun TestScope.offline(): ClosetViewModel {
        clothesApi.failList = true
        return loaded()
    }

    @Test
    fun `a failed list load shows the failure notice with retry, not the empty closet`() = runTest(dispatcher) {
        val vm = offline()

        assertEquals(ClosetLoadState.FAILED, vm.loadState.value)
        assertEquals(ClosetBody.FAILED, vm.body.value)
        assertEquals("옷장을 불러오지 못했어요", ClosetList.MSG_LOAD_FAILED)
        // The summary row shows "-" even though the server totals answered
        assertEquals(ClosetSummaryRow.UNKNOWN, vm.summary.value)
        // The notice is on screen; no extra toast
        assertNull(vm.message.value)
    }

    // ---- FR-39 (#173): connection wording, no "0" counts while the closet is unknown

    @Test
    fun `a failed load shows no zero counts and the title without a number`() = runTest(dispatcher) {
        val vm = offline()
        vm.title.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(vm.countByCategory.value.isEmpty())
        assertEquals("옷장", vm.title.value)
        assertEquals(ClosetList.MSG_LOAD_FAILED, vm.loadNotice.value)
        // Chips and the sort row read "—" for an unknown count
        assertEquals("—", ClosetList.countText(vm.countByCategory.value[null]))
    }

    @Test
    fun `a lost connection says so in the failure notice`() = runTest(dispatcher) {
        clothesApi.listError = UnknownHostException("offline")
        val vm = loaded()

        assertEquals(ClosetBody.FAILED, vm.body.value)
        assertEquals("인터넷 연결을 확인하고 다시 시도해 주세요.", vm.loadNotice.value)
    }

    @Test
    fun `a server error says the server is unstable, and the counts come back after a retry`() = runTest(dispatcher) {
        clothesApi.listError = HttpException(
            Response.error<Any>(500, "{}".toResponseBody("application/json".toMediaType()))
        )
        val vm = loaded()
        vm.title.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals("서버가 잠시 불안정해요. 잠시 후 다시 시도해 주세요.", vm.loadNotice.value)
        assertEquals("옷장", vm.title.value)

        clothesApi.listError = null
        vm.retry()
        advanceUntilIdle()

        assertEquals(5, vm.countByCategory.value[null])
        assertEquals(0, vm.countByCategory.value[ClothesCategory.OUTER])
        assertEquals("옷장 5", vm.title.value)
    }

    @Test
    fun `a failed reload with pieces shown keeps the counts and toasts the connection line`() = runTest(dispatcher) {
        val vm = loaded()
        clothesApi.listError = SocketTimeoutException("timeout")

        vm.loadClothes()
        advanceUntilIdle()

        assertEquals(5, vm.countByCategory.value[null])
        assertEquals(NetworkErrors.MSG_NETWORK, vm.message.value)
    }

    @Test
    fun `an empty closet that loaded counts zero`() {
        assertEquals(0, ClosetList.countsOrEmpty(emptyList(), ClosetLoadState.SUCCESS)[null])
        assertTrue(ClosetList.countsOrEmpty(emptyList(), ClosetLoadState.LOADING).isEmpty())
        assertTrue(ClosetList.countsOrEmpty(emptyList(), ClosetLoadState.FAILED).isEmpty())
        assertEquals("옷장 0", ClosetList.title(0))
    }

    @Test
    fun `retry after a failure fills the closet`() = runTest(dispatcher) {
        val vm = offline()
        clothesApi.failList = false

        vm.retry()
        advanceUntilIdle()

        assertEquals(ClosetLoadState.SUCCESS, vm.loadState.value)
        assertEquals(ClosetBody.GRID, vm.body.value)
        assertEquals(5, vm.filteredClothes.value.size)
        assertEquals(ClosetSummaryRow(comboCount = 12, monthWearCount = 7, unwornCount = 1), vm.summary.value)
    }

    @Test
    fun `ON_RESUME after a failure reloads and fills the closet`() = runTest(dispatcher) {
        val vm = offline()
        clothesApi.failList = false

        vm.onResume()
        advanceUntilIdle()

        assertEquals(ClosetBody.GRID, vm.body.value)
        assertEquals(listOf("knit", "jeans", "boots", "shirt", "unknown"), vm.ids())
    }

    @Test
    fun `ON_RESUME while still offline stays failed, and after a success it does not reload`() = runTest(dispatcher) {
        val vm = offline()
        val calls = clothesApi.listCalls
        vm.onResume()
        advanceUntilIdle()
        assertEquals(calls + 1, clothesApi.listCalls)
        assertEquals(ClosetBody.FAILED, vm.body.value)

        clothesApi.failList = false
        vm.onResume()
        advanceUntilIdle()
        val afterSuccess = clothesApi.listCalls
        vm.onResume()
        advanceUntilIdle()
        assertEquals(afterSuccess, clothesApi.listCalls)
    }

    @Test
    fun `the empty closet notice shows only after a successful load with 0 pieces`() = runTest(dispatcher) {
        clothesApi.clothes = emptyList()
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), closetChanges, WearRepository(wearApi),
            FakeCompressor(), SampleClosetRepository(sampleApi), clock
        )
        vm.body.launchIn(backgroundScope)
        // Before the first answer: spinner, not the empty notice
        assertEquals(ClosetBody.LOADING, vm.body.value)
        advanceUntilIdle()

        assertEquals(ClosetLoadState.SUCCESS, vm.loadState.value)
        assertEquals(ClosetBody.EMPTY, vm.body.value)
    }

    @Test
    fun `body picks failure, spinner, empty, filtered empty or grid`() {
        assertEquals(ClosetBody.FAILED, ClosetList.body(ClosetLoadState.FAILED, closetEmpty = true, gridEmpty = true))
        assertEquals(ClosetBody.LOADING, ClosetList.body(ClosetLoadState.LOADING, closetEmpty = true, gridEmpty = true))
        assertEquals(ClosetBody.EMPTY, ClosetList.body(ClosetLoadState.SUCCESS, closetEmpty = true, gridEmpty = true))
        assertEquals(ClosetBody.EMPTY_FILTERED, ClosetList.body(ClosetLoadState.SUCCESS, closetEmpty = false, gridEmpty = true))
        assertEquals(ClosetBody.GRID, ClosetList.body(ClosetLoadState.SUCCESS, closetEmpty = false, gridEmpty = false))
        // A reload in flight or a failed reload keeps the pieces already shown
        assertEquals(ClosetBody.GRID, ClosetList.body(ClosetLoadState.LOADING, closetEmpty = false, gridEmpty = false))
        assertEquals(ClosetBody.GRID, ClosetList.body(ClosetLoadState.FAILED, closetEmpty = false, gridEmpty = false))
    }

    @Test
    fun `a failed reload keeps the loaded pieces and shows a toast`() = runTest(dispatcher) {
        val vm = loaded()
        clothesApi.failList = true

        vm.loadClothes()
        advanceUntilIdle()

        assertEquals(ClosetBody.GRID, vm.body.value)
        assertEquals(5, vm.filteredClothes.value.size)
        assertEquals(1, vm.summary.value.unwornCount)
        assertEquals("옷장을 불러오지 못했어요.", vm.message.value)
    }

    // ---- FR-39: sample button in the empty notice and the missing-kind hint

    private fun TestScope.emptyCloset(): ClosetViewModel {
        clothesApi.clothes = emptyList()
        sampleApi.onCreated = { clothesApi.clothes = listOf(knit, jeans, boots) }
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), closetChanges, WearRepository(wearApi),
            FakeCompressor(), SampleClosetRepository(sampleApi), clock
        )
        vm.body.launchIn(backgroundScope)
        vm.comboHint.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `the sample button in the empty closet creates the sample closet and reloads`() = runTest(dispatcher) {
        val vm = emptyCloset()
        assertEquals(ClosetBody.EMPTY, vm.body.value)
        assertEquals("샘플 옷장으로 먼저 써보기", ComboHint.SAMPLE_BUTTON)

        vm.createSampleCloset()
        advanceUntilIdle()

        assertEquals(1, sampleApi.createCalls)
        assertEquals(ClosetBody.GRID, vm.body.value)
        assertFalse(vm.isCreatingSample.value)
    }

    @Test
    fun `a failed sample closet keeps the empty notice and shows a message`() = runTest(dispatcher) {
        val vm = emptyCloset()
        sampleApi.fail = true

        vm.createSampleCloset()
        advanceUntilIdle()

        assertEquals(ClosetBody.EMPTY, vm.body.value)
        assertEquals(ComboHint.MSG_SAMPLE_FAILED, vm.message.value)
    }

    @Test
    fun `no shoes and zero combos shows the shoes hint from the server's missing kinds`() = runTest(dispatcher) {
        clothesApi.summary = ClosetSummary(comboCount = 0, missingForCombo = listOf(ClothesCategory.SHOES))
        val vm = loaded()
        vm.comboHint.launchIn(backgroundScope)
        // Only background work is left, which advanceUntilIdle does not wait for
        runCurrent()

        assertEquals("신발을 1벌 등록하면 코디를 만들 수 있어요", vm.comboHint.value)
    }

    @Test
    fun `no hint with combos, with an empty closet or before the server answers`() = runTest(dispatcher) {
        val vm = loaded()
        vm.comboHint.launchIn(backgroundScope)
        runCurrent()
        assertNull(vm.comboHint.value)

        val empty = emptyCloset()
        assertNull(empty.comboHint.value)
    }

    @Test
    fun `the home tab's register request is exposed once and consumed`() = runTest(dispatcher) {
        val vm = loaded()
        closetChanges.requestRegisterMenu()
        assertTrue(vm.registerMenuRequested.value)

        vm.onRegisterMenuShown()
        assertFalse(vm.registerMenuRequested.value)
    }

    @Test
    fun `finishing with nothing in the laundry sends nothing`() = runTest(dispatcher) {
        val vm = loaded()
        vm.finishLaundry()
        advanceUntilIdle()

        assertTrue(clothesApi.statusRequests.isEmpty())
    }

    // ---- FR-42 +N sheet after a registration

    private fun photo() = PickedPhoto(open = { "photo".byteInputStream() }, mimeType = "image/jpeg")

    private fun registered(id: String, category: ClothesCategory, before: Int, after: Int, name: String? = id) =
        Clothes(
            id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = name, createdAt = null,
            classificationFailed = category == ClothesCategory.UNCLASSIFIED, comboCountBefore = before, comboCountAfter = after
        )

    @Test
    fun `FR-42 one registration shows the +N sheet with the counts and no extra message`() = runTest(dispatcher) {
        val vm = loaded()
        clothesApi.registerResponses += registered("sneakers", ClothesCategory.SHOES, before = 4, after = 7, name = "화이트 스니커즈")

        vm.registerAll(listOf(photo()))
        advanceUntilIdle()

        val reward = vm.reward.value!!
        assertTrue(reward.gained)
        assertEquals("화이트 스니커즈를 등록했어요", reward.title)
        assertEquals("+3", reward.plusText)
        assertEquals("코디가 3개 늘었어요", reward.gainedText)
        assertEquals("만들 수 있는 코디 4개 → 7개", reward.countsText)
        assertEquals("/api/images/sneakers.jpg", reward.imageUrl)
        assertNull(reward.missingText)
        assertNull(vm.message.value)

        vm.dismissReward()
        assertNull(vm.reward.value)
    }

    @Test
    fun `FR-42 a +0 registration names the missing kinds instead of the card`() = runTest(dispatcher) {
        clothesApi.clothes = emptyList()
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), closetChanges, WearRepository(wearApi),
            FakeCompressor(), SampleClosetRepository(sampleApi), clock
        )
        advanceUntilIdle()
        clothesApi.registerResponses += registered("tee", ClothesCategory.TOP, before = 0, after = 0, name = "흰 티셔츠")

        vm.register(photo())
        advanceUntilIdle()

        val reward = vm.reward.value!!
        assertFalse(reward.gained)
        assertEquals("흰 티셔츠를 등록했어요", reward.title)
        assertEquals("이 옷은 아직 코디에 들어가지 않았어요", reward.noGainText)
        assertEquals("하의·신발을 1벌씩 등록하면 코디를 만들 수 있어요", reward.missingText)
    }

    @Test
    fun `FR-42 several photos show one sheet with the total from the first before to the last after`() = runTest(dispatcher) {
        clothesApi.clothes = emptyList()
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), closetChanges, WearRepository(wearApi),
            FakeCompressor(), SampleClosetRepository(sampleApi), clock
        )
        advanceUntilIdle()
        clothesApi.registerResponses += registered("tee", ClothesCategory.TOP, before = 0, after = 0)
        clothesApi.registerResponses += registered("odd", ClothesCategory.UNCLASSIFIED, before = 0, after = 0)
        clothesApi.registerResponses += registered("pants", ClothesCategory.BOTTOM, before = 0, after = 0)
        clothesApi.registerResponses += registered("shoes", ClothesCategory.SHOES, before = 0, after = 1)

        vm.registerAll(listOf(photo(), photo(), photo(), photo()))
        advanceUntilIdle()
        // Shown once, at the end, with the total
        val reward = vm.reward.value!!
        assertEquals("옷 4벌을 등록했어요", reward.title)
        assertEquals(0, reward.before)
        assertEquals(1, reward.after)
        assertEquals("+1", reward.plusText)
        assertEquals("만들 수 있는 코디 0개 → 1개", reward.countsText)
        assertEquals("/api/images/shoes.jpg", reward.imageUrl)
        assertEquals(4, clothesApi.clothes.size)
    }

    @Test
    fun `FR-42 an unclassified piece shows no sheet`() = runTest(dispatcher) {
        val vm = loaded()
        clothesApi.registerResponses += registered("odd", ClothesCategory.UNCLASSIFIED, before = 12, after = 12)

        vm.register(photo())
        advanceUntilIdle()

        assertNull(vm.reward.value)
        assertEquals("미분류 · 블랙(으)로 등록했어요", vm.message.value)
    }

    @Test
    fun `FR-42 a failed registration shows no sheet`() = runTest(dispatcher) {
        val vm = loaded()
        clothesApi.failRegister = true

        vm.register(photo())
        advanceUntilIdle()

        assertNull(vm.reward.value)
        assertEquals("옷 등록에 실패했어요. 다시 시도해주세요.", vm.message.value)
    }

    // ---- FR-42 "다음에 등록하면 좋은 옷"

    @Test
    fun `FR-42 next-best shows up to three rows, hides maxPlus 0 and words owned kinds as 1벌 더`() = runTest(dispatcher) {
        clothesApi.nextBest = listOf(
            NextBest(ClothesCategory.TOP, 1, 2),
            NextBest(ClothesCategory.SHOES, 0, 2),
            NextBest(null, 3, 2),
            NextBest(ClothesCategory.OUTER, 0, 2),
            NextBest(ClothesCategory.BOTTOM, 2, 1)
        )
        val vm = loaded()

        assertEquals(
            listOf(
                NextBestRow(ClothesCategory.TOP, "상의 1벌 더", "최대 +2"),
                NextBestRow(ClothesCategory.SHOES, "신발 1벌", "최대 +2"),
                NextBestRow(ClothesCategory.OUTER, "아우터 1벌", "최대 +2")
            ),
            vm.nextBestRows.value
        )
    }

    @Test
    fun `FR-42 rows with maxPlus 0 are hidden, so all zero hides the card`() {
        val rows = NextBestRow.rows(listOf(
            NextBest(ClothesCategory.TOP, 0, 0), NextBest(ClothesCategory.BOTTOM, 1, 0),
            NextBest(ClothesCategory.SHOES, 0, 3), NextBest(ClothesCategory.OUTER, 0, 0)
        ))
        assertEquals(listOf(NextBestRow(ClothesCategory.SHOES, "신발 1벌", "최대 +3")), rows)
        assertTrue(NextBestRow.rows(listOf(NextBest(ClothesCategory.TOP, 0, 0))).isEmpty())
    }
}

private class ClosetFakeClothesApi : ClothesApi {
    var clothes: List<Clothes> = emptyList()
    var failSummary = false
    var failStatus = false
    var failList = false
    var listError: Throwable? = null
    var listCalls = 0
    var summary = ClosetSummary(comboCount = 12)
    val statusRequests = mutableListOf<ClothesStatusRequest>()

    // Like the server: the listed pieces get the new status
    override suspend fun updateStatus(request: ClothesStatusRequest): ApiResponse<ClothesStatusResult> {
        statusRequests += request
        if (failStatus) throw RuntimeException("network")
        clothes = clothes.map { if (it.id in request.clothesIds) it.copy(status = request.status) else it }
        return ApiResponse(true, ClothesStatusResult(request.clothesIds, request.status, null), null)
    }

    var nextBest: List<NextBest> = emptyList()
    // Pieces the server answers to the registrations, in order; each one joins the closet like on the server
    val registerResponses = ArrayDeque<Clothes>()
    var failRegister = false

    override suspend fun getNextBest(): ApiResponse<List<NextBest>> = ApiResponse(true, nextBest, null)

    override suspend fun register(image: MultipartBody.Part): ApiResponse<Clothes> {
        if (failRegister) throw RuntimeException("network")
        val piece = registerResponses.removeFirst()
        clothes = listOf(piece) + clothes
        return ApiResponse(true, piece, null)
    }

    override suspend fun getMyClothes(): ApiResponse<List<Clothes>> {
        listCalls++
        listError?.let { throw it }
        if (failList) throw RuntimeException("network")
        return ApiResponse(true, clothes, null)
    }

    override suspend fun getSummary(): ApiResponse<ClosetSummary> {
        if (failSummary) throw RuntimeException("network")
        return ApiResponse(true, summary, null)
    }

    override suspend fun update(id: String, request: ClothesUpdateRequest): ApiResponse<Clothes> = error("unused")

    override suspend fun reclassify(id: String): ApiResponse<Clothes> = error("unused")

    override suspend fun delete(id: String): ApiResponse<Unit> = error("unused")
}

private class FakeWearApi : WearApi {
    var fail = false

    override suspend fun getSummary(): ApiResponse<WearSummary> {
        if (fail) throw RuntimeException("network")
        return ApiResponse(true, WearSummary(weekCount = 2, monthCount = 7), null)
    }

    override suspend fun record(request: WearRecordRequest): ApiResponse<WearRecordResult> = error("unused")
    override suspend fun getWeek(date: String): ApiResponse<com.fashionapp.data.model.WearWeek> = error("unused")
}
