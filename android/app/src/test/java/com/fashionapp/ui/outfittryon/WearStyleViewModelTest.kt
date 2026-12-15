package com.fashionapp.ui.outfittryon

import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.InputStream

/** FR-50 '입는 방식': chip state, groups that do not fit the pieces, and "이 스타일로 다시 입혀보기". */
@OptIn(ExperimentalCoroutinesApi::class)
class WearStyleViewModelTest {

    private val vtonApi = FakeVtonApi()
    private val authApi = ConsentAuthApi()
    private val clothesApi = ReviewFakeClothesApi()
    private val handoff = OutfitTryOnHandoff()
    private val avatarApi = FakeAvatarApi()

    private val coat = piece("coat", ClothesCategory.OUTER)
    private val shirt = piece("shirt", ClothesCategory.TOP)
    private val slacks = piece("slacks", ClothesCategory.BOTTOM)
    private val sneakers = piece("sneakers", ClothesCategory.SHOES)

    private val viewModel by lazy {
        OutfitTryOnViewModel(
            vtonRepository = VtonRepository(vtonApi),
            clothesRepository = ClothesRepository(clothesApi),
            authRepository = AuthRepository(authApi, FakeTokenStore()),
            handoff = handoff,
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
        clothesApi.clothes = listOf(coat, shirt, slacks, sneakers)
        authApi.consentAt = "2026-12-10T10:00:00"
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun piece(id: String, category: ClothesCategory) =
        Clothes(id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = id, createdAt = null)

    private fun text(part: MultipartBody.Part): String = Buffer().also { part.body.writeTo(it) }.readUtf8()

    private fun styleField(parts: List<MultipartBody.Part>): String? =
        parts.firstOrNull { it.headers?.get("Content-Disposition").orEmpty().contains("name=\"styleOptions\"") }
            ?.let(::text)

    private fun pickAll(vararg items: Clothes) = items.forEach(viewModel::pick)

    @Test
    fun `nothing is chosen by default, a chip toggles and replaces the other one of its group`() {
        viewModel.start()
        pickAll(shirt, slacks)
        assertTrue(viewModel.state.value.style.isEmpty)

        viewModel.toggleStyle(StyleOption.TOP_TUCKED_IN)
        assertTrue(viewModel.state.value.style.isChosen(StyleOption.TOP_TUCKED_IN))

        // the other chip of the group replaces it
        viewModel.toggleStyle(StyleOption.TOP_UNTUCKED)
        val replaced = viewModel.state.value.style
        assertTrue(replaced.isChosen(StyleOption.TOP_UNTUCKED))
        assertFalse(replaced.isChosen(StyleOption.TOP_TUCKED_IN))
        assertEquals(1, replaced.count)

        // the same chip again clears the group
        viewModel.toggleStyle(StyleOption.TOP_UNTUCKED)
        assertTrue(viewModel.state.value.style.isEmpty)

        viewModel.toggleStyle(StyleOption.SLEEVES_ROLLED)
        viewModel.toggleStyle(StyleOption.PANTS_CUFFED)
        viewModel.toggleStyle(StyleOption.TOP_TUCKED_IN)
        assertEquals("TOP_TUCKED_IN,SLEEVES_ROLLED,PANTS_CUFFED", viewModel.state.value.style.wireValue)
    }

    @Test
    fun `groups that do not fit the pieces are disabled and cannot be chosen`() {
        viewModel.start()
        assertTrue(viewModel.state.value.enabledStyleGroups.isEmpty())

        // a top only: sleeves yes, tucking and hems no
        pickAll(shirt)
        assertEquals(setOf(StyleGroup.SLEEVES), viewModel.state.value.enabledStyleGroups)
        viewModel.toggleStyle(StyleOption.PANTS_CUFFED)
        viewModel.toggleStyle(StyleOption.TOP_TUCKED_IN)
        assertTrue(viewModel.state.value.style.isEmpty)

        // an outer and a bottom without a top: sleeves and hems, but no tucking
        viewModel.removeSlot(ClothesCategory.TOP)
        pickAll(coat, slacks)
        assertEquals(setOf(StyleGroup.SLEEVES, StyleGroup.PANTS), viewModel.state.value.enabledStyleGroups)

        pickAll(shirt)
        assertEquals(StyleGroup.entries.toSet(), viewModel.state.value.enabledStyleGroups)
    }

    @Test
    fun `removing a piece drops the options that no longer fit`() {
        viewModel.start()
        pickAll(shirt, slacks)
        viewModel.toggleStyle(StyleOption.TOP_TUCKED_IN)
        viewModel.toggleStyle(StyleOption.SLEEVES_ROLLED)
        viewModel.toggleStyle(StyleOption.PANTS_CUFFED)

        viewModel.removeSlot(ClothesCategory.BOTTOM)

        val style = viewModel.state.value.style
        assertEquals("SLEEVES_ROLLED", style.wireValue)
        assertEquals(setOf(StyleGroup.SLEEVES), viewModel.state.value.enabledStyleGroups)
    }

    @Test
    fun `avatar fitting sends the options, and restyle is enabled only when they change`() {
        avatarApi.avatar = sampleAvatar
        vtonApi.avatarQuota = 20
        viewModel.start()
        pickAll(shirt, slacks)
        viewModel.toggleStyle(StyleOption.SLEEVES_ROLLED)
        viewModel.toggleStyle(StyleOption.TOP_TUCKED_IN)
        assertFalse(viewModel.state.value.canRestyle)

        vtonApi.result = VtonResult("https://img/a.png", remainingThisWeek = 19)
        viewModel.requestTryOn()
        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        val done = viewModel.state.value
        assertEquals(OutfitTryOnStep.RESULT, done.step)
        assertEquals("TOP_TUCKED_IN,SLEEVES_ROLLED", styleField(vtonApi.avatarCalls.single().second))
        assertEquals(done.style, done.resultStyle)
        // same options as the result → the button is disabled
        assertFalse(done.canRestyle)
        viewModel.restyle()
        assertFalse(viewModel.state.value.avatarRequested)

        // changed → enabled; the result screen asks the board for the avatar again
        viewModel.toggleStyle(StyleOption.TOP_UNTUCKED)
        assertTrue(viewModel.state.value.canRestyle)
        viewModel.restyle()
        assertTrue(viewModel.state.value.avatarRequested)
        vtonApi.result = VtonResult("https://img/b.png", remainingThisWeek = 18)
        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        assertEquals("TOP_UNTUCKED,SLEEVES_ROLLED", styleField(vtonApi.avatarCalls.last().second))
        assertEquals(18, viewModel.state.value.avatarRemainingThisWeek)
        assertFalse(viewModel.state.value.canRestyle)

        // changed back to an option set that does not match the latest result → enabled again
        viewModel.toggleStyle(StyleOption.TOP_UNTUCKED)
        assertTrue(viewModel.state.value.canRestyle)
    }

    @Test
    fun `restyle is disabled when no fitting of the result's mode is left`() {
        avatarApi.avatar = sampleAvatar
        viewModel.start()
        pickAll(shirt, slacks)
        vtonApi.result = VtonResult("https://img/a.png", remainingThisWeek = 0)
        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        viewModel.toggleStyle(StyleOption.PANTS_CUFFED)
        assertFalse(viewModel.state.value.canRestyle)
    }

    @Test
    fun `without options no styleOptions field is sent`() {
        avatarApi.avatar = sampleAvatar
        viewModel.start()
        pickAll(shirt, slacks)
        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        val (_, parts, _) = vtonApi.avatarCalls.single()
        assertNull(styleField(parts))
        assertEquals(listOf("shirt", "slacks"), parts.map(::text))
        assertEquals(WearStyle(), viewModel.state.value.resultStyle)
    }

    @Test
    fun `own photo fitting sends the options too and restyle asks for the photo again`() {
        viewModel.start()
        pickAll(shirt, slacks)
        viewModel.toggleStyle(StyleOption.PANTS_LONG)
        val jpeg = "image/jpeg".toMediaType()
        viewModel.onPersonPhoto {
            OutfitParts(
                person = MultipartBody.Part.createFormData("personImage", "p.jpg", byteArrayOf(1).toRequestBody(jpeg)),
                boardPng = byteArrayOf(9)
            )
        }
        assertEquals(TryOnMode.PHOTO, viewModel.state.value.resultMode)
        assertEquals("PANTS_LONG", styleField(vtonApi.outfitCalls.single().second))

        viewModel.toggleStyle(StyleOption.PANTS_CUFFED)
        viewModel.restyle()
        assertTrue(viewModel.state.value.showPhotoSource)
    }

    @Test
    fun `chip labels follow the ui spec`() {
        assertEquals(listOf("넣어 입기", "빼 입기"), StyleOption.of(StyleGroup.TOP).map { it.label })
        assertEquals(listOf("걷기", "내리기"), StyleOption.of(StyleGroup.SLEEVES).map { it.label })
        assertEquals(listOf("단 접기", "그대로"), StyleOption.of(StyleGroup.PANTS).map { it.label })
        assertEquals(listOf("상의", "소매", "바지"), StyleGroup.entries.map { it.label })
        assertEquals("입는 방식", OutfitTryOnCopy.STYLE_TITLE)
        assertEquals("이 스타일로 다시 입혀보기", OutfitTryOnCopy.RESTYLE)
    }
}
