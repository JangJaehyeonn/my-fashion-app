package com.fashionapp.ui.fitting

import com.fashionapp.data.api.AuthApi
import com.fashionapp.data.api.VtonApi
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.StyleIntentRequest
import com.fashionapp.data.model.StyleIntentResult
import com.fashionapp.data.model.UserProfile
import com.fashionapp.data.model.VtonQuota
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.FittingGarmentHandoff
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.ProductPage
import com.fashionapp.data.repository.CandidateOrigin
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.repository.ProductPageRepository
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
import com.fashionapp.ui.signup.testProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.InputStream

/** FR-37: weekly remaining count, limit message, start button rule and re-consent on the fitting screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class FittingViewModelTest {

    private val vtonApi = FakeVtonApi()
    private val authApi = ConsentAuthApi()

    private val viewModel by lazy {
        FittingViewModel(
            productPageRepository = ProductPageRepository(),
            vtonRepository = VtonRepository(vtonApi),
            authRepository = AuthRepository(authApi, FakeTokenStore()),
            garmentHandoff = FittingGarmentHandoff(),
            uploadParts = VtonUploadParts(object : UploadImageCompressor {
                override suspend fun compress(open: () -> InputStream?): ByteArray = ByteArray(0)
            }),
            outfitHandoff = outfitHandoff
        )
    }

    private val outfitHandoff = OutfitTryOnHandoff()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun parts(): VtonParts {
        val jpeg = "image/jpeg".toMediaType()
        return VtonParts(
            MultipartBody.Part.createFormData("personImage", "p.jpg", byteArrayOf(1).toRequestBody(jpeg)),
            MultipartBody.Part.createFormData("garmentImage", "g.jpg", byteArrayOf(2).toRequestBody(jpeg)),
            "".toRequestBody("text/plain".toMediaType())
        )
    }

    @Test
    fun `entering the screen shows this week's remaining fittings`() {
        vtonApi.quota = 2

        viewModel.refreshQuota()

        assertEquals(2, viewModel.remainingThisWeek.value)
        assertEquals("이번 주 남은 피팅 2회", FittingCopy.remainingLabel(viewModel.remainingThisWeek.value!!))
    }

    @Test
    fun `a successful fitting updates the remaining count from the response`() {
        vtonApi.quota = 3
        vtonApi.result = VtonResult("https://img/r.png", remainingThisWeek = 2)
        viewModel.refreshQuota()

        viewModel.submit { parts() }

        assertEquals("https://img/r.png", viewModel.result.value?.resultImageUrl)
        assertEquals(2, viewModel.remainingThisWeek.value)
    }

    @Test
    fun `zero remaining disables the start button`() {
        vtonApi.result = VtonResult("https://img/r.png", remainingThisWeek = 0)
        viewModel.submit { parts() }

        assertEquals(0, viewModel.remainingThisWeek.value)
        assertFalse(FittingCopy.canStart(false, hasGarment = true, hasPerson = true, remaining = viewModel.remainingThisWeek.value))
        assertTrue(FittingCopy.canStart(false, hasGarment = true, hasPerson = true, remaining = 1))
        // not loaded yet (or the server does not know): the server still decides
        assertTrue(FittingCopy.canStart(false, hasGarment = true, hasPerson = true, remaining = null))
        assertFalse(FittingCopy.canStart(true, hasGarment = true, hasPerson = true, remaining = 1))
    }

    @Test
    fun `weekly limit response shows the limit message and sets zero`() {
        vtonApi.quota = 1
        viewModel.refreshQuota()
        vtonApi.error = httpError(429, "VTON_WEEKLY_LIMIT", FittingCopy.MSG_WEEKLY_LIMIT)

        viewModel.submit { parts() }

        assertEquals("이번 주 가상 피팅을 다 썼어요. 다음 주 월요일에 다시 쓸 수 있어요.", viewModel.errorMessage.value)
        assertEquals(0, viewModel.remainingThisWeek.value)
        assertNull(viewModel.result.value)
    }

    @Test
    fun `start with zero remaining shows the limit message without calling the server`() {
        vtonApi.quota = 0
        authApi.consentAt = "2026-12-10T10:00:00"
        viewModel.refreshConsent()
        viewModel.refreshQuota()
        var started = false

        viewModel.requestTryOn { started = true }

        assertFalse(started)
        assertEquals(FittingCopy.MSG_WEEKLY_LIMIT, viewModel.errorMessage.value)
        assertEquals(0, vtonApi.tryOnCalls)
    }

    @Test
    fun `outdated consent (server answers null) opens the consent dialog again`() {
        // the server hides consent given to the old Hugging Face notice
        authApi.consentAt = null
        viewModel.refreshConsent()
        var started = false

        viewModel.requestTryOn { started = true }

        assertFalse(started)
        assertTrue(viewModel.showConsentDialog.value)
    }

    @Test
    fun `403 from the fitting API opens the consent dialog again`() {
        authApi.consentAt = "2026-11-01T10:00:00"
        viewModel.refreshConsent()
        vtonApi.error = httpError(403, "VTON_CONSENT_REQUIRED", "가상 피팅을 쓰려면 사진 전송에 동의해 주세요.")

        viewModel.submit { parts() }

        assertEquals(false, viewModel.hasConsent.value)
        assertTrue(viewModel.showConsentDialog.value)
    }

    @Test
    fun `agreeing saves consent and continues to the fitting`() {
        var continued = false

        viewModel.agreeAndThen { continued = true }

        assertEquals(1, authApi.grants)
        assertEquals(true, viewModel.hasConsent.value)
        assertFalse(viewModel.showConsentDialog.value)
        assertTrue(continued)
    }

    @Test
    fun `transfer texts name Google Gemini API and no longer mention Hugging Face`() {
        val texts = listOf(FittingCopy.TRANSFER_NOTICE, FittingCopy.CONSENT_BODY, FittingCopy.REVOKE_MENU_DESCRIPTION, FittingCopy.REVOKE_BODY)
        texts.forEach {
            assertTrue(it, it.contains("Google(Gemini API, 미국)"))
            assertFalse(it, it.contains("Hugging Face"))
        }
        listOf(FittingCopy.TRANSFER_NOTICE, FittingCopy.CONSENT_BODY).forEach {
            assertTrue(it, it.contains("모델 학습에 쓰지 않"))
            assertTrue(it, it.contains("원본 전신 사진을 저장하지 않"))
        }
    }

    private fun httpError(status: Int, code: String, message: String): HttpException {
        val body = """{"success":false,"data":null,"message":"$message","code":"$code"}"""
            .toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(status, body))
    }

    // ---- FR-49 '내 옷이랑 같이 입혀보기' ----

    @Test
    fun `product title words preselect the kind`() {
        val cases = mapOf(
            "울 블렌드 롱 코트" to ClothesCategory.OUTER,
            "데님 트러커 자켓" to ClothesCategory.OUTER,
            "경량 패딩 점퍼" to ClothesCategory.OUTER,
            "오버핏 맨투맨" to ClothesCategory.TOP,
            "크루넥 니트" to ClothesCategory.TOP,
            "옥스포드 셔츠" to ClothesCategory.TOP,
            "와이드 슬랙스" to ClothesCategory.BOTTOM,
            "스트레이트 청바지" to ClothesCategory.BOTTOM,
            "플리츠 스커트" to ClothesCategory.BOTTOM,
            "캔버스 스니커즈" to ClothesCategory.SHOES,
            "페니 로퍼" to ClothesCategory.SHOES,
            "첼시 부츠" to ClothesCategory.SHOES
        )
        cases.forEach { (title, kind) -> assertEquals(title, kind, CandidateKind.fromTitle(title)) }
        assertNull(CandidateKind.fromTitle("에코백"))
        assertNull(CandidateKind.fromTitle(null))
        assertEquals(
            listOf(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES),
            CandidateKind.CHOICES
        )
    }

    @Test
    fun `loading a product chooses the kind chip from its title, no match leaves it unselected`() {
        viewModel.showProduct(ProductPage("2024 FW 울 코트", listOf("https://shop/a.jpg")))
        assertEquals(ClothesCategory.OUTER, viewModel.candidateCategory.value)

        viewModel.showProduct(ProductPage("데일리 에코백", listOf("https://shop/b.jpg")))
        assertNull(viewModel.candidateCategory.value)
        viewModel.selectCandidateCategory(ClothesCategory.TOP)
        assertEquals(ClothesCategory.TOP, viewModel.candidateCategory.value)
    }

    @Test
    fun `wear with my clothes hands only the candidate to outfit picking`() {
        viewModel.showProduct(ProductPage("오버핏 맨투맨", listOf("https://shop/a.jpg")))

        viewModel.tryOnWithMyClothes { byteArrayOf(4, 2) }

        assertTrue(viewModel.openOutfitTryOn.value)
        val start = outfitHandoff.take()!!
        assertTrue(start.pieces.isEmpty())
        val candidate = start.candidate!!
        assertEquals(ClothesCategory.TOP, candidate.category)
        assertEquals("오버핏 맨투맨", candidate.name)
        assertEquals(CandidateOrigin.FITTING, candidate.origin)
        assertTrue(candidate.photo.contentEquals(byteArrayOf(4, 2)))
        // no fitting was sent from here
        assertEquals(0, vtonApi.tryOnCalls)

        viewModel.onOutfitTryOnOpened()
        assertFalse(viewModel.openOutfitTryOn.value)
    }

    @Test
    fun `wear with my clothes needs a kind and reports an unreadable photo`() {
        viewModel.showProduct(ProductPage("에코백", listOf("https://shop/a.jpg")))
        viewModel.tryOnWithMyClothes { byteArrayOf(1) }
        assertFalse(viewModel.openOutfitTryOn.value)
        assertNull(outfitHandoff.take())

        viewModel.selectCandidateCategory(ClothesCategory.SHOES)
        viewModel.tryOnWithMyClothes { error("옷 사진을 읽지 못했어요.") }
        assertFalse(viewModel.openOutfitTryOn.value)
        assertEquals("옷 사진을 읽지 못했어요.", viewModel.errorMessage.value)
        assertFalse(viewModel.isPreparingCandidate.value)
    }

    @Test
    fun `fitting screen button texts`() {
        assertEquals("이 옷은", FittingCopy.KIND_LABEL)
        assertEquals("내 옷이랑 같이 입혀보기", FittingCopy.WEAR_WITH_MINE)
        assertEquals("내 사진에 이 옷만 입혀보기", FittingCopy.SINGLE_PIECE)
    }
}

internal class FakeVtonApi : VtonApi {
    var quota: Int? = null
    var result = VtonResult("https://img/result.png", remainingThisWeek = null)
    var error: Throwable? = null
    var tryOnCalls = 0

    override suspend fun tryOn(
        personImage: MultipartBody.Part,
        garmentImage: MultipartBody.Part,
        garmentDesc: RequestBody
    ): ApiResponse<VtonResult> {
        tryOnCalls++
        error?.let { throw it }
        return ApiResponse(true, result, null)
    }

    // FR-45 outfit fitting: the board part and the clothesIds parts of each call
    val outfitCalls = mutableListOf<Pair<MultipartBody.Part, List<MultipartBody.Part>>>()

    override suspend fun tryOnOutfit(
        personImage: MultipartBody.Part,
        garmentImage: MultipartBody.Part,
        clothesIds: List<MultipartBody.Part>
    ): ApiResponse<VtonResult> {
        outfitCalls += garmentImage to clothesIds
        error?.let { throw it }
        return ApiResponse(true, result, null)
    }

    // FR-47 avatar fitting: the board part, the clothesIds parts and the useAvatar part of each call
    var avatarQuota: Int? = null
    val avatarCalls = mutableListOf<Triple<MultipartBody.Part, List<MultipartBody.Part>, RequestBody>>()

    override suspend fun tryOnAvatar(
        garmentImage: MultipartBody.Part,
        clothesIds: List<MultipartBody.Part>,
        useAvatar: RequestBody
    ): ApiResponse<VtonResult> {
        avatarCalls += Triple(garmentImage, clothesIds, useAvatar)
        error?.let { throw it }
        return ApiResponse(true, result, null)
    }

    override suspend fun quota(): ApiResponse<VtonQuota> = ApiResponse(true, VtonQuota(quota, avatarQuota), null)

    // FR-51 '말로 정하기': the sentences sent, the answer to give (or the failure to throw)
    val styleIntentTexts = mutableListOf<String>()
    var styleIntentResult = StyleIntentResult()
    var styleIntentError: Throwable? = null

    override suspend fun styleIntent(body: StyleIntentRequest): ApiResponse<StyleIntentResult> {
        styleIntentTexts += body.text
        styleIntentError?.let { throw it }
        return ApiResponse(true, styleIntentResult, null)
    }
}

/** Profile with a configurable vtonConsentAt; granting sets it. */
internal class ConsentAuthApi(private val base: AuthApi = FakeAuthApi()) : AuthApi by base {
    var consentAt: String? = null
    var grants = 0

    override suspend fun getMyProfile(): ApiResponse<UserProfile> =
        ApiResponse(true, testProfile.copy(vtonConsentAt = consentAt), null)

    override suspend fun grantVtonConsent(): ApiResponse<UserProfile> {
        grants++
        consentAt = "2026-12-10T10:00:00"
        return getMyProfile()
    }
}
