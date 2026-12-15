package com.fashionapp.ui.home

import com.fashionapp.data.api.VtonApi
import com.fashionapp.data.api.WearApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ShareCardCreatedRequest
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.VtonQuota
import com.fashionapp.data.model.VtonResult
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
import com.fashionapp.ui.avatar.sampleAvatar
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.fitting.FittingCopy
import com.fashionapp.ui.navigation.FakeEventApi
import com.fashionapp.ui.navigation.MutableClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant
import java.time.LocalDate

/** FR-48 avatar meme cards: the week card made day by day with the avatar, and the situation card. */
@OptIn(ExperimentalCoroutinesApi::class)
class AvatarMemeViewModelTest {

    private val wearApi = MemeWearApi()
    private val vtonApi = MemeVtonApi()
    private val avatarApi = FakeAvatarApi().apply { avatar = sampleAvatar }
    private val eventApi = FakeEventApi()
    private val boards = mutableListOf<List<String>>()
    // 2026-11-30 (Monday) 01:00 KST
    private val clock = MutableClock(Instant.parse("2026-11-29T16:00:00Z"))

    private val vm by lazy {
        OutfitShareViewModel(
            wearRepository = WearRepository(wearApi),
            reporter = ShareCardReporter(eventApi),
            clock = clock,
            avatarRepository = AvatarRepository(avatarApi),
            vtonRepository = VtonRepository(vtonApi),
            boardMaker = { pieces -> boards += pieces.map { it.key }; byteArrayOf(7) }
        )
    }

    private val look = LookCard(
        items = listOf(
            clothes("shirt", ClothesCategory.TOP, "흰 셔츠"),
            clothes("slacks", ClothesCategory.BOTTOM, "슬랙스"),
            clothes("loafers", ClothesCategory.SHOES, "로퍼")
        ),
        reason = "깔끔한 하루",
        styleTag = "미니멀"
    )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun openWeek(days: Int) {
        wearApi.week = week(days)
        vm.openWeek()
    }

    private fun sheet(): ShareSheet = vm.state.value.sheet!!

    @Test
    fun `each recorded day is fitted with the first piece of each kind and the progress goes up`() {
        openWeek(days = 3)
        assertTrue(sheet().canUseAvatar)
        vtonApi.avatarQuota = 20
        vtonApi.onCall = { progress += sheet().progress }

        vm.chooseAvatar()

        // day i: outer, top, bottom, shoes (first of each kind; the second top and the bag are left out)
        assertEquals(
            (0 until 3).map { listOf("coat$it", "shirt$it", "pants$it", "shoes$it") },
            vtonApi.calls.map { it.ids }
        )
        assertEquals(vtonApi.calls.map { it.ids }, boards)
        assertTrue(vtonApi.calls.all { it.useAvatar == "true" })
        // the progress shown while each day was being made, then cleared
        assertEquals(listOf(AvatarProgress(0, 3), AvatarProgress(1, 3), AvatarProgress(2, 3)), progress)
        assertEquals("아바타가 옷 갈아입는 중 2 / 3", AvatarProgress(1, 3).text)
        assertNull(sheet().progress)

        val card = sheet().content as OutfitShareContent.Week
        assertEquals(ShareKind.AVATAR_WEEK, card.kind)
        assertEquals(listOf("https://img/r0.png", "https://img/r1.png", "https://img/r2.png"), card.cells.map { it.photo })
        assertEquals("옷 9벌로 3일 돌려 입었어요", card.footerText)
        assertNull(card.summaryCellText)
    }

    @Test
    fun `fewer fittings left than days asks before starting and makes only that many`() {
        openWeek(days = 5)
        vtonApi.avatarQuota = 2

        vm.chooseAvatar()

        // nothing is sent before the answer
        assertTrue(vtonApi.calls.isEmpty())
        val shortage = sheet().shortage!!
        assertEquals(AvatarShortage(2, 5), shortage)
        assertEquals("이번 주 아바타 입혀보기가 2회 남아 2일만 만들 수 있어요", shortage.text)

        vm.confirmShortage()

        assertEquals(2, vtonApi.calls.size)
        assertNull(sheet().shortage)
        val card = sheet().content as OutfitShareContent.Week
        assertEquals(ShareKind.AVATAR_WEEK, card.kind)
        assertEquals(listOf("https://img/r0.png", "https://img/r1.png", null, null, null), card.cells.map { it.photo })
        assertEquals(5, card.cells.size)
    }

    @Test
    fun `the collage card choice keeps the FR-43 card without fitting`() {
        openWeek(days = 4)
        vtonApi.avatarQuota = 1

        vm.chooseAvatar()
        vm.declineShortage()

        assertTrue(vtonApi.calls.isEmpty())
        assertNull(sheet().shortage)
        assertEquals(ShareKind.WEEK, sheet().content.kind)
    }

    @Test
    fun `no fittings left tells the weekly limit and stays on the collage card`() {
        openWeek(days = 3)
        vtonApi.avatarQuota = 0

        vm.chooseAvatar()

        assertTrue(vtonApi.calls.isEmpty())
        assertNull(sheet().shortage)
        assertEquals(FittingCopy.MSG_WEEKLY_LIMIT, vm.state.value.message)
        assertEquals(ShareKind.WEEK, sheet().content.kind)
    }

    @Test
    fun `a failed day keeps its collage and the card is still made to the end`() {
        openWeek(days = 4)
        vtonApi.avatarQuota = 20
        vtonApi.failures[1] = RuntimeException("timeout")
        vtonApi.failures[2] = httpError(502)

        vm.chooseAvatar()

        assertEquals(4, vtonApi.calls.size)
        val card = sheet().content as OutfitShareContent.Week
        assertEquals(listOf("https://img/r0.png", null, null, "https://img/r3.png"), card.cells.map { it.photo })
        // the failed days still have their pieces for the collage
        assertTrue(card.cells.all { it.pieces.isNotEmpty() })
        assertNull(sheet().progress)
        assertNull(vm.state.value.message)
    }

    @Test
    fun `the weekly limit mid-way stops fitting and the rest are collages`() {
        openWeek(days = 4)
        vtonApi.failures[1] = httpError(429)

        vm.chooseAvatar()

        assertEquals(2, vtonApi.calls.size)
        val card = sheet().content as OutfitShareContent.Week
        assertEquals(listOf("https://img/r0.png", null, null, null), card.cells.map { it.photo })
    }

    @Test
    fun `missing consent stops and keeps the collage card`() {
        openWeek(days = 3)
        vtonApi.failures[0] = httpError(403)

        vm.chooseAvatar()

        assertEquals(1, vtonApi.calls.size)
        assertEquals(ShareKind.WEEK, sheet().content.kind)
        assertEquals(OutfitShareViewModel.MSG_AVATAR_CONSENT, vm.state.value.message)
    }

    @Test
    fun `without an avatar there is no avatar choice`() {
        avatarApi.avatar = null
        openWeek(days = 3)

        assertFalse(sheet().canUseAvatar)
        vm.chooseAvatar()
        assertTrue(vtonApi.calls.isEmpty())
    }

    @Test
    fun `situation card with the avatar, the title stays editable and switching back is free`() {
        vm.openSituation(look, Situation.WORK)
        vm.setTitle("월요일 출근룩")

        vm.chooseAvatar()

        assertEquals(listOf(listOf("shirt", "slacks", "loafers")), vtonApi.calls.map { it.ids })
        val card = sheet().content as OutfitShareContent.Situation
        assertEquals(ShareKind.AVATAR_SITUATION, card.kind)
        assertEquals("https://img/r0.png", card.photo)
        assertEquals("월요일 출근룩", card.title)
        assertEquals("흰 셔츠 · 슬랙스 · 로퍼", card.namesText)

        vm.setTitle("출근 아바타 코디 모음 한 줄 넘게")
        assertEquals(12, sheet().content.title.length)

        vm.chooseCollage()
        assertEquals(ShareKind.SITUATION, sheet().content.kind)
        vm.chooseAvatar()
        assertEquals(ShareKind.AVATAR_SITUATION, sheet().content.kind)
        // the made card is reused, not fitted again
        assertEquals(1, vtonApi.calls.size)
    }

    @Test
    fun `the try-on result card offers no avatar choice`() {
        val pieces = listOf(CollagePiece("shirt", ClothesCategory.TOP, "셔츠", null))
        vm.openTryOn(pieces, "https://img/tryon.png", Situation.DAILY)

        assertFalse(sheet().canUseAvatar)
    }

    @Test
    fun `avatar cards and their events carry no nickname, height, weight or location`() {
        openWeek(days = 3)
        vm.chooseAvatar()
        vm.selectRatio(ShareRatio.STORY)
        val week = sheet().content
        vm.onShared()

        vm.openSituation(look, Situation.DATE)
        vm.chooseAvatar()
        val situation = sheet().content
        vm.onShared()

        assertEquals(
            listOf(ShareCardCreatedRequest("AVATAR_WEEK", "STORY", 3), ShareCardCreatedRequest("AVATAR_SITUATION", "FEED", null)),
            eventApi.shareCards
        )
        val forbidden = listOfNotNull(
            "${sampleAvatar.heightCm}", "${sampleAvatar.weightKg}", "cm", "kg", sampleAvatar.bodyDescription,
            "테스터", "서울", "강남"
        )
        val printed = (week.printedTexts() + situation.printedTexts()).joinToString("\n")
        forbidden.forEach { assertFalse("card shows $it", printed.contains(it)) }
        val sent = eventApi.shareCards.joinToString("\n") { it.toString() }
        forbidden.forEach { assertFalse("event carries $it", sent.contains(it)) }
    }

    private val progress = mutableListOf<AvatarProgress?>()

    private fun httpError(status: Int): HttpException {
        val body = """{"success":false,"message":"x","code":"X"}""".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(status, body))
    }

    private fun clothes(id: String, category: ClothesCategory, name: String) = Clothes(
        id = id, imageUrl = "/api/images/clothes/$id.jpg", category = category, color = "블랙", name = name,
        createdAt = null
    )

    /** [recordedDays] days from Monday, each with a bag, two tops, an outer, pants and shoes. */
    private fun week(recordedDays: Int): WearWeek {
        val monday = LocalDate.of(2026, 11, 30)
        val days = (0 until 7).map { i ->
            val pieces = if (i < recordedDays) {
                listOf(
                    WearWeekPiece("bag$i", "가방", ClothesCategory.ETC, null),
                    WearWeekPiece("shirt$i", "셔츠", ClothesCategory.TOP, null),
                    WearWeekPiece("tee$i", "티", ClothesCategory.TOP, null),
                    WearWeekPiece("pants$i", "바지", ClothesCategory.BOTTOM, null),
                    WearWeekPiece("coat$i", "코트", ClothesCategory.OUTER, null),
                    WearWeekPiece("shoes$i", "신발", ClothesCategory.SHOES, null)
                )
            } else {
                emptyList()
            }
            WearWeekDay(monday.plusDays(i.toLong()).toString(), pieces)
        }
        return WearWeek(monday.toString(), monday.plusDays(6).toString(), recordedDays, recordedDays * 3, days)
    }
}

private class MemeWearApi : WearApi {
    var week: WearWeek? = null
    override suspend fun getWeek(date: String): ApiResponse<WearWeek> = ApiResponse(true, week, null)
    override suspend fun getSummary(): ApiResponse<WearSummary> = error("unused")
    override suspend fun record(request: WearRecordRequest): ApiResponse<WearRecordResult> = error("unused")
}

/** Avatar fittings answer "https://img/r{n}.png" for call n, or throw the failure set for that call. */
private class MemeVtonApi : VtonApi {
    class Call(val ids: List<String>, val useAvatar: String)

    var avatarQuota: Int? = null
    val failures = mutableMapOf<Int, Throwable>()
    val calls = mutableListOf<Call>()
    var onCall: () -> Unit = {}

    override suspend fun tryOnAvatar(
        garmentImage: MultipartBody.Part,
        clothesIds: List<MultipartBody.Part>,
        useAvatar: RequestBody
    ): ApiResponse<VtonResult> {
        onCall()
        val index = calls.size
        calls += Call(clothesIds.map { text(it.body) }, text(useAvatar))
        failures[index]?.let { throw it }
        return ApiResponse(true, VtonResult("https://img/r$index.png", remainingThisWeek = null), null)
    }

    override suspend fun quota(): ApiResponse<VtonQuota> = ApiResponse(true, VtonQuota(3, avatarQuota), null)

    override suspend fun styleIntent(
        body: com.fashionapp.data.model.StyleIntentRequest
    ): ApiResponse<com.fashionapp.data.model.StyleIntentResult> = error("unused")

    override suspend fun tryOn(
        personImage: MultipartBody.Part,
        garmentImage: MultipartBody.Part,
        garmentDesc: RequestBody
    ): ApiResponse<VtonResult> = error("unused")

    override suspend fun tryOnOutfit(
        personImage: MultipartBody.Part,
        garmentImage: MultipartBody.Part,
        clothesIds: List<MultipartBody.Part>
    ): ApiResponse<VtonResult> = error("unused")

    private fun text(body: RequestBody): String = Buffer().also { body.writeTo(it) }.readUtf8()
}
