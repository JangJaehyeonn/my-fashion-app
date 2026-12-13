package com.fashionapp.ui.outfittryon

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.api.serverMessage
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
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

/** The multipart pieces of one outfit fitting: the person photo and the outfit board PNG. */
class OutfitParts(val person: MultipartBody.Part, val boardPng: ByteArray)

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
    val remainingThisWeek: Int? = null,
    val hasConsent: Boolean? = null,
    val showConsent: Boolean = false,
    val isSavingConsent: Boolean = false,
    val isProcessing: Boolean = false,
    val result: VtonResult? = null,
    /** The pieces that were sent with [result] ("입힌 옷" chips, share card). */
    val resultPieces: List<CollagePiece> = emptyList(),
    val message: String? = null
) {
    val canStart: Boolean get() = OutfitTryOnCopy.canStart(selection.count, isProcessing, remainingThisWeek)

    /** Closet pieces that can go into [slot] (classified pieces of that kind). */
    fun choices(slot: ClothesCategory): List<Clothes> =
        closet.filter { it.category == slot && !it.classificationFailed }
}

/**
 * FR-45 '코디 통째로 입어보기': pick up to four pieces (one per kind), take a guided full-body photo or pick one,
 * then send the photo with the app-drawn outfit board. Consent (FR-04), the weekly limit and reuse (FR-37) are the
 * same as the single-piece fitting; the server decides and the app follows its answer.
 */
@HiltViewModel
class OutfitTryOnViewModel @Inject constructor(
    private val vtonRepository: VtonRepository,
    private val clothesRepository: ClothesRepository,
    private val authRepository: AuthRepository,
    private val handoff: OutfitTryOnHandoff,
    private val uploadParts: VtonUploadParts
) : ViewModel() {

    private val _state = MutableStateFlow(OutfitTryOnState())
    val state = _state.asStateFlow()

    // The photo waiting for consent (or for a retry after re-consent)
    private var pendingParts: (suspend () -> OutfitParts)? = null
    private var started = false
    // Where closing the camera goes back to (picking or the previous result)
    private var cameraReturn = OutfitTryOnStep.PICK

    /** Screen opened: takes the handed-over look (if any) and loads the closet, quota and consent. */
    fun start() {
        if (started) return
        started = true
        handoff.take()?.let { look ->
            _state.update { it.copy(selection = OutfitSelection.of(look.pieces), situation = look.situation) }
        }
        loadCloset()
        refreshQuota()
        viewModelScope.launch {
            authRepository.getMyProfile().onSuccess { profile ->
                _state.update { it.copy(hasConsent = profile.vtonConsentAt != null) }
            }
        }
    }

    fun loadCloset() {
        viewModelScope.launch {
            clothesRepository.getMyClothes()
                .onSuccess { list -> _state.update { it.copy(closet = list, closetFailed = false) } }
                .onFailure { _state.update { it.copy(closetFailed = true) } }
        }
    }

    fun refreshQuota() {
        viewModelScope.launch {
            vtonRepository.remainingThisWeek().onSuccess { remaining ->
                _state.update { it.copy(remainingThisWeek = remaining) }
            }
        }
    }

    // ---- picking ----

    fun openSlot(slot: ClothesCategory) = _state.update { it.copy(pickingSlot = slot) }

    fun closeSlot() = _state.update { it.copy(pickingSlot = null) }

    fun pick(clothes: Clothes) = _state.update { it.copy(selection = it.selection.with(clothes), pickingSlot = null) }

    fun removeSlot(slot: ClothesCategory) = _state.update { it.copy(selection = it.selection.without(slot), pickingSlot = null) }

    // ---- photo ----

    /** "{N}벌 입어보기" or "다시 만들기": asks where the person photo comes from. */
    fun requestPhoto() {
        val current = _state.value
        when {
            current.selection.isEmpty || current.isProcessing -> Unit
            current.remainingThisWeek == 0 -> _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            else -> _state.update { it.copy(showPhotoSource = true) }
        }
    }

    fun dismissPhotoSource() = _state.update { it.copy(showPhotoSource = false) }

    /** "카메라로 찍기" (default): the guided camera. */
    fun chooseCamera() {
        if (_state.value.step != OutfitTryOnStep.CAMERA) cameraReturn = _state.value.step
        _state.update { it.copy(showPhotoSource = false, step = OutfitTryOnStep.CAMERA) }
    }

    /** "갤러리에서 고르기": the screen opens the photo picker. */
    fun chooseGallery() = _state.update { it.copy(showPhotoSource = false) }

    /** No camera permission: explain, then the screen falls back to the gallery. */
    fun onCameraDenied() = _state.update { it.copy(step = backStep(it), message = OutfitTryOnCopy.MSG_CAMERA_DENIED) }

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
        pendingParts = buildParts
        _state.update { it.copy(step = backStep(it)) }
        val current = _state.value
        when {
            current.remainingThisWeek == 0 -> _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
            current.hasConsent == true -> submit(buildParts)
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
                    pendingParts?.let(::submit)
                }
                .onFailure { _state.update { it.copy(message = OutfitTryOnCopy.MSG_CONSENT_FAILED) } }
            _state.update { it.copy(isSavingConsent = false) }
        }
    }

    // ---- request ----

    private fun submit(buildParts: suspend () -> OutfitParts) {
        val selection = _state.value.selection
        if (selection.isEmpty) return
        viewModelScope.launch {
            _state.update { it.copy(isProcessing = true) }
            runCatching {
                val parts = buildParts()
                vtonRepository.tryOnOutfit(parts.person, parts.boardPng, selection.ids).getOrThrow()
            }.onSuccess { result ->
                pendingParts = null
                _state.update {
                    it.copy(
                        step = OutfitTryOnStep.RESULT,
                        result = result,
                        resultPieces = selection.collagePieces(),
                        remainingThisWeek = result.remainingThisWeek ?: it.remainingThisWeek
                    )
                }
            }.onFailure(::onFailure)
            _state.update { it.copy(isProcessing = false) }
        }
    }

    private fun onFailure(e: Throwable) {
        when (e.httpStatus) {
            // consent revoked elsewhere or only an old-version consent (FR-37): ask again, then resend
            HTTP_FORBIDDEN -> _state.update { it.copy(hasConsent = false, showConsent = true) }
            HTTP_TOO_MANY -> _state.update { it.copy(remainingThisWeek = 0, message = FittingCopy.MSG_WEEKLY_LIMIT) }
            else -> _state.update { it.copy(message = e.serverMessage() ?: OutfitTryOnCopy.MSG_FAILED) }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun backStep(state: OutfitTryOnState): OutfitTryOnStep =
        if (state.step == OutfitTryOnStep.CAMERA) cameraReturn else state.step

    private companion object {
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY = 429
    }
}
