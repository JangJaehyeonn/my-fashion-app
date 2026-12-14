package com.fashionapp.ui.outfittryon

import com.fashionapp.data.image.PhotoChoices
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.repository.CandidateGarment
import com.fashionapp.data.repository.CandidateOrigin
import com.fashionapp.data.repository.OutfitTryOnStart
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertArrayEquals
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.ui.avatar.FakeAvatarApi
import com.fashionapp.ui.avatar.sampleAvatar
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

    private val avatarApi = FakeAvatarApi()
    private val avatarRepository = AvatarRepository(avatarApi)

    private val entry by lazy { OutfitTryOnEntryViewModel(vtonRepository, handoff, avatarRepository) }

    private val viewModel by lazy {
        OutfitTryOnViewModel(
            vtonRepository = vtonRepository,
            clothesRepository = ClothesRepository(clothesApi),
            authRepository = AuthRepository(authApi, FakeTokenStore()),
            handoff = handoff,
            uploadParts = VtonUploadParts(object : UploadImageCompressor {
                override suspend fun compress(open: () -> InputStream?): ByteArray = ByteArray(0)
            }),
            avatarRepository = avatarRepository,
            photoCompressor = cleaner
        )
    }

    /** FR-49 candidate cleanup: returns [cleaned] (or fails), and can hold the result until [release]. */
    private val cleaner = FakeCleaner()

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
        assertEquals("이번 주 내 사진 입어보기 3 / 3회 남음", entry.weeklyLine())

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
        assertEquals("이번 주 내 사진 입어보기 2 / 3회 남음", entry.weeklyLine())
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
        assertEquals("2벌 입혀보기", OutfitTryOnCopy.startLabel(state.selection.count))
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

    // ---- FR-47 아바타로 입어보기 ----

    @Test
    fun `with an avatar the outfit tab look goes to the result without a photo step`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        vtonApi.quota = 3
        vtonApi.avatarQuota = 20
        entry.refresh()
        assertEquals("이번 주 아바타 입혀보기 20 / 20회 남음", entry.weeklyLine())

        entry.open(listOf(coat, shirt, slacks, sneakers), Situation.WORK)
        viewModel.start()

        // no photo source sheet and no choice: the screen is asked to draw the board for the avatar
        val asked = viewModel.state.value
        assertTrue(asked.avatarRequested)
        assertFalse(asked.showPhotoSource)
        assertFalse(asked.showAvatarChoice)
        assertEquals(TryOnMode.AVATAR, asked.activeMode)
        assertEquals("이번 주 아바타 입혀보기 20 / 20회 남음", asked.weeklyLine)

        vtonApi.result = VtonResult("https://img/avatar.png", remainingThisWeek = 19)
        viewModel.tryOnWithAvatar { byteArrayOf(7, 7) }

        val done = viewModel.state.value
        assertFalse(done.avatarRequested)
        assertEquals(OutfitTryOnStep.RESULT, done.step)
        assertEquals(TryOnMode.AVATAR, done.resultMode)
        assertEquals("https://img/avatar.png", done.result?.resultImageUrl)
        // only the avatar count changed
        assertEquals(19, done.avatarRemainingThisWeek)
        assertEquals(3, done.remainingThisWeek)
        assertEquals("다시 만들기 · 19회", OutfitTryOnCopy.retryLabel(done.remainingFor(done.resultMode!!)))
        assertTrue(vtonApi.outfitCalls.isEmpty())

        val (board, ids, useAvatar) = vtonApi.avatarCalls.single()
        assertTrue(disposition(board).contains("filename=\"outfit_board.png\""))
        assertEquals(listOf("coat", "shirt", "slacks", "sneakers"), ids.map(::text))
        assertEquals("true", Buffer().also { useAvatar.writeTo(it) }.readUtf8())
    }

    @Test
    fun `with an avatar the result offers the own photo as a second choice`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        vtonApi.quota = 3
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()
        viewModel.tryOnWithAvatar { byteArrayOf(1) }
        assertEquals(TryOnMode.AVATAR, viewModel.state.value.resultMode)

        // '내 사진으로 입어보기' → the FR-45 photo flow
        viewModel.requestPhoto()
        assertTrue(viewModel.state.value.showPhotoSource)
        viewModel.chooseGallery()
        viewModel.onLaunchHandled()
        viewModel.onPersonPhoto { parts() }

        assertEquals(1, vtonApi.outfitCalls.size)
        assertEquals(TryOnMode.PHOTO, viewModel.state.value.resultMode)
    }

    @Test
    fun `without an avatar trying on asks whether to make one or use an own photo`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        entry.open(listOf(shirt, slacks), null)
        viewModel.start()

        val asked = viewModel.state.value
        assertEquals(false, asked.hasAvatar)
        assertTrue(asked.showAvatarChoice)
        assertFalse(asked.avatarRequested)
        assertFalse(asked.showPhotoSource)

        // '내 사진으로' → photo source sheet
        viewModel.requestPhoto()
        assertFalse(viewModel.state.value.showAvatarChoice)
        assertTrue(viewModel.state.value.showPhotoSource)
        viewModel.dismissPhotoSource()

        // '아바타 만들기' → builder; when it comes back the fitting starts on the new avatar
        viewModel.requestTryOn()
        assertTrue(viewModel.state.value.showAvatarChoice)
        viewModel.chooseMakeAvatar()
        assertFalse(viewModel.state.value.showAvatarChoice)
        avatarApi.avatar = sampleAvatar
        viewModel.onAvatarCreated()

        assertEquals(true, viewModel.state.value.hasAvatar)
        assertTrue(viewModel.state.value.avatarRequested)
    }

    @Test
    fun `picking from the closet with an avatar starts the avatar fitting from the start button`() {
        avatarApi.avatar = sampleAvatar
        viewModel.start()
        assertFalse(viewModel.state.value.avatarRequested)

        viewModel.openSlot(ClothesCategory.TOP)
        viewModel.pick(shirt)
        viewModel.requestTryOn()
        assertTrue(viewModel.state.value.avatarRequested)

        // without consent the avatar fitting waits for the dialog like the photo one
        viewModel.tryOnWithAvatar { byteArrayOf(1) }
        assertTrue(viewModel.state.value.showConsent)
        assertTrue(vtonApi.avatarCalls.isEmpty())
        viewModel.agreeAndContinue()
        assertEquals(1, vtonApi.avatarCalls.size)
        assertEquals(OutfitTryOnStep.RESULT, viewModel.state.value.step)
    }

    @Test
    fun `avatar weekly limit blocks only the avatar, the photo count stays`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        vtonApi.quota = 3
        vtonApi.avatarQuota = 5
        entry.open(listOf(shirt), null)
        viewModel.start()
        vtonApi.error = httpError(429, "VTON_WEEKLY_LIMIT", FittingCopy.MSG_WEEKLY_LIMIT)

        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        val state = viewModel.state.value
        assertEquals(0, state.avatarRemainingThisWeek)
        assertEquals(3, state.remainingThisWeek)
        assertFalse(state.canStart)
        viewModel.clearMessage()
        viewModel.requestTryOn()
        assertFalse(viewModel.state.value.avatarRequested)
        assertEquals(FittingCopy.MSG_WEEKLY_LIMIT, viewModel.state.value.message)
    }

    @Test
    fun `an avatar removed elsewhere falls back to the choice sheet`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        entry.open(listOf(shirt), null)
        viewModel.start()
        vtonApi.error = httpError(404, "AVATAR_NOT_FOUND", "아직 내 아바타가 없어요.")

        viewModel.tryOnWithAvatar { byteArrayOf(1) }

        assertEquals(false, viewModel.state.value.hasAvatar)
        assertTrue(viewModel.state.value.showAvatarChoice)
    }

    @Test
    fun `avatar result texts and the mirror selfie hint follow the ui spec`() {
        assertEquals("누구에게 입혀 볼까요?", OutfitTryOnCopy.CHOICE_TITLE)
        assertEquals("Wearon은 내 체형을 닮은 아바타에 입혀 봐요. 한 번 만들어 두면 계속 써요.", OutfitTryOnCopy.CHOICE_BODY)
        assertEquals("아바타에 입혀 본 모습이에요. 실제 핏·색과 다를 수 있어요.", OutfitTryOnCopy.AVATAR_RESULT_NOTICE)
        assertEquals("거울 셀카도 돼요. 몸 전체가 나오게 찍어 주세요.", OutfitTryOnCopy.PHOTO_SOURCE_HINT)
        assertEquals("내 사진으로 입어보기", OutfitTryOnCopy.RESULT_OWN_PHOTO)
    }

    @Test
    fun `avatar fitting buttons say 입혀보기 while own photo fitting keeps 입어보기`() {
        assertEquals("아바타에 입혀보기", OutfitTryOnCopy.ENTRY_BUTTON)
        assertEquals("옷장에서 골라 입혀보기", OutfitTryOnCopy.PICK_FROM_CLOSET)
        assertEquals("입혀볼 옷 고르기", OutfitTryOnCopy.PICK_TITLE)
        assertEquals("4벌 입혀보기", OutfitTryOnCopy.startLabel(4))
        assertEquals("이번 주 아바타 입혀보기 7 / 20회 남음", OutfitTryOnCopy.avatarWeeklyLine(7))
        assertEquals("이번 주 내 사진 입어보기 1 / 3회 남음", OutfitTryOnCopy.weeklyLine(1))
    }

    @Test
    fun `outfit tab weekly line depends on whether an avatar exists`() {
        vtonApi.quota = 2
        vtonApi.avatarQuota = 18

        entry.refresh()
        assertEquals("이번 주 내 사진 입어보기 2 / 3회 남음", entry.weeklyLine())

        avatarApi.avatar = sampleAvatar
        entry.refresh()
        assertEquals("이번 주 아바타 입혀보기 18 / 20회 남음", entry.weeklyLine())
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

    // ---- FR-49 살까 말까 옷 섞어 입혀보기 ----

    private val candidatePhoto = "candidate-original".toByteArray()

    private fun candidate(origin: CandidateOrigin, category: ClothesCategory = ClothesCategory.OUTER) =
        CandidateGarment(candidatePhoto, category, "울 코트", origin)

    private fun partNamed(parts: List<MultipartBody.Part>, name: String): MultipartBody.Part? =
        parts.firstOrNull { disposition(it).contains("name=\"$name\"") }

    @Test
    fun `purchase check candidate fills its slot with a badge and the combo fills the rest`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        cleaner.hold()
        // the combo has an outer too: the candidate's slot wins
        handoff.put(OutfitTryOnStart(listOf(coat, shirt, slacks), null, candidate(CandidateOrigin.PURCHASE_CHECK)))
        viewModel.start()

        val opened = viewModel.state.value
        assertEquals("이 옷이랑 같이 입혀보기", opened.title)
        assertEquals("고민 중인 옷에 내 옷을 맞춰 봐요", opened.subtitle)
        assertTrue(opened.prefilledFromCombo)
        assertEquals(listOf("shirt", "slacks"), opened.selection.ids)
        assertTrue(opened.selection.isCandidateSlot(ClothesCategory.OUTER))
        assertEquals(3, opened.selection.count)
        // '사진 다듬는 중': nothing starts by itself and the button waits for the photo
        assertTrue(opened.isCleaningCandidate)
        assertFalse(opened.canStart)
        assertFalse(opened.avatarRequested)
        viewModel.requestTryOn()
        assertFalse(viewModel.state.value.avatarRequested)

        cleaner.release()
        val ready = viewModel.state.value
        assertFalse(ready.isCleaningCandidate)
        assertTrue(ready.canStart)
        assertEquals("3벌 입혀보기", OutfitTryOnCopy.startLabel(ready.selection.count))
        assertArrayEquals(candidatePhoto, cleaner.inputs.single())

        // the candidate slot cannot be changed from the closet; the others can
        viewModel.pick(coat)
        viewModel.openSlot(ClothesCategory.TOP)
        viewModel.pick(tee)
        assertEquals(listOf("tee", "slacks"), viewModel.state.value.selection.ids)
        assertTrue(viewModel.state.value.selection.isCandidateSlot(ClothesCategory.OUTER))

        viewModel.requestTryOn()
        assertTrue(viewModel.state.value.avatarRequested)
        viewModel.tryOnWithAvatar { byteArrayOf(7) }

        val (_, parts, _) = vtonApi.avatarCalls.single()
        assertEquals(listOf("tee", "slacks"), parts.filter { disposition(it).contains("name=\"clothesIds\"") }.map(::text))
        val extra = partNamed(parts, "extraGarment")!!
        assertTrue(disposition(extra).contains("filename=\"candidate.png\""))
        assertEquals("image/png", extra.body.contentType().toString())
        assertEquals("OUTER", text(partNamed(parts, "extraCategory")!!))

        // result chips: the candidate first (outer slot) with its key, and '살래요' is offered
        val done = viewModel.state.value
        assertEquals(listOf("울 코트", "tee", "slacks"), done.resultPieces.map { it.name })
        assertEquals(OutfitSelection.CANDIDATE_KEY, done.resultPieces.first().key)
        assertTrue(done.showBuyLink)
        assertEquals("이 코디가 마음에 들면 → 살래요", OutfitTryOnCopy.BUY_LINK)
    }

    @Test
    fun `removing the candidate leaves my pieces only`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        handoff.put(OutfitTryOnStart(listOf(shirt, slacks), null, candidate(CandidateOrigin.PURCHASE_CHECK)))
        viewModel.start()

        viewModel.removeSlot(ClothesCategory.OUTER)
        val state = viewModel.state.value
        assertNull(state.selection.candidate)
        assertEquals(2, state.selection.count)
        assertNull(state.selection.extra)

        viewModel.tryOnWithAvatar { byteArrayOf(7) }
        val (_, parts, _) = vtonApi.avatarCalls.single()
        assertNull(partNamed(parts, "extraGarment"))
        assertNull(partNamed(parts, "extraCategory"))
    }

    @Test
    fun `cleanup failure sends the original photo`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        avatarApi.avatar = sampleAvatar
        cleaner.fail = true
        handoff.put(OutfitTryOnStart(listOf(shirt), null, candidate(CandidateOrigin.PURCHASE_CHECK)))
        viewModel.start()
        assertTrue(viewModel.state.value.canStart)

        viewModel.tryOnWithAvatar { byteArrayOf(7) }
        val extra = partNamed(vtonApi.avatarCalls.single().second, "extraGarment")!!
        assertTrue(disposition(extra).contains("filename=\"candidate.jpg\""))
        assertArrayEquals(candidatePhoto, Buffer().also { extra.body.writeTo(it) }.readByteArray())
    }

    @Test
    fun `fitting screen candidate opens with only its slot filled and can be sent alone on a photo`() {
        authApi.consentAt = "2026-12-10T10:00:00"
        handoff.put(OutfitTryOnStart(emptyList(), null, candidate(CandidateOrigin.FITTING, ClothesCategory.TOP)))
        viewModel.start()

        val opened = viewModel.state.value
        assertEquals("이 옷이랑 같이 입혀보기", opened.title)
        assertFalse(opened.prefilledFromCombo)
        assertTrue(opened.selection.ids.isEmpty())
        assertEquals(1, opened.selection.count)
        assertTrue(opened.canStart)
        assertFalse(opened.avatarRequested)
        // no avatar: "누구에게 입혀 볼까요?"
        viewModel.requestTryOn()
        assertTrue(viewModel.state.value.showAvatarChoice)

        viewModel.onPersonPhoto { parts() }
        val (_, sent) = vtonApi.outfitCalls.single()
        assertNull(partNamed(sent, "clothesIds"))
        assertEquals("TOP", text(partNamed(sent, "extraCategory")!!))
        assertFalse(viewModel.state.value.showBuyLink)
    }

    @Test
    fun `without a candidate the titles stay the FR-45 ones`() {
        viewModel.start()
        assertEquals(OutfitTryOnCopy.PICK_TITLE, viewModel.state.value.title)
        assertFalse(viewModel.state.value.showBuyLink)
        assertTrue(viewModel.state.value.selection.isReady)
    }
}

/** FR-49: on-device cleanup double. [hold] keeps the result until [release]; [fail] makes cleanup throw. */
internal class FakeCleaner : UploadImageCompressor {
    var fail = false
    val inputs = mutableListOf<ByteArray>()
    private var gate: CompletableDeferred<Unit>? = null

    fun hold() {
        gate = CompletableDeferred()
    }

    fun release() {
        gate?.complete(Unit)
    }

    override suspend fun compress(open: () -> InputStream?): ByteArray = open()?.use { it.readBytes() } ?: ByteArray(0)

    override suspend fun prepareChoices(open: () -> InputStream?): PhotoChoices {
        gate?.await()
        val original = open()?.use { it.readBytes() } ?: error("no stream")
        inputs += original
        if (fail) error("decode failed")
        return PhotoChoices(original, UploadPhoto(byteArrayOf(0x50, 0x4E), UploadPhoto.MIME_PNG), backgroundFailed = false)
    }
}
