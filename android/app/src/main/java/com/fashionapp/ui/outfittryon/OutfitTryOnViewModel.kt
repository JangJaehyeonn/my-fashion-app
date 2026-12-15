package com.fashionapp.ui.outfittryon

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.api.serverMessage
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.data.repository.CandidateGarment
import com.fashionapp.data.repository.CandidateOrigin
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.fitting.FittingCopy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MultipartBody
import javax.inject.Inject

/** Which part of the flow is on screen. Generation in progress shows the loading view over [PICK] or [RESULT]. */
enum class OutfitTryOnStep { PICK, CAMERA, RESULT }

/** One-shot system screen the try-on screen opens after the photo source sheet has closed. */
enum class PhotoLaunch { CAMERA_PERMISSION, GALLERY }

/** The multipart pieces of one outfit fitting: the person photo and the outfit board PNG. */
class OutfitParts(val person: MultipartBody.Part, val boardPng: ByteArray)

/** FR-47: who wears the outfit — the user's avatar (default when there is one) or the user's own photo. */
enum class TryOnMode { AVATAR, PHOTO }

/** A fitting waiting to be sent (after consent, or resent after re-consent). */
private sealed interface PendingFitting {
    val mode: TryOnMode

    class Photo(val buildParts: suspend () -> OutfitParts) : PendingFitting {
        override val mode = TryOnMode.PHOTO
    }

    class Avatar(val buildBoard: suspend () -> ByteArray) : PendingFitting {
        override val mode = TryOnMode.AVATAR
    }
}

data class OutfitTryOnState(
    val step: OutfitTryOnStep = OutfitTryOnStep.PICK,
    val selection: OutfitSelection = OutfitSelection(),
    /** The recommended look's situation (share card title); null when picked from the closet. */
    val situation: Situation? = null,
    val closet: List<Clothes> = emptyList(),
    val closetFailed: Boolean = false,
    /** The slot whose picker sheet is open. */
    val pickingSlot: ClothesCategory? = null,
    /** "카메라로 찍기" / "갤러리에서 고르기" sheet. */
    val showPhotoSource: Boolean = false,
    /** Permission request or photo picker waiting to be launched by the screen; cleared by [OutfitTryOnViewModel.onLaunchHandled]. */
    val pendingLaunch: PhotoLaunch? = null,
    val remainingThisWeek: Int? = null,
    val hasConsent: Boolean? = null,
    val showConsent: Boolean = false,
    val isSavingConsent: Boolean = false,
    val isProcessing: Boolean = false,
    val result: VtonResult? = null,
    /** The pieces that were sent with [result] ("입힌 옷" chips, share card). */
    val resultPieces: List<CollagePiece> = emptyList(),
    val message: String? = null,
    /** FR-47: whether the user has a chosen avatar (null = not known yet). */
    val hasAvatar: Boolean? = null,
    val avatarRemainingThisWeek: Int? = null,
    /** "누구에게 입혀 볼까요?" sheet (no avatar yet). */
    val showAvatarChoice: Boolean = false,
    /** The screen should draw the outfit board and call [OutfitTryOnViewModel.tryOnWithAvatar]. */
    val avatarRequested: Boolean = false,
    /** How [result] was made. */
    val resultMode: TryOnMode? = null,
    /** FR-49: where the candidate piece came from; null when trying on closet pieces only. */
    val candidateOrigin: CandidateOrigin? = null,
    /** FR-49: the other slots were filled with the purchase check's representative combo. */
    val prefilledFromCombo: Boolean = false,
    /** FR-50: '입는 방식' chosen now (picking and result screens share it). */
    val style: WearStyle = WearStyle(),
    /** FR-50: the options [result] was made with. */
    val resultStyle: WearStyle? = null,
    /** FR-51: '말로 정하기' input (kept in memory only; sent to /styles/intent, never with a fitting). */
    val styleText: String = "",
    /** FR-51: waiting for /styles/intent. */
    val isResolvingStyle: Boolean = false,
    /** FR-51: the faint line under the input ("이해하지 못했어요…" or the failure line); null hides it. */
    val styleTextNotice: String? = null
) {
    /** FR-51 "적용": something typed, not waiting, not fitting. */
    val canApplyStyleText: Boolean
        get() = styleText.isNotBlank() && !isResolvingStyle && !isProcessing

    /** With an avatar, trying on goes to the avatar; otherwise to the user's photo. */
    val activeMode: TryOnMode get() = if (hasAvatar == true) TryOnMode.AVATAR else TryOnMode.PHOTO

    /** Fittings left this week for [mode] (each mode has its own count). */
    fun remainingFor(mode: TryOnMode): Int? =
        if (mode == TryOnMode.AVATAR) avatarRemainingThisWeek else remainingThisWeek

    /** FR-49: the candidate photo is being cleaned ("사진 다듬는 중"); fitting waits for it. */
    val isCleaningCandidate: Boolean get() = !selection.isReady

    val canStart: Boolean
        get() = selection.isReady && OutfitTryOnCopy.canStart(selection.count, isProcessing, remainingFor(activeMode))

    /** FR-49: "이 옷이랑 같이 입혀보기" with a candidate, otherwise "입혀볼 옷 고르기". */
    val title: String get() = if (candidateOrigin != null) OutfitTryOnCopy.CANDIDATE_TITLE else OutfitTryOnCopy.PICK_TITLE
    val subtitle: String
        get() = if (candidateOrigin != null) OutfitTryOnCopy.CANDIDATE_SUBTITLE else OutfitTryOnCopy.PICK_SUBTITLE

    /** FR-49: "이 코디가 마음에 들면 → 살래요" under a result that came from the purchase check. */
    val showBuyLink: Boolean get() = candidateOrigin == CandidateOrigin.PURCHASE_CHECK

    /** The weekly line under the start button, for the mode the button uses. */
    val weeklyLine: String?
        get() = when (activeMode) {
            TryOnMode.AVATAR -> avatarRemainingThisWeek?.let(OutfitTryOnCopy::avatarWeeklyLine)
            TryOnMode.PHOTO -> remainingThisWeek?.let(FittingCopy::remainingLabel)
        }

    /** FR-50: '입는 방식' groups that fit the picked pieces; the others are dimmed and cannot be chosen. */
    val enabledStyleGroups: Set<StyleGroup> get() = StyleGroup.entries.filter { it.fits(selection.kinds) }.toSet()

    /**
     * FR-50 "이 스타일로 다시 입혀보기": only on a result, only when the options differ from the result's, while not
     * processing and while fittings of the result's mode are left.
     */
    val canRestyle: Boolean
        get() {
            val mode = resultMode ?: return false
            return step == OutfitTryOnStep.RESULT && result != null && resultStyle != null && style != resultStyle &&
                !isProcessing && selection.isReady && remainingFor(mode) != 0
        }

    /** Closet pieces that can go into [slot] (classified pieces of that kind). */
    fun choices(slot: ClothesCategory): List<Clothes> =
        closet.filter { it.category == slot && !it.classificationFailed }
}

/**
 * FR-45 '코디 통째로 입어보기': pick up to four pieces (one per kind), take a guided full-body photo or pick one,
 * then send the photo with the app-drawn outfit board. Consent (FR-04), the weekly limit and reuse (FR-37) are the
 * same as the single-piece fitting; the server decides and the app follows its answer.
 * FR-47: with an avatar (FR-46) the board is fitted on the avatar without a photo step; the own photo stays as a
 * choice. Each mode has its own weekly count.
 */
@HiltViewModel
class OutfitTryOnViewModel @Inject constructor(
    private val vtonRepository: VtonRepository,
    private val clothesRepository: ClothesRepository,
    private val authRepository: AuthRepository,
    private val handoff: OutfitTryOnHandoff,
    private val uploadParts: VtonUploadParts,
    private val avatarRepository: AvatarRepository,
    private val photoCompressor: UploadImageCompressor
) : ViewModel() {

    private val _state = MutableStateFlow(OutfitTryOnState())
    val state = _state.asStateFlow()

    // The fitting waiting for consent (or for a retry after re-consent)
    private var pendingFitting: PendingFitting? = null
    private var started = false
    // Where closing the camera goes back to (picking or the previous result)
    private var cameraReturn = OutfitTryOnStep.PICK
    // "아바타 만들기" was chosen: try on as soon as the new avatar is back
    private var awaitingAvatar = false

    /**
     * Screen opened: takes the handed-over look (if any) and loads the closet, quota, consent and avatar.
     * FR-47: a handed-over look ('이 코디 입어보기') goes straight to the avatar, or to the choice without one.
     */
    fun start() {
        if (started) return
        started = true
        val look = handoff.take()
        val candidate = look?.candidate
        look?.let { start ->
            val piece = candidate?.let { CandidatePiece(it.category, it.name, photo = null) }
            val selection = OutfitSelection.of(start.pieces, piece)
            _state.update {
                it.copy(
                    selection = selection,
                    situation = start.situation,
                    candidateOrigin = candidate?.origin,
                    prefilledFromCombo = candidate?.origin == CandidateOrigin.PURCHASE_CHECK && selection.pieces.isNotEmpty()
                )
            }
        }
        candidate?.let(::cleanCandidate)
        loadCloset()
        refreshQuota()
        viewModelScope.launch {
            authRepository.getMyProfile().onSuccess { profile ->
                _state.update { it.copy(hasConsent = profile.vtonConsentAt != null) }
            }
            loadAvatar()
            // FR-49: a candidate opens the picking step so the other slots can be changed first
            if (look != null && candidate == null) requestTryOn()
        }
    }

    /**
     * FR-49: FR-44 step 1 on the device (background off, crop, color fix). The cleaned photo goes on the board and
     * up as extraGarment; when cleanup fails (or the photo cannot be decoded) the original is used.
     */
    private fun cleanCandidate(candidate: CandidateGarment) {
        viewModelScope.launch {
            val photo = runCatching { photoCompressor.prepareChoices(candidate.photo).pick(useCleaned = true) }
                .getOrElse { UploadPhoto(candidate.photo, UploadPhoto.MIME_JPEG) }
            _state.update { it.copy(selection = it.selection.withCandidatePhoto(photo)) }
        }
    }

    private suspend fun loadAvatar() {
        avatarRepository.get().onSuccess { avatar -> _state.update { it.copy(hasAvatar = avatar != null) } }
    }

    fun loadCloset() {
        viewModelScope.launch {
            clothesRepository.getMyClothes()
                .onSuccess { list ->
                    // Pieces handed over from a look may carry an old photo (FR-44 '사진 다듬기'): use the closet's current one
                    _state.update { it.copy(closet = list, closetFailed = false, selection = it.selection.refreshedFrom(list)) }
                }
                .onFailure { _state.update { it.copy(closetFailed = true) } }
        }
    }

    fun refreshQuota() {
        viewModelScope.launch {
            vtonRepository.quota().onSuccess { quota ->
                _state.update {
                    it.copy(
                        remainingThisWeek = quota.remainingThisWeek,
                        avatarRemainingThisWeek = quota.avatarRemainingThisWeek
                    )
                }
            }
        }
    }

    // ---- FR-47 avatar ----

    /**
     * "{N}벌 입어보기" (and '이 코디 입어보기'): with an avatar the screen draws the board and fits it on the avatar
     * without a photo step; without one the "누구에게 입혀 볼까요?" sheet opens.
     */
    fun requestTryOn() {
        val current = _state.value
        when {
            current.selection.isEmpty || !current.selection.isReady || current.isProcessing -> Unit
            current.hasAvatar != true -> _state.update { it.copy(showAvatarChoice = true) }
            current.avatarRemainingThisWeek == 0 -> _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            else -> _state.update { it.copy(avatarRequested = true, showAvatarChoice = false) }
        }
    }

    fun dismissAvatarChoice() = _state.update { it.copy(showAvatarChoice = false) }

    /** "아바타 만들기": the screen opens the FR-46 builder; [onAvatarCreated] continues when it comes back. */
    fun chooseMakeAvatar() {
        awaitingAvatar = true
        _state.update { it.copy(showAvatarChoice = false) }
    }

    /** The builder finished: reload the avatar and, if it was made from here, try on right away. */
    fun onAvatarCreated() {
        val resume = awaitingAvatar
        awaitingAvatar = false
        viewModelScope.launch {
            loadAvatar()
            refreshQuota()
            if (resume && _state.value.hasAvatar == true) requestTryOn()
        }
    }

    /** Draws the outfit board for [OutfitTryOnState.avatarRequested] and sends it for the avatar. */
    fun tryOnWithAvatar(context: Context) {
        val pieces = _state.value.selection.collagePieces()
        tryOnWithAvatar { OutfitBoardRenderer.renderPng(context, pieces) }
    }

    internal fun tryOnWithAvatar(buildBoard: suspend () -> ByteArray) {
        _state.update { it.copy(avatarRequested = false) }
        dispatch(PendingFitting.Avatar(buildBoard))
    }

    // ---- picking ----

    fun openSlot(slot: ClothesCategory) = _state.update { it.copy(pickingSlot = slot) }

    fun closeSlot() = _state.update { it.copy(pickingSlot = null) }

    fun pick(clothes: Clothes) = _state.update { it.withSelection(it.selection.with(clothes)).copy(pickingSlot = null) }

    fun removeSlot(slot: ClothesCategory) =
        _state.update { it.withSelection(it.selection.without(slot)).copy(pickingSlot = null) }

    // FR-50: options whose group no longer fits the pieces are dropped
    private fun OutfitTryOnState.withSelection(selection: OutfitSelection): OutfitTryOnState =
        copy(selection = selection, style = style.fittedTo(selection.kinds))

    // ---- FR-50 '입는 방식' ----

    /** Chooses [option] or, when it is already chosen, clears its group. Groups that do not fit are ignored. */
    fun toggleStyle(option: StyleOption) = _state.update {
        if (option.group in it.enabledStyleGroups) it.copy(style = it.style.toggle(option)) else it
    }

    // ---- FR-51 '말로 정하기' ----

    /** Typing hides the previous notice; input is cut at 60 characters (the server's limit). */
    fun onStyleTextChange(text: String) = _state.update {
        it.copy(styleText = text.take(OutfitTryOnCopy.STYLE_TEXT_MAX), styleTextNotice = null)
    }

    /**
     * "적용": the server turns the sentence into options (rules first, then AI) and they go on the chips, where the
     * user can change them. Groups that do not fit the pieces are dropped. matched=false shows
     * "이해하지 못했어요. 아래 칩에서 골라 주세요" and leaves the chips as they were.
     */
    fun applyStyleText() {
        val current = _state.value
        if (!current.canApplyStyleText) return
        val text = current.styleText.trim()
        viewModelScope.launch {
            _state.update { it.copy(isResolvingStyle = true, styleTextNotice = null) }
            vtonRepository.styleIntent(text)
                .onSuccess { intent ->
                    _state.update {
                        if (intent.matched) {
                            it.copy(style = it.style.withNames(intent.options).fittedTo(it.selection.kinds))
                        } else {
                            it.copy(styleTextNotice = OutfitTryOnCopy.STYLE_TEXT_NOT_UNDERSTOOD)
                        }
                    }
                }
                .onFailure { e ->
                    // 429 STYLE_INTENT_LIMIT and other server answers carry their own Korean message
                    _state.update { it.copy(styleTextNotice = e.serverMessage() ?: OutfitTryOnCopy.STYLE_TEXT_FAILED) }
                }
            _state.update { it.copy(isResolvingStyle = false) }
        }
    }

    /**
     * "이 스타일로 다시 입혀보기": the same way the result was made, with the changed options (the server reuses an
     * earlier result of the same options without using a count).
     */
    fun restyle() {
        if (_state.value.canRestyle) retry()
    }

    // ---- photo ----

    /** "내 사진으로" / "내 사진으로 입어보기" or the photo "다시 만들기": asks where the person photo comes from. */
    fun requestPhoto() {
        _state.update { it.copy(showAvatarChoice = false) }
        val current = _state.value
        when {
            current.selection.isEmpty || !current.selection.isReady || current.isProcessing -> Unit
            current.remainingThisWeek == 0 -> _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            else -> _state.update { it.copy(showPhotoSource = true) }
        }
    }

    /** "다시 만들기" on the result: the same way the result was made. */
    fun retry() {
        if (_state.value.resultMode == TryOnMode.AVATAR) requestTryOn() else requestPhoto()
    }

    fun dismissPhotoSource() = _state.update { it.copy(showPhotoSource = false) }

    /**
     * "카메라로 찍기" (default): with the permission the guided camera opens; without it the sheet closes first and
     * the screen asks for the permission ([PhotoLaunch.CAMERA_PERMISSION]), whose answer comes to [onCameraPermissionResult].
     */
    fun onCameraChosen(permissionGranted: Boolean) {
        if (permissionGranted) {
            openCamera()
        } else {
            _state.update { it.copy(showPhotoSource = false, pendingLaunch = PhotoLaunch.CAMERA_PERMISSION) }
        }
    }

    /** The system permission dialog answered: allowed opens the camera, denied explains and goes to the gallery. */
    fun onCameraPermissionResult(granted: Boolean) {
        if (granted) openCamera() else onCameraDenied()
    }

    /** "갤러리에서 고르기": the screen opens the photo picker once the sheet has closed. */
    fun chooseGallery() = _state.update { it.copy(showPhotoSource = false, pendingLaunch = PhotoLaunch.GALLERY) }

    /** No camera permission (or the camera cannot start): explain, then the screen falls back to the gallery. */
    fun onCameraDenied() = _state.update {
        it.copy(step = backStep(it), message = OutfitTryOnCopy.MSG_CAMERA_DENIED, pendingLaunch = PhotoLaunch.GALLERY)
    }

    /** The screen launched [OutfitTryOnState.pendingLaunch]. */
    fun onLaunchHandled() = _state.update { it.copy(pendingLaunch = null) }

    private fun openCamera() {
        if (_state.value.step != OutfitTryOnStep.CAMERA) cameraReturn = _state.value.step
        _state.update { it.copy(showPhotoSource = false, pendingLaunch = null, step = OutfitTryOnStep.CAMERA) }
    }

    fun closeCamera() = _state.update { it.copy(step = backStep(it)) }

    /** Back from the result to picking (change pieces). */
    fun backToPick() = _state.update { it.copy(step = OutfitTryOnStep.PICK) }

    /** A person photo (camera shot or gallery pick): draws the board and sends both. */
    fun onPersonPhoto(context: Context, uri: Uri) {
        val pieces = _state.value.selection.collagePieces()
        onPersonPhoto {
            OutfitParts(
                person = uploadParts.person { context.contentResolver.openInputStream(uri) },
                boardPng = OutfitBoardRenderer.renderPng(context, pieces)
            )
        }
    }

    internal fun onPersonPhoto(buildParts: suspend () -> OutfitParts) {
        _state.update { it.copy(step = backStep(it)) }
        dispatch(PendingFitting.Photo(buildParts))
    }

    /** Sends [fitting] now, or keeps it until consent (FR-37 consent is needed for avatar fittings too). */
    private fun dispatch(fitting: PendingFitting) {
        pendingFitting = fitting
        val current = _state.value
        when {
            current.remainingFor(fitting.mode) == 0 -> _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            current.hasConsent == true -> submit(fitting)
            else -> _state.update { it.copy(showConsent = true) }
        }
    }

    // ---- consent ----

    fun dismissConsent() = _state.update { it.copy(showConsent = false) }

    fun agreeAndContinue() {
        viewModelScope.launch {
            _state.update { it.copy(isSavingConsent = true) }
            authRepository.grantVtonConsent()
                .onSuccess {
                    _state.update { it.copy(hasConsent = true, showConsent = false) }
                    pendingFitting?.let(::submit)
                }
                .onFailure { _state.update { it.copy(message = OutfitTryOnCopy.MSG_CONSENT_FAILED) } }
            _state.update { it.copy(isSavingConsent = false) }
        }
    }

    // ---- request ----

    private fun submit(fitting: PendingFitting) {
        val selection = _state.value.selection
        val style = _state.value.style.fittedTo(selection.kinds)
        if (selection.isEmpty || !selection.isReady) return
        viewModelScope.launch {
            _state.update { it.copy(isProcessing = true) }
            runCatching { send(fitting, selection, style) }
                .onSuccess { result ->
                    pendingFitting = null
                    _state.update {
                        it.withRemaining(fitting.mode, result.remainingThisWeek ?: it.remainingFor(fitting.mode)).copy(
                            step = OutfitTryOnStep.RESULT,
                            result = result,
                            resultPieces = selection.collagePieces(),
                            resultMode = fitting.mode,
                            resultStyle = style
                        )
                    }
                }
                .onFailure { onFailure(it, fitting.mode) }
            _state.update { it.copy(isProcessing = false) }
        }
    }

    // FR-49: the candidate (drawn on the board too) goes along as extraGarment + extraCategory. FR-50: + styleOptions
    private suspend fun send(fitting: PendingFitting, selection: OutfitSelection, style: WearStyle): VtonResult =
        when (fitting) {
            is PendingFitting.Photo -> {
                val parts = fitting.buildParts()
                vtonRepository.tryOnOutfit(parts.person, parts.boardPng, selection.ids, selection.extra, style.wireValue)
                    .getOrThrow()
            }
            is PendingFitting.Avatar ->
                vtonRepository.tryOnAvatarOutfit(fitting.buildBoard(), selection.ids, selection.extra, style.wireValue)
                    .getOrThrow()
        }

    private fun onFailure(e: Throwable, mode: TryOnMode) {
        val status = e.httpStatus
        when {
            // consent revoked elsewhere or only an old-version consent (FR-37): ask again, then resend
            status == HTTP_FORBIDDEN -> _state.update { it.copy(hasConsent = false, showConsent = true) }
            status == HTTP_TOO_MANY ->
                _state.update { it.withRemaining(mode, 0).copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            // the avatar was removed elsewhere (404 AVATAR_NOT_FOUND): offer making one or the own photo
            status == HTTP_NOT_FOUND && mode == TryOnMode.AVATAR ->
                _state.update { it.copy(hasAvatar = false, showAvatarChoice = true) }
            else -> _state.update { it.copy(message = e.serverMessage() ?: OutfitTryOnCopy.MSG_FAILED) }
        }
    }

    private fun OutfitTryOnState.withRemaining(mode: TryOnMode, remaining: Int?): OutfitTryOnState =
        if (mode == TryOnMode.AVATAR) copy(avatarRemainingThisWeek = remaining) else copy(remainingThisWeek = remaining)

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun backStep(state: OutfitTryOnState): OutfitTryOnStep =
        if (state.step == OutfitTryOnStep.CAMERA) cameraReturn else state.step

    private companion object {
        const val HTTP_FORBIDDEN = 403
        const val HTTP_NOT_FOUND = 404
        const val HTTP_TOO_MANY = 429
    }
}
