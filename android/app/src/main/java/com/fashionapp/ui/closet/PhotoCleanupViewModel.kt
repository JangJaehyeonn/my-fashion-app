package com.fashionapp.ui.closet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesPhotos
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** FR-44 user-facing texts (Korean, ui-spec '옷 사진 다듬기'). */
object PhotoCleanupTexts {
    const val CLEANED = "다듬은 사진"
    const val ORIGINAL = "원본"
    const val REVIEW_TITLE = "등록할 사진을 확인해 주세요"
    const val DETAIL_BUTTON = "사진 다듬기"
    const val COMPARE_TITLE = "사진 다듬기"
    const val BEFORE = "지금 사진"
    const val AFTER = "다듬은 사진"
    const val REPLACE = "이 사진으로 바꾸기"
    const val SAVING = "바꾸는 중…"
    const val CLOSE = "닫기"
    const val PREPARING_ONE = "사진 다듬는 중…"
    const val LOAD_FAILED = "사진을 불러오지 못했어요. 잠시 후 다시 시도해 주세요."
    const val CLEAN_FAILED = "이 사진은 다듬지 못했어요. 지금 사진을 그대로 둘게요."
    const val REPLACED = "사진을 바꿨어요"
    const val REPLACE_FAILED = "사진을 바꾸지 못했어요. 다시 시도해 주세요."

    fun preparing(current: Int, total: Int): String =
        if (total > 1) "사진 다듬는 중 ${current.coerceAtMost(total)} / $total" else PREPARING_ONE

    fun register(count: Int): String = if (count > 1) "${count}벌 등록하기" else "등록하기"
}

/** FR-44 detail sheet: loading the photo and cleaning it, the before/after pair, or why it cannot be cleaned. */
sealed interface PhotoCleanupState {
    data object Preparing : PhotoCleanupState
    data class Ready(val before: ByteArray, val after: UploadPhoto, val saving: Boolean = false) : PhotoCleanupState
    data class Failed(val message: String) : PhotoCleanupState
}

/**
 * FR-44 "사진 다듬기" on the clothes detail: downloads the current photo, cleans it on the device and, on
 * "이 사진으로 바꾸기", replaces only the photo (PUT /api/clothes/{id}/image). Nothing is reclassified.
 */
@HiltViewModel
class PhotoCleanupViewModel @Inject constructor(
    private val photos: ClothesPhotos,
    private val compressor: UploadImageCompressor,
    private val closetChanges: ClosetChanges
) : ViewModel() {

    private val _state = MutableStateFlow<PhotoCleanupState?>(null) // null = sheet closed
    val state = _state.asStateFlow()

    /** The piece after a successful replacement, so the detail screen shows the new photo; consumed once. */
    private val _replaced = MutableStateFlow<Clothes?>(null)
    val replaced = _replaced.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private var clothesId: String? = null

    fun open(clothes: Clothes) {
        if (_state.value != null) return
        clothesId = clothes.id
        _state.value = PhotoCleanupState.Preparing
        viewModelScope.launch {
            val before = photos.download(clothes.imageUrl).getOrElse {
                _state.value = PhotoCleanupState.Failed(PhotoCleanupTexts.LOAD_FAILED)
                return@launch
            }
            val cleaned = runCatching { compressor.prepareChoices(before).cleaned }.getOrNull()
            _state.value = if (cleaned == null) PhotoCleanupState.Failed(PhotoCleanupTexts.CLEAN_FAILED)
            else PhotoCleanupState.Ready(before, cleaned)
        }
    }

    fun replace() {
        val ready = _state.value as? PhotoCleanupState.Ready ?: return
        val id = clothesId ?: return
        if (ready.saving) return
        _state.value = ready.copy(saving = true)
        viewModelScope.launch {
            photos.replace(id, ready.after)
                .onSuccess { updated ->
                    _state.value = null
                    _replaced.value = updated
                    _message.value = PhotoCleanupTexts.REPLACED
                    // The closet grid and the outfit collages show the new photo
                    closetChanges.notifyChanged()
                }
                .onFailure {
                    _state.update { (it as? PhotoCleanupState.Ready)?.copy(saving = false) ?: it }
                    _message.value = PhotoCleanupTexts.REPLACE_FAILED
                }
        }
    }

    fun dismiss() {
        if ((_state.value as? PhotoCleanupState.Ready)?.saving == true) return
        _state.value = null
    }

    fun consumeReplaced() { _replaced.value = null }
    fun clearMessage() { _message.value = null }
}
