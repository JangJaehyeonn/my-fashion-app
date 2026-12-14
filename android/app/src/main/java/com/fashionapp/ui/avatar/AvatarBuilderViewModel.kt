package com.fashionapp.ui.avatar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.api.serverError
import com.fashionapp.data.model.AvatarAgeGroup
import com.fashionapp.data.model.AvatarBelly
import com.fashionapp.data.model.AvatarBodyRules
import com.fashionapp.data.model.AvatarCandidate
import com.fashionapp.data.model.AvatarCandidatesRequest
import com.fashionapp.data.model.AvatarFaceMood
import com.fashionapp.data.model.AvatarGender
import com.fashionapp.data.model.AvatarHair
import com.fashionapp.data.model.AvatarShoulder
import com.fashionapp.data.model.AvatarSkinTone
import com.fashionapp.data.model.MyAvatar
import com.fashionapp.data.model.UserProfile
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.AvatarRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AvatarStep(val number: Int) { BODY(1), STYLE(2), PICK(3) }

/** What the user picked. Only fixed codes — there is no free text field (ui-spec FR-46). */
data class AvatarForm(
    val gender: AvatarGender? = null,
    val ageGroup: AvatarAgeGroup? = null,
    val heightCm: Int = DEFAULT_HEIGHT,
    val weightKg: Int = DEFAULT_WEIGHT,
    val shoulder: AvatarShoulder = AvatarShoulder.NORMAL,
    val belly: AvatarBelly = AvatarBelly.NORMAL,
    val hair: AvatarHair = AvatarHair.SHORT,
    val faceMood: AvatarFaceMood = AvatarFaceMood.SOFT,
    val skinTone: AvatarSkinTone = AvatarSkinTone.MEDIUM
) {
    val bodyDescription: String get() = AvatarBodyRules.description(heightCm, weightKg, shoulder, belly)
    val bodyComplete: Boolean get() = gender != null && ageGroup != null

    fun toRequest() = AvatarCandidatesRequest(
        gender = gender!!.name, ageGroup = ageGroup!!.code, heightCm = heightCm, weightKg = weightKg,
        shoulder = shoulder.name, belly = belly.name, hair = hair.name, faceMood = faceMood.name,
        skinTone = skinTone.name
    )

    companion object {
        const val MIN_HEIGHT = 140
        const val MAX_HEIGHT = 210
        const val MIN_WEIGHT = 35
        const val MAX_WEIGHT = 150
        const val DEFAULT_HEIGHT = 175
        const val DEFAULT_WEIGHT = 70

        /** Profile body values (마이 > 내 체형·취향) when set, otherwise 175cm·70kg. Kept inside the slider ranges. */
        fun fromProfile(profile: UserProfile?) = AvatarForm(
            heightCm = (profile?.height ?: DEFAULT_HEIGHT).coerceIn(MIN_HEIGHT, MAX_HEIGHT),
            weightKg = (profile?.weight ?: DEFAULT_WEIGHT).coerceIn(MIN_WEIGHT, MAX_WEIGHT)
        )

        /** '체형·얼굴 바꾸기' starts with the current avatar's values filled in. */
        fun fromAvatar(avatar: MyAvatar, fallback: AvatarForm) = AvatarForm(
            gender = AvatarGender.entries.find { it.name == avatar.gender },
            ageGroup = AvatarAgeGroup.parse(avatar.ageGroup),
            heightCm = avatar.heightCm?.coerceIn(MIN_HEIGHT, MAX_HEIGHT) ?: fallback.heightCm,
            weightKg = avatar.weightKg?.coerceIn(MIN_WEIGHT, MAX_WEIGHT) ?: fallback.weightKg,
            shoulder = AvatarShoulder.entries.find { it.name == avatar.shoulder } ?: AvatarShoulder.NORMAL,
            belly = AvatarBelly.entries.find { it.name == avatar.belly } ?: AvatarBelly.NORMAL,
            hair = AvatarHair.entries.find { it.name == avatar.hair } ?: AvatarHair.SHORT,
            faceMood = AvatarFaceMood.entries.find { it.name == avatar.faceMood } ?: AvatarFaceMood.SOFT,
            skinTone = AvatarSkinTone.entries.find { it.name == avatar.skinTone } ?: AvatarSkinTone.MEDIUM
        )
    }
}

data class AvatarBuilderState(
    val step: AvatarStep = AvatarStep.BODY,
    val form: AvatarForm = AvatarForm(),
    val isLoading: Boolean = true,
    val isGenerating: Boolean = false,
    val isSaving: Boolean = false,
    val candidates: List<AvatarCandidate> = emptyList(),
    // candidate shown in the big slot ("선택")
    val chosenIndex: Int = 0,
    // from the candidates response — the reference body sentence once candidates exist
    val serverBodyDescription: String? = null,
    // unknown (null) until the first request answers
    val remainingThisWeek: Int? = null
) {
    val chosen: AvatarCandidate? get() = candidates.getOrNull(chosenIndex)
    val canCreate: Boolean get() = !isGenerating && remainingThisWeek != 0
}

/**
 * FR-46 내 아바타 만들기: 체형 → 꾸미기 → 후보 3명 중 고르기. The body sentence is computed in the app with the backend
 * rule while the user moves the sliders; the server decides the build and answers with its own sentence.
 */
@HiltViewModel
class AvatarBuilderViewModel @Inject constructor(
    private val avatarRepository: AvatarRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _state = MutableStateFlow(AvatarBuilderState())
    val state = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    init {
        viewModelScope.launch {
            val fromProfile = AvatarForm.fromProfile(authRepository.getMyProfile().getOrNull())
            val current = avatarRepository.get().getOrNull()
            val form = current?.let { AvatarForm.fromAvatar(it, fromProfile) } ?: fromProfile
            _state.update { it.copy(form = form, isLoading = false) }
        }
    }

    private fun updateForm(change: (AvatarForm) -> AvatarForm) = _state.update { it.copy(form = change(it.form)) }

    fun setGender(gender: AvatarGender) = updateForm { it.copy(gender = gender) }
    fun setAgeGroup(ageGroup: AvatarAgeGroup) = updateForm { it.copy(ageGroup = ageGroup) }
    fun setHeight(cm: Int) = updateForm { it.copy(heightCm = cm.coerceIn(AvatarForm.MIN_HEIGHT, AvatarForm.MAX_HEIGHT)) }
    fun setWeight(kg: Int) = updateForm { it.copy(weightKg = kg.coerceIn(AvatarForm.MIN_WEIGHT, AvatarForm.MAX_WEIGHT)) }
    fun setShoulder(shoulder: AvatarShoulder) = updateForm { it.copy(shoulder = shoulder) }
    fun setBelly(belly: AvatarBelly) = updateForm { it.copy(belly = belly) }
    fun setHair(hair: AvatarHair) = updateForm { it.copy(hair = hair) }
    fun setFaceMood(mood: AvatarFaceMood) = updateForm { it.copy(faceMood = mood) }
    fun setSkinTone(tone: AvatarSkinTone) = updateForm { it.copy(skinTone = tone) }

    /** 체형 → 꾸미기 (gender and age group are required). */
    fun next() {
        val s = _state.value
        if (s.step == AvatarStep.BODY && s.form.bodyComplete) _state.update { it.copy(step = AvatarStep.STYLE) }
    }

    /** One step back. Returns false on the first step so the screen can leave. */
    fun back(): Boolean {
        val s = _state.value
        if (s.isGenerating) return true
        val previous = when (s.step) {
            AvatarStep.BODY -> return false
            AvatarStep.STYLE -> AvatarStep.BODY
            AvatarStep.PICK -> AvatarStep.STYLE
        }
        _state.update { it.copy(step = previous) }
        return true
    }

    /** '아바타 만들기' on 꾸미기 and '다시 그리기' on 고르기. */
    fun create() {
        val s = _state.value
        if (!s.canCreate || !s.form.bodyComplete) return
        viewModelScope.launch {
            _state.update { it.copy(isGenerating = true) }
            avatarRepository.createCandidates(s.form.toRequest())
                .onSuccess { made ->
                    _state.update {
                        it.copy(
                            step = AvatarStep.PICK, candidates = made.candidates, chosenIndex = 0,
                            serverBodyDescription = made.bodyDescription, remainingThisWeek = made.remainingThisWeek
                        )
                    }
                }
                .onFailure { onCreateFailed(it) }
            _state.update { it.copy(isGenerating = false) }
        }
    }

    private fun onCreateFailed(e: Throwable) {
        val error = e.serverError()
        if (e.httpStatus == 429) {
            _state.update { it.copy(remainingThisWeek = 0) }
            _message.value = error?.message ?: MSG_LIMIT
            return
        }
        _message.value = if (e.httpStatus == 400) error?.message ?: MSG_FAILED else MSG_FAILED
    }

    /** Tapping a small slot swaps it into the big one. */
    fun choose(index: Int) {
        if (index in _state.value.candidates.indices) _state.update { it.copy(chosenIndex = index) }
    }

    /** '이 아바타로 정하기' → 내 아바타 화면. */
    fun confirm(onDone: () -> Unit) {
        val s = _state.value
        val chosen = s.chosen ?: return
        if (s.isSaving) return
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true) }
            avatarRepository.select(chosen.id)
                .onSuccess { onDone() }
                .onFailure { _message.value = MSG_SELECT_FAILED }
            _state.update { it.copy(isSaving = false) }
        }
    }

    fun clearMessage() { _message.value = null }

    companion object {
        const val TITLE = "내 아바타 만들기"
        const val STEP_COUNT = 3
        const val PREVIEW_TITLE = "이렇게 그릴게요"
        const val PREVIEW_NOTE = "키·몸무게로 계산한 체형이에요"
        const val BODY_PRIVACY = "키·몸무게는 아바타를 만드는 데만 써요. 마이에서 언제든 지울 수 있어요."
        const val PICK_GUIDE = "AI가 후보 3명을 그렸어요. 제일 마음에 드는 한 명을 골라요."
        const val GENERATING = "아바타를 그리고 있어요"
        const val CONFIRM = "이 아바타로 정하기"
        const val NEXT = "다음"
        const val LIMIT_NOTICE = "다음 주 월요일에 다시 만들 수 있어요"
        const val MSG_FAILED = "아바타를 못 그렸어요. 잠시 뒤 다시 해 주세요."
        const val MSG_LIMIT = "이번 주 아바타 만들기를 다 썼어요. 다음 주 월요일에 다시 만들 수 있어요."
        const val MSG_SELECT_FAILED = "아바타를 정하지 못했어요. 잠시 뒤 다시 해 주세요."

        fun progressLabel(step: AvatarStep): String = "${step.number} / $STEP_COUNT"

        /** '아바타 만들기 · 이번 주 N회' (just '아바타 만들기' while the count is unknown). */
        fun createLabel(remaining: Int?): String =
            if (remaining == null) "아바타 만들기" else "아바타 만들기 · 이번 주 ${remaining}회"

        fun redrawLabel(remaining: Int?): String =
            if (remaining == null) "다시 그리기" else "다시 그리기 (${remaining}회)"
    }
}
