package com.fashionapp.ui.home

import com.fashionapp.data.api.WearApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ShareCardCreatedRequest
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.WearRecordRequest
import com.fashionapp.data.model.WearRecordResult
import com.fashionapp.data.model.WearSummary
import com.fashionapp.data.model.WearWeek
import com.fashionapp.data.model.WearWeekDay
import com.fashionapp.data.model.WearWeekPiece
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.data.repository.ShareCardReporter
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.avatar.FakeAvatarApi
import com.fashionapp.ui.fitting.FakeVtonApi
import com.fashionapp.ui.navigation.FakeEventApi
import com.fashionapp.ui.navigation.MutableClock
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** FR-43: weekly / situation outfit share cards on the outfit tab. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutfitShareViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val wearApi = FakeWeekWearApi()
    private val eventApi = FakeEventApi()
    // 2026-11-29 (Sunday) 16:00 UTC = 2026-11-30 (Monday) 01:00 KST
    private val clock = MutableClock(Instant.parse("2026-11-29T16:00:00Z"))
    private val vm by lazy {
        OutfitShareViewModel(
            WearRepository(wearApi), ShareCardReporter(eventApi), clock,
            AvatarRepository(FakeAvatarApi()), VtonRepository(FakeVtonApi()), { ByteArray(0) }
        )
    }

    private val look = LookCard(
        items = listOf(
            clothes("top", ClothesCategory.TOP, "흰 셔츠"),
            clothes("pants", ClothesCategory.BOTTOM, "슬랙스"),
            clothes("shoes", ClothesCategory.SHOES, "로퍼")
        ),
        reason = "깔끔한 하루",
        styleTag = "미니멀"
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `asks the server for the Korean today`() = runTest(dispatcher) {
        wearApi.week = week(recordedDays = 3, distinct = 5)
        vm.openWeek()
        advanceUntilIdle()

        assertEquals(listOf("2026-11-30"), wearApi.requestedDates)
    }

    @Test
    fun `three or more recorded days open the week card sheet`() = runTest(dispatcher) {
        wearApi.week = week(recordedDays = 3, distinct = 5)

        vm.openWeek()
        assertTrue(vm.state.value.loadingWeek)
        advanceUntilIdle()

        val sheet = vm.state.value.sheet
        assertNotNull(sheet)
        assertEquals(ShareKind.WEEK, sheet!!.content.kind)
        assertEquals(ShareRatio.FEED, sheet.ratio)
        assertEquals("이번 주 코디", sheet.content.title)
        assertNull(vm.state.value.message)
        assertFalse(vm.state.value.loadingWeek)
    }

    @Test
    fun `under three recorded days shows the guide instead of the sheet`() = runTest(dispatcher) {
        wearApi.week = week(recordedDays = 2, distinct = 4)

        vm.openWeek()
        advanceUntilIdle()

        assertNull(vm.state.value.sheet)
        assertEquals("이번 주 기록 2일 · 1일 더 기록하면 주간 카드를 만들 수 있어요", vm.state.value.message)

        vm.clearMessage()
        wearApi.week = week(recordedDays = 0, distinct = 0)
        vm.openWeek()
        advanceUntilIdle()
        assertEquals("이번 주 기록 0일 · 3일 더 기록하면 주간 카드를 만들 수 있어요", vm.state.value.message)
    }

    @Test
    fun `a failed week load shows a message and no sheet`() = runTest(dispatcher) {
        wearApi.fail = true

        vm.openWeek()
        advanceUntilIdle()

        assertNull(vm.state.value.sheet)
        assertEquals(OutfitShareViewModel.MSG_WEEK_FAILED, vm.state.value.message)
    }

    @Test
    fun `week card footer uses the API counts`() = runTest(dispatcher) {
        wearApi.week = week(recordedDays = 4, distinct = 7)

        vm.openWeek()
        advanceUntilIdle()

        val content = vm.state.value.sheet!!.content as OutfitShareContent.Week
        assertEquals("옷 7벌로 4일 돌려 입었어요", content.footerText)
        assertEquals("옷 7벌로 4일", content.summaryCellText)
    }

    @Test
    fun `title edits are one line of at most 12 characters and blank falls back to the default`() = runTest(dispatcher) {
        vm.openSituation(look, Situation.WORK)
        assertEquals("출근 코디", vm.state.value.sheet!!.content.title)

        vm.setTitle("월요일\n출근룩 모음집 일곱 여덟")
        val sheet = vm.state.value.sheet!!
        assertEquals(12, sheet.titleInput.length)
        assertFalse(sheet.titleInput.contains('\n'))
        assertEquals(sheet.titleInput, sheet.content.title)

        vm.setTitle("   ")
        assertEquals("출근 코디", vm.state.value.sheet!!.content.title)
    }

    @Test
    fun `sharing a week card records kind, ratio and recordedDays only`() = runTest(dispatcher) {
        wearApi.week = week(recordedDays = 5, distinct = 6)
        vm.openWeek()
        advanceUntilIdle()
        vm.selectRatio(ShareRatio.STORY)

        vm.onShared()
        advanceUntilIdle()

        assertNull(vm.state.value.sheet)
        assertEquals(listOf(ShareCardCreatedRequest("WEEK", "STORY", 5)), eventApi.shareCards)
    }

    @Test
    fun `sharing a situation card records SITUATION without recordedDays`() = runTest(dispatcher) {
        vm.openSituation(look, Situation.DATE)
        vm.onShared()
        advanceUntilIdle()

        assertEquals(listOf(ShareCardCreatedRequest("SITUATION", "FEED", null)), eventApi.shareCards)
    }

    @Test
    fun `a failed event send never blocks sharing, a failed share sheet keeps the size sheet`() = runTest(dispatcher) {
        vm.openSituation(look, Situation.DAILY)
        vm.onShareFailed()
        assertNotNull(vm.state.value.sheet)
        assertEquals(OutfitShareViewModel.MSG_SHARE_FAILED, vm.state.value.message)

        eventApi.fail = true
        vm.onShared()
        advanceUntilIdle()
        assertNull(vm.state.value.sheet)
    }

    @Test
    fun `dismissing closes the sheet without an event`() = runTest(dispatcher) {
        vm.openSituation(look, Situation.TRAVEL)
        vm.dismissSheet()
        vm.onShared()
        advanceUntilIdle()

        assertNull(vm.state.value.sheet)
        assertTrue(eventApi.shareCards.isEmpty())
    }

    private fun clothes(id: String, category: ClothesCategory, name: String) = Clothes(
        id = id, imageUrl = "/api/images/clothes/$id.jpg", category = category, color = "블랙", name = name,
        createdAt = null
    )

    private fun week(recordedDays: Int, distinct: Int): WearWeek {
        val monday = LocalDate.of(2026, 11, 30)
        val days = (0 until 7).map { i ->
            val pieces = if (i < recordedDays) {
                listOf(WearWeekPiece("t$i", "셔츠$i", ClothesCategory.TOP, "/api/images/clothes/t$i.jpg"))
            } else {
                emptyList()
            }
            WearWeekDay(monday.plusDays(i.toLong()).toString(), pieces)
        }
        return WearWeek(monday.toString(), monday.plusDays(6).toString(), recordedDays, distinct, days)
    }
}

private class FakeWeekWearApi : WearApi {
    var week: WearWeek? = null
    var fail = false
    val requestedDates = mutableListOf<String>()

    override suspend fun getWeek(date: String): ApiResponse<WearWeek> {
        requestedDates += date
        if (fail) throw RuntimeException("network")
        return ApiResponse(true, week, null)
    }

    override suspend fun getSummary(): ApiResponse<WearSummary> = error("unused")
    override suspend fun record(request: WearRecordRequest): ApiResponse<WearRecordResult> = error("unused")
}
