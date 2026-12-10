package com.fashionapp.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.image.BackgroundNotice
import com.fashionapp.data.image.CompressedUpload
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OnboardingGate
import com.fashionapp.data.repository.SampleClosetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import javax.inject.Inject

/** A photo picked from the gallery. [open] must return a new stream on every call. */
class PickedPhoto(val open: () -> InputStream?, val mimeType: String?)

/** Upload in progress: [current] is the 1-based photo number being registered. */
data class OnboardingUpload(val current: Int, val total: Int)

data class OnboardingState(
    /** null until the closet size is loaded. */
    val closetCount: Int? = null,
    val upload: OnboardingUpload? = null,
    val message: String? = null,
    /** FR-32: the sample closet is being created. */
    val isCreatingSample: Boolean = false
) {
    /** Progress shown as "3/5"; never above the goal. */
    val progress: Int
        get() = (closetCount ?: 0).coerceAtMost(GOAL)

    val progressText: String
        get() = "$progress/$GOAL"

    val isComplete: Boolean
        get() = (closetCount ?: 0) >= GOAL

    val title: String
        get() = if (isComplete) TITLE_DONE else TITLE_START

    /** Line right under the title: what '살까 말까' does before the goal, where to go once it is reached. */
    val description: String
        get() = if (isComplete) DESCRIPTION_DONE else DESCRIPTION_START

    val canPick: Boolean
        get() = closetCount != null && !isComplete && upload == null && !isCreatingSample

    /** FR-32 "샘플 옷장으로 먼저 써보기": usable on the same conditions as the gallery button. */
    val canUseSample: Boolean
        get() = canPick

    val sampleButtonText: String
        get() = if (isCreatingSample) SAMPLE_CREATING else SAMPLE_BUTTON

    val uploadText: String?
        get() = upload?.let { if (it.total > 1) "${it.current}/${it.total}벌째 등록하는 중…" else "옷을 등록하는 중…" }

    companion object {
        const val GOAL = OnboardingGate.MIN_CLOSET_SIZE
        const val TITLE_START = "옷 5벌만 등록하면 살까 말까를 쓸 수 있어요"
        const val TITLE_DONE = "이제 살까 말까를 써볼 수 있어요"
        const val DESCRIPTION_START =
            "매장에서 살까 고민되는 옷을 찍으면, 내 옷장에 비슷한 옷이 있는지와 사면 코디가 몇 개 늘어나는지 알려드려요."
        const val DESCRIPTION_DONE = "쇼핑 탭에서 고민되는 옷을 찍어 보세요."
        const val SAMPLE_BUTTON = "샘플 옷장으로 먼저 써보기"
        const val SAMPLE_CREATING = "샘플 옷장을 만드는 중…"
    }
}

/** FR-22: first-run onboarding. Registers gallery photos one by one and counts toward 5 pieces. */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val clothesRepository: ClothesRepository,
    private val closetChanges: ClosetChanges,
    private val onboardingGate: OnboardingGate,
    private val compressor: UploadImageCompressor,
    private val sampleClosetRepository: SampleClosetRepository
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingState())
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            clothesRepository.getMyClothes()
                .onSuccess { clothes -> _state.update { it.copy(closetCount = clothes.size) } }
                .onFailure { _state.update { it.copy(closetCount = it.closetCount ?: 0, message = MSG_LOAD_FAILED) } }
        }
    }

    /** Registers the photos one at a time (the AI server has a per-minute limit); each success moves the progress. */
    fun registerAll(photos: List<PickedPhoto>) {
        if (photos.isEmpty() || _state.value.upload != null || _state.value.isCreatingSample) return
        viewModelScope.launch {
            var added = 0
            var originals = 0
            photos.forEachIndexed { index, photo ->
                _state.update { it.copy(upload = OnboardingUpload(index + 1, photos.size)) }
                runCatching { upload(photo) }.onSuccess { backgroundFailed ->
                    added++
                    if (backgroundFailed) originals++
                    _state.update { it.copy(closetCount = (it.closetCount ?: 0) + 1) }
                }
            }
            val failed = photos.size - added
            val result = if (failed > 0) failedMessage(added, failed) else null
            // FR-39: once per registration, say how many went up with the original photo
            _state.update { it.copy(upload = null, message = BackgroundNotice.append(result, added, originals)) }
            // The closet tab keeps its ViewModel, so tell it new pieces arrived
            if (added > 0) closetChanges.notifyChanged()
        }
    }

    /**
     * FR-32: the server adds the 8 sample pieces (only once; existing samples are kept) and the closet is reloaded so
     * the progress shows the real size.
     */
    fun createSampleCloset() {
        if (!_state.value.canUseSample) return
        _state.update { it.copy(isCreatingSample = true) }
        viewModelScope.launch {
            sampleClosetRepository.create()
                .onSuccess {
                    val count = clothesRepository.getMyClothes().getOrNull()?.size
                    _state.update { s ->
                        s.copy(isCreatingSample = false, closetCount = count ?: ((s.closetCount ?: 0) + it.sampleCount))
                    }
                    closetChanges.notifyChanged()
                }
                .onFailure { _state.update { it.copy(isCreatingSample = false, message = MSG_SAMPLE_FAILED) } }
        }
    }

    /** "나중에 하기": go home and do not show the onboarding again today (to this user). */
    fun later() {
        viewModelScope.launch { onboardingGate.dismissToday() }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    /** Registers one photo; true when its background could not be removed (FR-39). */
    private suspend fun upload(photo: PickedPhoto): Boolean {
        val (upload, mimeType) = prepare(photo)
        val part = MultipartBody.Part.createFormData("image", "clothes.jpg", upload.bytes.toRequestBody(mimeType.toMediaType()))
        clothesRepository.register(part).getOrThrow()
        return upload.backgroundFailed
    }

    // Same as the closet tab: compressed JPEG (with FR-21 background removal), or the original when compression fails
    private suspend fun prepare(photo: PickedPhoto): Pair<CompressedUpload, String> =
        runCatching { compressor.compressReporting(photo.open) to "image/jpeg" }
            .getOrElse {
                withContext(Dispatchers.IO) {
                    val raw = photo.open()?.use { it.readBytes() } ?: error("cannot open photo")
                    CompressedUpload(raw, backgroundFailed = false) to (photo.mimeType ?: "image/jpeg")
                }
            }

    private fun failedMessage(added: Int, failed: Int): String =
        if (added == 0) MSG_REGISTER_FAILED else "${added}벌 등록, ${failed}벌은 실패했어요"

    companion object {
        const val MSG_LOAD_FAILED = "옷장을 불러오지 못했어요."
        const val MSG_REGISTER_FAILED = "옷 등록에 실패했어요. 다시 시도해주세요."
        const val MSG_SAMPLE_FAILED = "샘플 옷장을 만들지 못했어요. 다시 시도해주세요."
    }
}
