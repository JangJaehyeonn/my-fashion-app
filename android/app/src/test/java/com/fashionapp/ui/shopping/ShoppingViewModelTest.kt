package com.fashionapp.ui.shopping

import com.fashionapp.data.api.ClothesApi
import com.fashionapp.data.api.PurchaseCheckApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ClothesUpdateRequest
import com.fashionapp.data.model.PurchaseAttributesRequest
import com.fashionapp.data.model.PurchaseCheckResult
import com.fashionapp.data.model.PurchaseDecision
import com.fashionapp.data.model.PurchaseDecisionRequest
import com.fashionapp.data.model.PurchaseDecisionResult
import com.fashionapp.data.model.PurchaseRecord
import com.fashionapp.data.model.PurchaseSummary
import com.fashionapp.data.model.PurchaseVerdict
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.PurchaseCheckRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MultipartBody
import okhttp3.RequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.fashionapp.ui.common.NetworkErrors
import com.fashionapp.ui.purchase.httpError
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val clothesApi = FakeClothesApi()
    private val purchaseApi = FakePurchaseCheckApi()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.loadedViewModel(): ShoppingViewModel {
        val vm = ShoppingViewModel(
            ClothesRepository(clothesApi),
            PurchaseCheckRepository(purchaseApi) { error("unused") },
            ZoneId.of("Asia/Seoul")
        )
        vm.load()
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `summary shows the closet size and combo count from the server`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(7)
        clothesApi.comboCount = 23

        val state = loadedViewModel().state.value

        assertFalse(state.isLoading)
        assertEquals(7, state.closetCount)
        assertEquals(23, state.comboCount)
        assertNull(state.errorMessage)
    }

    @Test
    fun `FR-42 a closet with one combo enables the compare buttons without the guide`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(3)
        clothesApi.comboCount = 1

        val state = loadedViewModel().state.value

        assertTrue(state.canCompare)
        assertFalse(state.showClosetGuide)
    }

    @Test
    fun `FR-42 a closet without a combo disables the buttons and names only the missing kinds`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(6)
        clothesApi.comboCount = 0
        clothesApi.missing = listOf(ClothesCategory.SHOES)

        val state = loadedViewModel().state.value

        assertFalse(state.canCompare)
        assertTrue(state.showClosetGuide)
        assertEquals("신발을 1벌 등록하면 비교할 수 있어요", state.closetGuideText)
    }

    @Test
    fun `FR-42 the guide names several missing kinds, or all three when nothing goes together`() {
        assertEquals(
            "하의·신발을 1벌씩 등록하면 비교할 수 있어요",
            ShoppingHomeState(missingForCombo = listOf(ClothesCategory.BOTTOM, ClothesCategory.SHOES)).closetGuideText
        )
        assertEquals("상의·하의·신발을 1벌씩 등록하면 비교할 수 있어요", ShoppingHomeState().closetGuideText)
    }

    @Test
    fun `before the closet is known the buttons stay disabled without the guide`() {
        val state = ShoppingHomeState()

        assertFalse(state.canCompare)
        assertFalse(state.showClosetGuide)
    }

    @Test
    fun `recent checks keep server order and only bought ones show a photo`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(6)
        purchaseApi.records = listOf(
            record("p1", PurchaseVerdict.BUY, PurchaseDecision.BOUGHT, plus = 4, imageUrl = "/api/images/p1.jpg",
                createdAt = "2026-11-22T16:30:00Z"),
            record("p2", PurchaseVerdict.SIMILAR, PurchaseDecision.SKIPPED, plus = 0, imageUrl = null,
                createdAt = "2026-11-20T03:00:00Z"),
            record("p3", PurchaseVerdict.THINK, PurchaseDecision.UNDECIDED, plus = null, imageUrl = null,
                createdAt = "2026-11-19T03:00:00Z", name = null, category = ClothesCategory.OUTER)
        )

        val rows = loadedViewModel().state.value.recentChecks

        assertEquals(listOf("p1", "p2", "p3"), rows.map { it.id })

        assertEquals("/api/images/p1.jpg", rows[0].photoUrl)
        assertEquals("니트 p1", rows[0].title)
        // 16:30 UTC on the 22nd is the 23rd in Seoul
        assertEquals("11월 23일 · 사요", rows[0].subtitle)
        assertEquals(ResultBadge.BOUGHT, rows[0].badge)
        assertEquals("+4", rows[0].plusText)

        assertNull(rows[1].photoUrl)
        assertEquals(ClothesCategory.TOP, rows[1].category)
        assertEquals("11월 20일 · 비슷한 게 있어요", rows[1].subtitle)
        assertEquals(ResultBadge.SKIPPED, rows[1].badge)
        assertEquals("+0", rows[1].plusText)

        assertNull(rows[2].photoUrl)
        assertEquals("아우터", rows[2].title)
        assertEquals("11월 19일 · 고민해보세요", rows[2].subtitle)
        assertNull(rows[2].badge)
        assertNull(rows[2].plusText)
    }

    @Test
    fun `a bought record without a photo url falls back to the category icon`() = runTest(dispatcher) {
        purchaseApi.records = listOf(
            record("p1", PurchaseVerdict.BUY, PurchaseDecision.BOUGHT, plus = 2, imageUrl = null, createdAt = null)
        )

        val row = loadedViewModel().state.value.recentChecks.single()

        assertNull(row.photoUrl)
        assertEquals("사요", row.subtitle)
    }

    @Test
    fun `a failed request shows an error and keeps the values that loaded`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(8)
        clothesApi.comboCount = 12
        purchaseApi.records = listOf(record("p1", PurchaseVerdict.BUY, PurchaseDecision.BOUGHT, 1, null, null))
        val vm = loadedViewModel()

        clothesApi.failSummary = true
        purchaseApi.fail = true
        clothesApi.clothes = closetOf(9)
        vm.load()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(ShoppingViewModel.MSG_LOAD_FAILED, state.errorMessage)
        assertEquals(9, state.closetCount)
        assertEquals(12, state.comboCount)
        assertEquals(listOf("p1"), state.recentChecks.map { it.id })

        vm.clearError()
        assertNull(vm.state.value.errorMessage)
    }

    @Test
    fun `closet request failure keeps buttons disabled without the guide`() = runTest(dispatcher) {
        clothesApi.failList = true

        val state = loadedViewModel().state.value

        assertNull(state.closetCount)
        assertFalse(state.canCompare)
        assertFalse(state.showClosetGuide)
        assertEquals(ShoppingViewModel.MSG_LOAD_FAILED, state.errorMessage)
    }

    // ---- FR-39: failure is not "0벌" or "no checks"

    @Test
    fun `failed summary and history show failure notices, not zero or an empty list`() = runTest(dispatcher) {
        clothesApi.failList = true
        purchaseApi.fail = true

        val state = loadedViewModel().state.value

        assertTrue(state.summaryFailed)
        assertTrue(state.historyFailed)
        assertEquals("옷장 요약을 불러오지 못했어요", ShoppingViewModel.MSG_SUMMARY_FAILED)
        assertEquals("최근 판정을 불러오지 못했어요", ShoppingViewModel.MSG_HISTORY_FAILED)
    }

    // ---- FR-39 (#173): connection and server wording

    @Test
    fun `a lost connection shows the connection line in the notices and the toast`() = runTest(dispatcher) {
        clothesApi.listError = SocketTimeoutException("timeout")
        purchaseApi.historyError = UnknownHostException("offline")

        val state = loadedViewModel().state.value

        assertTrue(state.summaryFailed)
        assertTrue(state.historyFailed)
        assertEquals("인터넷 연결을 확인하고 다시 시도해 주세요.", state.summaryNotice)
        assertEquals(NetworkErrors.MSG_NETWORK, state.historyNotice)
        assertEquals(NetworkErrors.MSG_NETWORK, state.errorMessage)
    }

    @Test
    fun `a server error shows the server line`() = runTest(dispatcher) {
        clothesApi.listError = httpError(502)
        purchaseApi.historyError = httpError(500)

        val state = loadedViewModel().state.value

        assertEquals("서버가 잠시 불안정해요. 잠시 후 다시 시도해 주세요.", state.summaryNotice)
        assertEquals(NetworkErrors.MSG_SERVER, state.historyNotice)
        assertEquals(NetworkErrors.MSG_SERVER, state.errorMessage)
    }

    @Test
    fun `other failures keep the existing notices`() = runTest(dispatcher) {
        clothesApi.failList = true
        purchaseApi.fail = true

        val state = loadedViewModel().state.value

        assertEquals(ShoppingViewModel.MSG_SUMMARY_FAILED, state.summaryNotice)
        assertEquals(ShoppingViewModel.MSG_HISTORY_FAILED, state.historyNotice)
        assertEquals(ShoppingViewModel.MSG_LOAD_FAILED, state.errorMessage)
    }

    @Test
    fun `an empty history after a success is the empty state, not a failure`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(3)

        val state = loadedViewModel().state.value

        assertFalse(state.summaryFailed)
        assertFalse(state.historyFailed)
        assertTrue(state.historyLoaded)
        assertTrue(state.recentChecks.isEmpty())
    }

    @Test
    fun `resume after a failure reloads, and after a success it does not`() = runTest(dispatcher) {
        purchaseApi.fail = true
        val vm = loadedViewModel()
        assertTrue(vm.state.value.historyFailed)

        purchaseApi.fail = false
        purchaseApi.records = listOf(record("p1", PurchaseVerdict.BUY, PurchaseDecision.BOUGHT, 1, null, null))
        vm.onResume()
        advanceUntilIdle()

        assertFalse(vm.state.value.historyFailed)
        assertEquals(listOf("p1"), vm.state.value.recentChecks.map { it.id })

        val calls = clothesApi.listCalls
        vm.onResume()
        advanceUntilIdle()
        assertEquals(calls, clothesApi.listCalls)
    }

    @Test
    fun `a failed reload keeps the loaded values without a failure notice`() = runTest(dispatcher) {
        clothesApi.clothes = closetOf(6)
        val vm = loadedViewModel()
        clothesApi.failList = true
        clothesApi.failSummary = true
        purchaseApi.fail = true

        vm.load()
        advanceUntilIdle()

        assertFalse(vm.state.value.summaryFailed)
        assertFalse(vm.state.value.historyFailed)
    }

    private fun closetOf(size: Int): List<Clothes> = (1..size).map {
        Clothes(id = "c$it", imageUrl = "/api/images/c$it.jpg", category = ClothesCategory.TOP,
            color = "블랙", name = "옷 $it", createdAt = null)
    }

    private fun record(
        id: String,
        verdict: PurchaseVerdict,
        decision: PurchaseDecision,
        plus: Int?,
        imageUrl: String?,
        createdAt: String?,
        name: String? = "니트 $id",
        category: ClothesCategory = ClothesCategory.TOP
    ) = PurchaseRecord(
        id = id, name = name, category = category, color = "블랙", price = null, verdict = verdict,
        plus = plus, decision = decision, clothesId = null, imageUrl = imageUrl, createdAt = createdAt
    )
}

private class FakeClothesApi : ClothesApi {
    override suspend fun updateStatus(
        request: com.fashionapp.data.model.ClothesStatusRequest
    ): ApiResponse<com.fashionapp.data.model.ClothesStatusResult> = error("unused")

    var clothes: List<Clothes> = emptyList()
    var comboCount = 0
    var failList = false
    var failSummary = false
    var listCalls = 0

    override suspend fun register(image: MultipartBody.Part): ApiResponse<Clothes> = error("unused")

    override suspend fun getMyClothes(): ApiResponse<List<Clothes>> {
        listCalls++
        listError?.let { throw it }
        if (failList) throw RuntimeException("network")
        return ApiResponse(true, clothes, null)
    }

    /** FR-39 (#173): thrown by the list and the summary when set. */
    var listError: Throwable? = null

    override suspend fun getSummary(): ApiResponse<ClosetSummary> {
        listError?.let { throw it }
        if (failSummary) throw RuntimeException("network")
        return ApiResponse(true, ClosetSummary(comboCount, missing), null)
    }

    var missing: List<ClothesCategory?> = emptyList()

    override suspend fun getNextBest(): ApiResponse<List<com.fashionapp.data.model.NextBest>> = error("unused")

    override suspend fun update(id: String, request: ClothesUpdateRequest): ApiResponse<Clothes> = error("unused")

    override suspend fun reclassify(id: String): ApiResponse<Clothes> = error("unused")

    override suspend fun delete(id: String): ApiResponse<Unit> = error("unused")
}

private class FakePurchaseCheckApi : PurchaseCheckApi {
    var records: List<PurchaseRecord> = emptyList()
    var fail = false

    override suspend fun check(image: MultipartBody.Part, price: RequestBody?): ApiResponse<PurchaseCheckResult> =
        error("unused")

    var historyError: Throwable? = null

    override suspend fun history(): ApiResponse<List<PurchaseRecord>> {
        historyError?.let { throw it }
        if (fail) throw RuntimeException("network")
        return ApiResponse(true, records, null)
    }

    override suspend fun decide(id: String, request: PurchaseDecisionRequest): ApiResponse<PurchaseDecisionResult> =
        error("unused")

    override suspend fun summary(): ApiResponse<PurchaseSummary> = error("unused")

    override suspend fun updateAttributes(id: String, request: PurchaseAttributesRequest): ApiResponse<PurchaseCheckResult> =
        error("unused")
}
