package com.fashionapp.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.image.BackgroundNotice
import com.fashionapp.data.image.PhotoChoices
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OnboardingGate
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.ui.common.ComboHint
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

/** FR-42: one of the three first-combo slots; [imageUrl] is the first piece of that kind, null while empty. */
data class OnboardingSlot(val category: ClothesCategory, val imageUrl: String?) {
    val isFilled: Boolean
        get() = imageUrl != null
}

data class OnboardingState(
    /** null until the closet is loaded. */
    val closet: List<Clothes>? = null,
    val upload: OnboardingUpload? = null,
    val message: String? = null,
    /** FR-32: the sample closet is being created. */
    val isCreatingSample: Boolean = false
) {
    /** FR-42: top, bottom and shoes slots, in that order. */
    val slots: List<OnboardingSlot>
        get() = ComboHint.REQUIRED.map { kind ->
            OnboardingSlot(kind, closet.orEmpty().firstOrNull { !it.isUnclassified && it.category == kind }?.imageUrl)
        }

    /** Kinds still missing for the first combo, in slot order. */
    val missing: List<ClothesCategory>
        get() = slots.filterNot { it.isFilled }.map { it.category }

    val progress: Int
        get() = GOAL - missing.size

    /** "1 / 3" above the slots. */
    val progressText: String
        get() = "$progress / $GOAL"

    /** All three kinds are there: the onboarding closes and the 코디 tab opens. */
    val isComplete: Boolean
        get() = closet != null && missing.isEmpty()

    val title: String
        get() = TITLE

    val description: String
        get() = DESCRIPTION

    /**
     * Lavender box under the slots: "지금 신발 1벌만 등록하면 코디 1개가 생겨요", or with several kinds missing
     * "하의·신발을 1벌씩 등록하면 코디가 생겨요". Null once complete.
     */
    val hint: String?
        get() = when (missing.size) {
            0 -> null
            1 -> "지금 ${missing.single().label} 1벌만 등록하면 코디 1개가 생겨요"
            else -> missing.joinToString("·") { it.label }.let { "$it${ComboHint.objectParticle(it)} 1벌씩 등록하면 코디가 생겨요" }
        }

    /** Main button "신발 등록하기" for the first missing kind. */
    val primaryButtonText: String
        get() = missing.firstOrNull()?.let { "${it.label} 등록하기" } ?: REGISTER_BUTTON

    val canPick: Boolean
        get() = closet != null && !isComplete && upload == null && !isCreatingSample

    /** FR-32 "샘플 옷장으로 먼저 써보기": usable on the same conditions as the gallery button. */
    val canUseSample: Boolean
        get() = canPick

    val sampleButtonText: String
        get() = if (isCreatingSample) SAMPLE_CREATING else SAMPLE_BUTTON

    val uploadText: String?
        get() = upload?.let { if (it.total > 1) "${it.current}/${it.total}벌째 등록하는 중…" else "옷을 등록하는 중…" }

    companion object {
        const val GOAL = 3
        const val TITLE = "상의·하의·신발 1벌씩이면 첫 코디가 생겨요"
        const val DESCRIPTION = "옷장을 다 옮기지 않아도 돼요. 3벌이면 살까 말까와 오늘 코디를 바로 써볼 수 있어요."
        const val REGISTER_BUTTON = "옷 등록하기"
        const val SAMPLE_BUTTON = "샘플 옷장으로 먼저 써보기"
        const val SAMPLE_CREATING = "샘플 옷장을 만드는 중…"
    }
}

/** FR-22/FR-42: first-run onboarding. Registers gallery photos one by one toward the first combo (top, bottom, shoes). */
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
                .onSuccess { clothes -> _state.update { it.copy(closet = clothes) } }
                .onFailure { _state.update { it.copy(closet = it.closet ?: emptyList(), message = MSG_LOAD_FAILED) } }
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
                runCatching { upload(photo) }.onSuccess { (piece, backgroundFailed) ->
                    added++
                    if (backgroundFailed) originals++
                    _state.update { it.copy(closet = it.closet.orEmpty() + piece) }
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
     * the slots show the real closet.
     */
    fun createSampleCloset() {
        if (!_state.value.canUseSample) return
        _state.update { it.copy(isCreatingSample = true) }
        viewModelScope.launch {
            sampleClosetRepository.create()
                .onSuccess {
                    val closet = clothesRepository.getMyClothes().getOrNull()
                    _state.update { s -> s.copy(isCreatingSample = false, closet = closet ?: s.closet) }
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

    /** Registers one photo: the registered piece and whether its background could not be removed (FR-39). */
    private suspend fun upload(photo: PickedPhoto): Pair<Clothes, Boolean> {
        val choices = prepare(photo)
        // FR-44: onboarding has no review step, so the cleaned-up photo (the default) goes up when there is one
        val upload = choices.pick(useCleaned = true)
        val part = MultipartBody.Part.createFormData("image", upload.fileName, upload.bytes.toRequestBody(upload.mimeType.toMediaType()))
        return clothesRepository.register(part).getOrThrow() to choices.backgroundFailed
    }

    // Same as the closet tab: cleaned-up photo and JPEG original (FR-21/FR-44), or the raw file when decoding fails
    private suspend fun prepare(photo: PickedPhoto): PhotoChoices =
        runCatching { compressor.prepareChoices(photo.open) }
            .getOrElse {
                withContext(Dispatchers.IO) {
                    val raw = photo.open()?.use { it.readBytes() } ?: error("cannot open photo")
                    PhotoChoices.rawOnly(raw, photo.mimeType)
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
