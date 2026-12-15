package com.fashionapp.ui.outfittryon

import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.StyleIntentResult
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.ui.avatar.FakeAvatarApi
import com.fashionapp.ui.avatar.sampleAvatar
import com.fashionapp.ui.closet.ReviewFakeClothesApi
import com.fashionapp.ui.fitting.ConsentAuthApi
import com.fashionapp.ui.fitting.FakeVtonApi
import com.fashionapp.ui.signup.FakeTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MultipartBody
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
import java.io.IOException
import java.io.InputStream

/** FR-51 '말로 정하기': the answer goes on the chips, matched=false shows the notice, the sentence stays on screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class StyleTextViewModelTest {

    private val vtonApi = FakeVtonApi()
    private val authApi = ConsentAuthApi()
    private val clothesApi = ReviewFakeClothesApi()
    private val avatarApi = FakeAvatarApi()

    private val shirt = piece("shirt", ClothesCategory.TOP)
    private val slacks = piece("slacks", ClothesCategory.BOTTOM)

    private val viewModel by lazy {
        OutfitTryOnViewModel(
            vtonRepository = VtonRepository(vtonApi),
            clothesRepository = ClothesRepository(clothesApi),
            authRepository = AuthRepository(authApi, FakeTokenStore()),
            handoff = OutfitTryOnHandoff(),
            uploadParts = VtonUploadParts(object : UploadImageCompressor {
                override suspend fun compress(open: () -> InputStream?): ByteArray = ByteArray(0)
            }),
            avatarRepository = AvatarRepository(avatarApi),
            photoCompressor = FakeCleaner()
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        clothesApi.clothes = listOf(shirt, slacks)
        authApi.consentAt = "2026-12-10T10:00:00"
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun piece(id: String, category: ClothesCategory) =
        Clothes(id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = id, createdAt = null)

    private fun styleField(parts: List<MultipartBody.Part>): String? =
        parts.firstOrNull { it.headers?.get("Content-Disposition").orEmpty().contains("name=\"styleOptions\"") }
            ?.let { Buffer().also { b -> it.body.writeTo(b) }.readUtf8() }

    private fun startWith(vararg items: Clothes) {
        viewModel.start()
        items.forEach(viewModel::pick)
    }

    @Test
    fun `the answer goes on the chips, where it can be changed right away`() {
        startWith(shirt, slacks)
        vtonApi.styleIntentResult = StyleIntentResult(listOf("TOP_TUCKED_IN", "SLEEVES_ROLLED"), matched = true)

        viewModel.onStyleTextChange("셔츠는 바지에 넣고 소매는 걷어줘")
        assertTrue(viewModel.state.value.canApplyStyleText)
        viewModel.applyStyleText()

        val state = viewModel.state.value
        assertEquals(listOf("셔츠는 바지에 넣고 소매는 걷어줘"), vtonApi.styleIntentTexts)
        assertEquals("TOP_TUCKED_IN,SLEEVES_ROLLED", state.style.wireValue)
        assertNull(state.styleTextNotice)
        assertFalse(state.isResolvingStyle)

        // the user fixes a chip by hand
        viewModel.toggleStyle(StyleOption.TOP_UNTUCKED)
        assertEquals("TOP_UNTUCKED,SLEEVES_ROLLED", viewModel.state.value.style.wireValue)
    }

    @Test
    fun `groups the sentence does not mention keep their chips, groups that do not fit are dropped`() {
        startWith(shirt)
        viewModel.toggleStyle(StyleOption.SLEEVES_LONG)
        vtonApi.styleIntentResult = StyleIntentResult(listOf("PANTS_CUFFED", "UNKNOWN"), matched = true)

        viewModel.onStyleTextChange("바지 단 접어줘")
        viewModel.applyStyleText()
        // no bottom → no 바지 단; the sleeves choice stays
        assertEquals("SLEEVES_LONG", viewModel.state.value.style.wireValue)

        viewModel.pick(slacks)
        vtonApi.styleIntentResult = StyleIntentResult(listOf("SLEEVES_ROLLED", "PANTS_CUFFED"), matched = true)
        viewModel.applyStyleText()
        assertEquals("SLEEVES_ROLLED,PANTS_CUFFED", viewModel.state.value.style.wireValue)
    }

    @Test
    fun `matched=false shows the notice and leaves the chips, typing hides it`() {
        startWith(shirt, slacks)
        viewModel.toggleStyle(StyleOption.PANTS_LONG)
        vtonApi.styleIntentResult = StyleIntentResult(emptyList(), matched = false)

        viewModel.onStyleTextChange("멋있게 해줘")
        viewModel.applyStyleText()

        assertEquals("이해하지 못했어요. 아래 칩에서 골라 주세요", viewModel.state.value.styleTextNotice)
        assertEquals("PANTS_LONG", viewModel.state.value.style.wireValue)

        viewModel.onStyleTextChange("멋있게 해줘 소매")
        assertNull(viewModel.state.value.styleTextNotice)
    }

    @Test
    fun `a failure shows the server message or the fallback line under the input`() {
        startWith(shirt, slacks)
        viewModel.onStyleTextChange("소매 걷어줘")

        val body = """{"success":false,"message":"말로 정하기는 하루 30번까지 쓸 수 있어요. 아래 칩에서 골라 주세요.","code":"STYLE_INTENT_LIMIT"}"""
        vtonApi.styleIntentError = HttpException(Response.error<Any>(429, body.toResponseBody(null)))
        viewModel.applyStyleText()
        assertEquals("말로 정하기는 하루 30번까지 쓸 수 있어요. 아래 칩에서 골라 주세요.", viewModel.state.value.styleTextNotice)

        vtonApi.styleIntentError = IOException("offline")
        viewModel.applyStyleText()
        assertEquals(OutfitTryOnCopy.STYLE_TEXT_FAILED, viewModel.state.value.styleTextNotice)
        assertTrue(viewModel.state.value.style.isEmpty)
        assertFalse(viewModel.state.value.isResolvingStyle)
    }

    @Test
    fun `blank input cannot be applied and input is cut at 60 characters`() {
        startWith(shirt, slacks)
        viewModel.onStyleTextChange("   ")
        assertFalse(viewModel.state.value.canApplyStyleText)
        viewModel.applyStyleText()
        assertTrue(vtonApi.styleIntentTexts.isEmpty())

        viewModel.onStyleTextChange("가".repeat(70))
        assertEquals(60, viewModel.state.value.styleText.length)
    }

    @Test
    fun `on the result screen the answer enables restyle, and the sentence never goes with a fitting`() {
        avatarApi.avatar = sampleAvatar
        vtonApi.avatarQuota = 20
        startWith(shirt, slacks)
        vtonApi.result = VtonResult("https://img/a.png", remainingThisWeek = 19)
        viewModel.tryOnWithAvatar { byteArrayOf(1) }
        assertFalse(viewModel.state.value.canRestyle)

        vtonApi.styleIntentResult = StyleIntentResult(listOf("TOP_TUCKED_IN"), matched = true)
        viewModel.onStyleTextChange("셔츠 넣어줘")
        viewModel.applyStyleText()
        assertTrue(viewModel.state.value.canRestyle)

        viewModel.restyle()
        viewModel.tryOnWithAvatar { byteArrayOf(1) }
        val parts = vtonApi.avatarCalls.last().second
        assertEquals("TOP_TUCKED_IN", styleField(parts))
        val sent = parts.joinToString { Buffer().also { b -> it.body.writeTo(b) }.readUtf8() }
        assertFalse(sent.contains("셔츠 넣어줘"))
    }

    @Test
    fun `copy follows the ui spec`() {
        assertEquals("말로 정하기 · 예: 셔츠는 넣고 소매는 걷어줘", OutfitTryOnCopy.STYLE_TEXT_HINT)
        assertEquals("적용", OutfitTryOnCopy.STYLE_TEXT_APPLY)
        assertEquals("이해하지 못했어요. 아래 칩에서 골라 주세요", OutfitTryOnCopy.STYLE_TEXT_NOT_UNDERSTOOD)
    }
}
