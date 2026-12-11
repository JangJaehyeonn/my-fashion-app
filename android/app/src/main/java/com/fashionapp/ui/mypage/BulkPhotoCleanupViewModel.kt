package com.fashionapp.ui.mypage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesPhotos
import com.fashionapp.data.repository.ClothesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** FR-44 "등록한 옷 사진 한 번에 다듬기": confirm, progress and result of cleaning every registered photo. */
sealed interface BulkCleanupState {
    data object Idle : BulkCleanupState
    data object Loading : BulkCleanupState
    data class Confirm(val count: Int) : BulkCleanupState
    /** [current] is the piece being cleaned now (1-based): "current / total벌 다듬는 중". */
    data class Running(val current: Int, val total: Int) : BulkCleanupState {
        val text: String get() = BulkPhotoCleanupViewModel.progressText(current, total)
    }
}

/**
 * Cleans the photos of the user's own pieces one at a time (sample pieces are skipped) and replaces only the photo
 * (no reclassification). A piece whose photo cannot be loaded, cleaned or uploaded keeps its original photo.
 */
@HiltViewModel
class BulkPhotoCleanupViewModel @Inject constructor(
    private val clothesRepository: ClothesRepository,
    private val photos: ClothesPhotos,
    private val compressor: UploadImageCompressor,
    private val closetChanges: ClosetChanges
) : ViewModel() {

    private val _state = MutableStateFlow<BulkCleanupState>(BulkCleanupState.Idle)
    val state = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private var targets: List<Clothes> = emptyList()

    /** Row tap: counts the pieces to clean and asks first; nothing to clean is said right away. */
    fun request() {
        if (_state.value != BulkCleanupState.Idle) return
        _state.value = BulkCleanupState.Loading
        viewModelScope.launch {
            clothesRepository.getMyClothes()
                .onSuccess { closet ->
                    targets = closet.filterNot { it.isSample }
                    if (targets.isEmpty()) {
                        _state.value = BulkCleanupState.Idle
                        _message.value = MSG_NOTHING
                    } else {
                        _state.value = BulkCleanupState.Confirm(targets.size)
                    }
                }
                .onFailure {
                    _state.value = BulkCleanupState.Idle
                    _message.value = MSG_LOAD_FAILED
                }
        }
    }

    fun cancel() {
        if (_state.value is BulkCleanupState.Confirm) _state.value = BulkCleanupState.Idle
    }

    fun start() {
        if (_state.value !is BulkCleanupState.Confirm) return
        val pieces = targets
        viewModelScope.launch {
            var cleaned = 0
            pieces.forEachIndexed { index, piece ->
                _state.value = BulkCleanupState.Running(current = index + 1, total = pieces.size)
                if (cleanOne(piece)) cleaned++
            }
            _state.value = BulkCleanupState.Idle
            _message.value = resultMessage(cleaned, kept = pieces.size - cleaned)
            if (cleaned > 0) closetChanges.notifyChanged()
        }
    }

    fun clearMessage() { _message.value = null }

    /** True when the piece now has the cleaned photo. */
    private suspend fun cleanOne(piece: Clothes): Boolean {
        val before = photos.download(piece.imageUrl).getOrNull() ?: return false
        val cleaned = runCatching { compressor.prepareChoices(before).cleaned }.getOrNull() ?: return false
        return photos.replace(piece.id, cleaned).isSuccess
    }

    companion object {
        const val LABEL = "등록한 옷 사진 한 번에 다듬기"
        const val MSG_NOTHING = "다듬을 옷이 없어요. 샘플 옷은 건너뛰어요."
        const val MSG_LOAD_FAILED = "옷장을 불러오지 못했어요. 다시 시도해 주세요."
        const val CONFIRM_TITLE = "옷 사진 다듬기"
        const val CONFIRM_OK = "다듬기"
        const val CONFIRM_CANCEL = "취소"

        fun confirmText(count: Int): String = "옷 ${count}벌의 사진을 다듬어요. 분류·착용 기록은 그대로예요"

        fun progressText(current: Int, total: Int): String = "$current / ${total}벌 다듬는 중"

        fun resultMessage(cleaned: Int, kept: Int): String = "${cleaned}벌 다듬었어요 · ${kept}벌은 원본 유지"
    }
}
