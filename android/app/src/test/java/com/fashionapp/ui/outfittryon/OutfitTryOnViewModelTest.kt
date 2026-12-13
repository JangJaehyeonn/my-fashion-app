package com.fashionapp.ui.outfittryon

import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.ui.closet.ReviewFakeClothesApi
import com.fashionapp.ui.fitting.ConsentAuthApi
import com.fashionapp.ui.fitting.FakeVtonApi
import com.fashionapp.ui.fitting.FittingCopy
import com.fashionapp.ui.home.OutfitShareContent
import com.fashionapp.ui.home.OutfitShareFormatter
import com.fashionapp.ui.signup.FakeTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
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
import java.io.InputStream

/**
 * FR-45 '코디 통째로 입어보기': the look from the outfit tab → photo → result, with the weekly count following the
 * server, plus picking from the closet, consent and the weekly limit.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OutfitTryOnViewModelTest {

    private val vtonApi = FakeVtonApi()
    private val authApi = ConsentAuthApi()
    private val clothesApi = ReviewFakeClothesApi()
    private val handoff = OutfitTryOnHandoff()
    private val vtonRepository = VtonRepository(vtonApi)

    private val coat = piece("coat", ClothesCategory.OUTER)
    private val shirt = piece("shirt", ClothesCategory.TOP)
    private val tee = piece("tee", ClothesCategory.TOP)
    private val slacks = piece("slacks", ClothesCategory.BOTTOM)
    private val sneakers = piece("sneakers", ClothesCategory.SHOES)
    private val bag = piece("bag", ClothesCategory.ETC)

    private val entry by lazy { OutfitTryOnEntryViewModel(vtonRepository, handoff) }

    private val viewModel by lazy {
        OutfitTryOnViewModel(
            vtonRepository = vtonRepository,
            clothesRepository = ClothesRepository(clothesApi),
            authRepository = AuthRepository(authApi, FakeTokenStore()),
            handoff = handoff,
            uploadParts = VtonUploadParts(object : UploadImageCompressor {
                override suspend fun compress(open: () -> InputStream?): ByteArray = ByteArray(0)
            })
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        clothesApi.clothes = listOf(coat, shirt, tee, slacks, sneakers, bag)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun piece(id: String, category: ClothesCategory) =
        Clothes(id = id, imageUrl = "/api/images/$id.jpg", category = category, color = "블랙", name = id, createdAt = null)

    private fun parts(): OutfitParts {
        val jpeg = "image/jpeg".toMediaType()
        return OutfitParts(
            person = MultipartBody.Part.createFormData("personImage", "p.jpg", byteArrayOf(1).toRequestBody(jpeg)),
            boardPng = byteArrayOf(9, 9)
        )
    }

    private fun text(part: MultipartBody.Part): String = Buffer().also { part.body.writeTo(it) }.readUtf8()

    private fun disposition(part: MultipartBody.Part): String = part.headers?.get("Content-Disposition").orEmpty()

    private fun httpError(status: Int, code: String, message: String): HttpException {
        val body = """{"success":false,"message":"$message","code":"$code"}"""
            .toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(status, body))
    }

    @Test
    fun `outfit tab look goes to a photo and a result, and the weekly count follows`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        vtonApi.quota = 3
        entry.refresh()
        assertEquals("이번 주 입어보기 3 / 3회 남음", entry.weeklyLine())

        // '이 코디 입어보기' on a look with a bag: the bag is left out
        entry.open(listOf(coat, shirt, slacks, sneakers, bag), Situation.WORK)
        viewModel.start()
        val picked = viewModel.state.value
        assertEquals(listOf("coat", "shirt", "slacks", "sneakers"), picked.selection.ids)
        assertEquals(Situation.WORK, picked.situation)
        assertEquals(3, picked.remainingThisWeek)
        assertTrue(picked.canStart)

        // '4벌 입어보기' → photo source sheet → camera
        viewModel.requestPhoto()
        assertTrue(viewModel.state.value.showPhotoSource)
        viewModel.onCameraChosen(permissionGranted = true)
        assertEquals(OutfitTryOnStep.CAMERA, viewModel.state.value.step)

        // the 3-second shot comes back: board + ids are sent, the result shows with the new count
        vtonApi.result = VtonResult("https://img/outfit.png", remainingThisWeek = 2)
        viewModel.onPersonPhoto { parts() }

        val done = viewModel.state.value
        assertEquals(OutfitTryOnStep.RESULT, done.step)
        assertEquals("https://img/outfit.png", done.result?.resultImageUrl)
        assertEquals(2, done.remainingThisWeek)
        assertEquals(listOf("coat", "shirt", "slacks", "sneakers"), done.resultPieces.map { it.name })
        assertFalse(done.isProcessing)
        assertEquals("다시 만들기 · 2회", OutfitTryOnCopy.retryLabel(done.remainingThisWeek))

        val (board, ids) = vtonApi.outfitCalls.single()
        assertTrue(disposition(board).contains("name=\"garmentImage\""))
        assertTrue(disposition(board).contains("filename=\"outfit_board.png\""))
        assertEquals("image/png", board.body.contentType().toString())
        assertEquals(listOf("coat", "shirt", "slacks", "sneakers"), ids.map(::text))
        assertTrue(ids.all { disposition(it).contains("name=\"clothesIds\"") })

        // back on the outfit tab the line is refreshed from the server
        vtonApi.quota = 2
        entry.refresh()
        assertEquals("이번 주 입어보기 2 / 3회 남음", entry.weeklyLine())
    }

    @Test
    fun `picking from the closet fills one piece per kind and enables the start button`() {
        viewModel.start()
        assertTrue(viewModel.state.value.selection.isEmpty)
        assertFalse(viewModel.state.value.canStart)

        viewModel.openSlot(ClothesCategory.TOP)
        assertEquals(ClothesCategory.TOP, viewModel.state.value.pickingSlot)
        assertEquals(listOf("shirt", "tee"), viewModel.state.value.choices(ClothesCategory.TOP).map { it.id })

        viewModel.pick(shirt)
        viewModel.openSlot(ClothesCategory.TOP)
        viewModel.pick(tee)
        viewModel.openSlot(ClothesCategory.BOTTOM)
        viewModel.pick(slacks)

        val state = viewModel.state.value
        assertNull(state.pickingSlot)
        assertEquals(listOf("tee", "slacks"), state.selection.ids)
        assertEquals("2벌 입어보기", OutfitTryOnCopy.startLabel(state.selection.count))
        assertTrue(state.canStart)

        viewModel.removeSlot(ClothesCategory.BOTTOM)
        assertEquals(listOf("tee"), viewModel.state.value.selection.ids)
    }

    @Test
    fun `without consent the photo waits for the dialog and is sent after agreeing`() {
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()

        viewModel.onPersonPhoto { parts() }
        assertTrue(viewModel.state.value.showConsent)
        assertTrue(vtonApi.outfitCalls.isEmpty())

        viewModel.agreeAndContinue()

        assertEquals(1, authApi.grants)
        assertFalse(viewModel.state.value.showConsent)
        assertEquals(1, vtonApi.outfitCalls.size)
        assertEquals(OutfitTryOnStep.RESULT, viewModel.state.value.step)
    }

    @Test
    fun `weekly limit from the server sets 0 left and blocks the next try`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()
        vtonApi.error = httpError(429, "VTON_WEEKLY_LIMIT", FittingCopy.MSG_WEEKLY_LIMIT)

        viewModel.onPersonPhoto { parts() }

        assertEquals(0, viewModel.state.value.remainingThisWeek)
        assertEquals(FittingCopy.MSG_WEEKLY_LIMIT, viewModel.state.value.message)
        assertFalse(viewModel.state.value.canStart)

        viewModel.clearMessage()
        viewModel.requestPhoto()
        assertFalse(viewModel.state.value.showPhotoSource)
        assertEquals(FittingCopy.MSG_WEEKLY_LIMIT, viewModel.state.value.message)
    }

    @Test
    fun `revoked consent on the server asks again, an invalid outfit shows the server message`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()

        vtonApi.error = httpError(403, "VTON_CONSENT_REQUIRED", "가상 피팅을 쓰려면 사진 전송에 동의해 주세요.")
        viewModel.onPersonPhoto { parts() }
        assertTrue(viewModel.state.value.showConsent)
        assertEquals(false, viewModel.state.value.hasConsent)

        // agreeing again resends the same photo
        vtonApi.error = httpError(400, "VTON_OUTFIT_INVALID", "아우터·상의·하의·신발 중 종류마다 1벌씩, 최대 4벌까지 입어볼 수 있어요.")
        viewModel.agreeAndContinue()
        assertEquals(2, vtonApi.outfitCalls.size)
        assertEquals(

            "아우터·상의·하의·신발 중 종류마다 1벌씩, 최대 4벌까지 입어볼 수 있어요.",
            viewModel.state.value.message
        )
        assertEquals(OutfitTryOnStep.PICK, viewModel.state.value.step)
    }

    @Test
    fun `no camera permission explains and leaves the camera, closing the camera returns to the result`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        entry.open(listOf(shirt), null)
        viewModel.start()
        viewModel.onCameraChosen(permissionGranted = true)

        viewModel.onCameraDenied()
        assertEquals(OutfitTryOnStep.PICK, viewModel.state.value.step)
        assertEquals(OutfitTryOnCopy.MSG_CAMERA_DENIED, viewModel.state.value.message)
        assertEquals(PhotoLaunch.GALLERY, viewModel.state.value.pendingLaunch)
        viewModel.onLaunchHandled()

        viewModel.onPersonPhoto { parts() }
        assertEquals(OutfitTryOnStep.RESULT, viewModel.state.value.step)
        // '다시 만들기' → camera → close: back to the result
        viewModel.requestPhoto()
        viewModel.onCameraChosen(permissionGranted = true)
        viewModel.closeCamera()
        assertEquals(OutfitTryOnStep.RESULT, viewModel.state.value.step)
    }

    @Test
    fun `camera without permission closes the sheet, asks once, and opens the camera when allowed`() {
        entry.open(listOf(coat, shirt, slacks, sneakers), null)
        viewModel.start()
        viewModel.requestPhoto()
        assertTrue(viewModel.state.value.showPhotoSource)

        // issue #152: tapping '카메라로 찍기' must lead to the permission request, not nothing
        viewModel.onCameraChosen(permissionGranted = false)
        val asking = viewModel.state.value
        assertFalse(asking.showPhotoSource)
        assertEquals(PhotoLaunch.CAMERA_PERMISSION, asking.pendingLaunch)
        assertEquals(OutfitTryOnStep.PICK, asking.step)

        // the screen launched the system dialog once; the request is consumed
        viewModel.onLaunchHandled()
        assertNull(viewModel.state.value.pendingLaunch)

        viewModel.onCameraPermissionResult(granted = true)
        val camera = viewModel.state.value
        assertEquals(OutfitTryOnStep.CAMERA, camera.step)
        assertNull(camera.pendingLaunch)
        assertNull(camera.message)

        // closing the camera goes back to picking
        viewModel.closeCamera()
        assertEquals(OutfitTryOnStep.PICK, viewModel.state.value.step)
    }

    @Test
    fun `denied camera permission explains and goes to the gallery`() {
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()
        viewModel.requestPhoto()

        viewModel.onCameraChosen(permissionGranted = false)
        viewModel.onLaunchHandled()
        viewModel.onCameraPermissionResult(granted = false)

        val denied = viewModel.state.value
        assertEquals(OutfitTryOnStep.PICK, denied.step)
        assertEquals(OutfitTryOnCopy.MSG_CAMERA_DENIED, denied.message)
        assertEquals(PhotoLaunch.GALLERY, denied.pendingLaunch)
    }

    @Test
    fun `gallery choice closes the sheet and asks the screen to open the picker`() {
        entry.open(listOf(shirt), null)
        viewModel.start()
        viewModel.requestPhoto()

        viewModel.chooseGallery()

        assertFalse(viewModel.state.value.showPhotoSource)
        assertEquals(PhotoLaunch.GALLERY, viewModel.state.value.pendingLaunch)
        viewModel.onLaunchHandled()
        assertNull(viewModel.state.value.pendingLaunch)
    }

    @Test
    fun `handed-over pieces show the closet's current photo after a photo cleanup`() {
        // the look was built before '사진 다듬기' replaced the shirt's photo
        val oldShirt = shirt.copy(imageUrl = "/api/images/shirt-original.jpg")
        clothesApi.clothes = listOf(shirt.copy(imageUrl = "/api/images/shirt-cleaned.png"), slacks)
        entry.open(listOf(oldShirt, slacks), null)

        viewModel.start()

        val selection = viewModel.state.value.selection
        assertEquals("/api/images/shirt-cleaned.png", selection[ClothesCategory.TOP]?.imageUrl)
        assertEquals(listOf("/api/images/shirt-cleaned.png", slacks.imageUrl), selection.collagePieces().map { it.image })
        assertEquals(listOf("shirt", "slacks"), selection.ids)
    }

    @Test
    fun `result buttons stack when a label does not fit half the row`() {
        // 360px row, 10px gap → 175px per button
        assertTrue(ResultButtonLayout.fitsSideBySide(labelWidthPx = 140, rowWidthPx = 360, gapPx = 10, paddingPx = 32))
        assertFalse(ResultButtonLayout.fitsSideBySide(labelWidthPx = 150, rowWidthPx = 360, gapPx = 10, paddingPx = 32))
    }

    @Test
    fun `share card variant puts the result image in place of the collage`() {
        val pieces = OutfitSelection.of(listOf(shirt, slacks)).collagePieces()

        val fromLook = OutfitShareFormatter.tryOn(pieces, "https://img/outfit.png", Situation.DATE)
        val fromCloset = OutfitShareFormatter.tryOn(pieces, "https://img/outfit.png", null)

        assertEquals("데이트 코디", fromLook.title)
        assertEquals("입어본 코디", fromCloset.title)
        assertEquals("https://img/outfit.png", fromLook.photo)
        assertEquals("shirt · slacks", fromLook.namesText)
        assertEquals(listOf("내 옷장에서 고른", "데이트 코디", "shirt · slacks", "WEARON"), fromLook.printedTexts())
        assertNull((OutfitShareFormatter.situation(
            com.fashionapp.ui.home.LookCard(listOf(shirt), "", ""), Situation.DATE
        ) as OutfitShareContent.Situation).photo)
    }
}
