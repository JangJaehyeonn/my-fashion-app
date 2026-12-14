package com.fashionapp.ui.purchase

import androidx.lifecycle.SavedStateHandle
import com.fashionapp.data.model.PurchaseVerdict
import com.fashionapp.data.model.ResultSharedRequest
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.FittingGarmentHandoff
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.PurchaseCheckRepository
import com.fashionapp.data.repository.ResultShareReporter
import com.fashionapp.ui.navigation.FakeEventApi
import com.fashionapp.ui.theme.WearonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import java.io.ByteArrayInputStream

/** FR-33: share card content (text, badge, cost-per-wear), excluded personal data and RESULT_SHARED props. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShareCardTest {

    private val dispatcher = StandardTestDispatcher()
    private val api = FakePurchaseCheckApi()
    private val eventApi = FakeEventApi()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = PurchaseCheckViewModel(
        SavedStateHandle(mapOf(PurchaseCheckViewModel.ARG_SOURCE to PurchaseSource.CAMERA.name)),
        PurchaseCheckRepository(api, FakeCompressor()),
        FakeProductImageSource(),
        ClothesRepository(FakeClothesApi()),
        ClosetChanges(),
        FittingGarmentHandoff(),
        ResultShareReporter(eventApi),
        OutfitTryOnHandoff()
    )

    private fun TestScope.onResult(): PurchaseCheckViewModel {
        val vm = viewModel()
        vm.onPhotoPicked { ByteArrayInputStream("photo".toByteArray()) }
        advanceUntilIdle()
        vm.setPrice("89000")
        vm.compare()
        advanceUntilIdle()
        assertEquals(PurchaseStage.RESULT, vm.state.value.stage)
        return vm
    }

    // ---- card content ----

    @Test
    fun `card shows name, plus, before to after and logo from the server values`() {
        val card = ShareCardFormatter.from(sampleResult(plus = 4))

        assertEquals("울 니트", card.title)
        assertEquals("+4", card.plusText)
        assertEquals("코디", card.plusUnit)
        assertEquals("지금 10개 → 14개", card.comboChangeText)
        assertEquals("WEARON", card.logo)
        assertEquals(1080, ShareCardFormatter.WIDTH)
        assertEquals(1350, ShareCardFormatter.HEIGHT)
    }

    @Test
    fun `cost per wear is on the card only when the server sent it`() {
        val without = ShareCardFormatter.from(sampleResult())
        assertNull(without.costPerWearText)

        val with = ShareCardFormatter.from(sampleResult().copy(price = 89_000, costPerWear = 2_967, expectedWears = 30))
        assertEquals("한 번 입을 때 약 2,967원 · 1년에 예상 30회", with.costPerWearText)
    }

    @Test
    fun `card has no typed price, nickname or login id`() {
        val card = ShareCardFormatter.from(sampleResult().copy(price = 89_000, costPerWear = 2_967, expectedWears = 30))
        val texts = listOfNotNull(card.title, card.plusText, card.plusUnit, card.comboChangeText,
            card.verdict?.label, card.costPerWearText, card.logo)

        assertTrue(texts.none { it.contains("89,000") || it.contains("직접 입력") })
        // The content type has no field that could carry a nickname, login id or other closet photos
        val fields = ShareCardContent::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }
        assertEquals(
            setOf("title", "plusText", "plusUnit", "comboChangeText", "verdict", "costPerWearText", "logo"),
            fields.toSet()
        )
    }

    @Test
    fun `verdict badge and colors match the FR-18 result card`() {
        val expected = mapOf(
            PurchaseVerdict.SIMILAR to VerdictStyle(VerdictCardTone.BEIGE, VerdictBadgeTone.BROWN, "비슷한 게 있어요"),
            PurchaseVerdict.BUY to VerdictStyle(VerdictCardTone.INK, VerdictBadgeTone.WHITE, "사요"),
            PurchaseVerdict.THINK to VerdictStyle(VerdictCardTone.WHITE, VerdictBadgeTone.LIGHT_BEIGE, "고민해보세요")
        )
        expected.forEach { (verdict, style) ->
            val result = sampleResult(verdict = verdict)
            assertEquals(style, ShareCardFormatter.from(result).verdict)
            assertEquals(PurchaseResultFormatter.format(result, emptyMap()).verdict, ShareCardFormatter.from(result).verdict)
        }
        assertEquals(WearonColors.Accent to WearonColors.White, VerdictColors.badge(VerdictBadgeTone.BROWN))
        assertEquals(WearonColors.White to WearonColors.Ink, VerdictColors.badge(VerdictBadgeTone.WHITE))
        assertEquals(WearonColors.Beige to WearonColors.Ink, VerdictColors.badge(VerdictBadgeTone.LIGHT_BEIGE))
        assertEquals(WearonColors.Beige to WearonColors.Ink, VerdictColors.card(VerdictCardTone.BEIGE))
        assertEquals(WearonColors.Ink to WearonColors.White, VerdictColors.card(VerdictCardTone.INK))
        assertEquals(WearonColors.White to WearonColors.Ink, VerdictColors.card(VerdictCardTone.WHITE))
    }

    // ---- share flow and RESULT_SHARED ----

    @Test
    fun `share prepares the card from the current result`() = runTest(dispatcher) {
        api.result = sampleResult(plus = 3, verdict = PurchaseVerdict.SIMILAR)
        val vm = onResult()
        assertTrue(vm.state.value.canShare)

        vm.share()

        val card = vm.state.value.shareCard
        assertNotNull(card)
        assertEquals("+3", card!!.plusText)
        assertEquals("비슷한 게 있어요", card.verdict?.label)
        assertFalse(vm.state.value.canShare)
    }

    @Test
    fun `opening the share sheet records RESULT_SHARED with verdict and plus only`() = runTest(dispatcher) {
        api.result = sampleResult(plus = 5, verdict = PurchaseVerdict.THINK)
        val vm = onResult()

        vm.share()
        vm.onShareSheetOpened()
        advanceUntilIdle()

        assertEquals(listOf(ResultSharedRequest("THINK", 5)), eventApi.shared)
        assertNull(vm.state.value.shareCard)
        val props = ResultSharedRequest::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") || it == "Companion" }
        assertEquals(setOf("verdict", "plus"), props.toSet())
    }

    @Test
    fun `nothing is recorded before the sheet opens or when it fails`() = runTest(dispatcher) {
        val vm = onResult()

        vm.share()
        advanceUntilIdle()
        assertTrue(eventApi.shared.isEmpty())

        vm.onShareFailed()
        advanceUntilIdle()
        assertTrue(eventApi.shared.isEmpty())
        assertNull(vm.state.value.shareCard)
        assertEquals(PurchaseCheckViewModel.MSG_SHARE_FAILED, vm.state.value.errorMessage)
    }

    @Test
    fun `a failed event send does not show an error`() = runTest(dispatcher) {
        eventApi.fail = true
        val vm = onResult()

        vm.share()
        vm.onShareSheetOpened()
        advanceUntilIdle()

        assertNull(vm.state.value.errorMessage)
        assertTrue(vm.state.value.canShare)
    }

    @Test
    fun `share is not available before the result`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.share()
        assertNull(vm.state.value.shareCard)
        assertFalse(vm.state.value.canShare)
    }
}
