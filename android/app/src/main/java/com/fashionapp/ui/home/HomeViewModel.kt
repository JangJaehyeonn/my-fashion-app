package com.fashionapp.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.serverError
import com.fashionapp.data.location.Coordinates
import com.fashionapp.data.location.DeviceLocation
import com.fashionapp.data.location.LocationProvider
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.SituationRecommendRequest
import com.fashionapp.data.model.Weather
import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.OutfitRepository
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.ui.common.ComboHint
import com.fashionapp.ui.common.NetworkErrors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val outfitRepository: OutfitRepository,
    private val clothesRepository: ClothesRepository,
    private val locationProvider: DeviceLocation,
    private val closetChanges: ClosetChanges,
    private val sampleClosetRepository: SampleClosetRepository
) : ViewModel() {

    private val _weather = MutableStateFlow<Weather?>(null)
    val weather = _weather.asStateFlow()

    // FR-30 commute timeline (null = not loaded or the forecast failed; the card shows the current weather only)
    private val _timeline = MutableStateFlow<CommuteTimeline?>(null)
    val timeline = _timeline.asStateFlow()

    // FR-30 weather rule lines of the last recommendation ("외투를 벗어도…", "비 소식이 있어…")
    private val _ruleNotes = MutableStateFlow<List<String>>(emptyList())
    val ruleNotes = _ruleNotes.asStateFlow()

    // FR-30 "입을 수 있는 옷 N벌 중에서 · 세탁 중 N벌 제외" above the look cards
    private val _availabilityText = MutableStateFlow<String?>(null)
    val availabilityText = _availabilityText.asStateFlow()

    // Coordinates the weather was loaded for; the recommendation and the timeline refresh use the same place
    private var coordinates: Coordinates? = null

    private val _isWeatherLoading = MutableStateFlow(true)
    val isWeatherLoading = _isWeatherLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    private val _selectedSituation = MutableStateFlow(Situation.DAILY)
    val selectedSituation = _selectedSituation.asStateFlow()

    private val _looks = MutableStateFlow<List<LookCard>>(emptyList())
    val looks = _looks.asStateFlow()

    private val _isRecommending = MutableStateFlow(false)
    val isRecommending = _isRecommending.asStateFlow()

    // FR-39: what the closet allows; an empty closet shows the guide card instead of the chips and the button
    private val _closet = MutableStateFlow(HomeCloset(HomeClosetStatus.LOADING))
    val closet = _closet.asStateFlow()

    // FR-39: the last recommendation failed (not "no looks"): the look area shows a notice and "다시 시도"
    private val _recommendFailed = MutableStateFlow(false)
    val recommendFailed = _recommendFailed.asStateFlow()

    // FR-39 (#173): the notice text of that failure (connection, server or the generic wording)
    private val _recommendNotice = MutableStateFlow(MSG_RECOMMEND_FAILED_NOTICE)
    val recommendNotice = _recommendNotice.asStateFlow()

    private val _isCreatingSample = MutableStateFlow(false)
    val isCreatingSample = _isCreatingSample.asStateFlow()

    // 날씨 카드에 표시할 위치 이름 — 기기 위치를 쓰면 "내 위치", 권한 거부·위치 실패 시 "서울"
    private val _locationLabel = MutableStateFlow("서울")
    val locationLabel = _locationLabel.asStateFlow()

    // 위치 권한이 없고 아직 한 번도 안내하지 않았으면 화면이 안내 다이얼로그 → 권한 요청을 띄움
    private val _needsLocationPrompt = MutableStateFlow(
        !locationProvider.hasPermission() && !locationProvider.isPromptShown
    )
    val needsLocationPrompt = _needsLocationPrompt.asStateFlow()

    init {
        // 권한 안내를 띄워야 하면 응답을 받은 뒤(onLocationPermissionResult) 불러옴 — 서울 날씨를 먼저 받았다가 바뀌는 것 방지
        if (!_needsLocationPrompt.value) loadWeather()
        // FR-39: the first value loads the closet state; later values mean the closet changed elsewhere
        viewModelScope.launch { closetChanges.version.collect { loadCloset() } }
    }

    /** FR-39: closet size and the server's missing kinds decide the guide card, the hint or the normal flow. */
    fun loadCloset() {
        viewModelScope.launch {
            if (_closet.value.status == HomeClosetStatus.FAILED) _closet.value = HomeCloset(HomeClosetStatus.LOADING)
            clothesRepository.getMyClothes()
                .onSuccess { clothes -> _closet.value = closetOf(clothes, clothesRepository.getSummary().getOrNull()) }
                .onFailure { e ->
                    _closet.value = HomeCloset(HomeClosetStatus.FAILED, notice = NetworkErrors.messageOf(e, MSG_CLOSET_FAILED))
                }
        }
    }

    /** FR-39: the home tab shows again (tab switch, back to the app); reload only what failed last time. */
    fun onResume() {
        if (_closet.value.status == HomeClosetStatus.FAILED) loadCloset()
        if (_recommendFailed.value && !_isRecommending.value) recommend()
    }

    /** FR-39 "샘플 옷장으로 먼저 써보기" on the guide card: same as the onboarding button (FR-32). */
    fun createSampleCloset() {
        if (_isCreatingSample.value || _closet.value.status != HomeClosetStatus.EMPTY) return
        viewModelScope.launch {
            _isCreatingSample.value = true
            sampleClosetRepository.create()
                // The version change reloads the closet state here and on the closet tab
                .onSuccess { closetChanges.notifyChanged() }
                .onFailure { _errorMessage.value = ComboHint.MSG_SAMPLE_FAILED }
            _isCreatingSample.value = false
        }
    }

    /** FR-39 "옷 등록하기": the closet tab opens its register menu when it shows. */
    fun requestRegister() = closetChanges.requestRegisterMenu()

    fun onLocationPermissionResult() {
        locationProvider.isPromptShown = true
        _needsLocationPrompt.value = false
        loadWeather()
    }

    fun loadWeather() {
        viewModelScope.launch {
            _isWeatherLoading.value = true
            val deviceCoordinates = locationProvider.currentCoordinates()
            _locationLabel.value = if (deviceCoordinates != null) "내 위치" else "서울"
            val at = deviceCoordinates ?: LocationProvider.SEOUL
            coordinates = at
            outfitRepository.getWeather(at)
                .onSuccess { _weather.value = it }
                .onFailure { _errorMessage.value = "날씨를 불러올 수 없습니다." }
            _isWeatherLoading.value = false
            loadTimeline(at)
        }
    }

    /**
     * Called each time the home tab shows: commute times saved on the my tab change the timeline moments.
     * Does nothing before the first weather load (that load fetches the timeline itself).
     */
    fun refreshTimeline() {
        val at = coordinates ?: return
        viewModelScope.launch { loadTimeline(at) }
    }

    // A failed forecast hides the timeline; the current weather card still works
    private suspend fun loadTimeline(at: Coordinates) {
        outfitRepository.getDayWeather(at)
            .onSuccess { _timeline.value = HomeTexts.timeline(it) }
            .onFailure { _timeline.value = null }
    }

    fun selectSituation(situation: Situation) {
        _selectedSituation.value = situation
    }

    fun recommend() {
        val w = _weather.value ?: return
        viewModelScope.launch {
            _isRecommending.value = true
            _recommendFailed.value = false
            runCatching {
                // 1) 내 옷장 확인 — 비어 있으면 AI 호출 없이 등록 안내로 전환
                val closet = clothesRepository.getMyClothes().getOrThrow()
                if (closet.isEmpty()) {
                    _closet.value = HomeCloset(HomeClosetStatus.EMPTY)
                    _looks.value = emptyList()
                    return@runCatching
                }
                _availabilityText.value = HomeTexts.availabilityText(closet)
                // 2) 서버가 DB의 내 옷 목록 + 날씨 + 상황으로 AI 추천을 받아옴 (좌표가 있으면 동선 날씨 규칙 적용, FR-28)
                val at = coordinates
                val response = outfitRepository.recommendByCloset(
                    SituationRecommendRequest(w.temperature, w.condition, _selectedSituation.value.name, at?.lat, at?.lon)
                ).getOrThrow()
                _looks.value = response.outfits.map { it.toLookCard() }
                _ruleNotes.value = HomeTexts.ruleNotes(response.appliedRules)
                if (response.outfits.isEmpty()) {
                    _errorMessage.value = "지금 옷장으로는 코디를 만들기 어려워요. 상의·하의를 더 등록해보세요."
                }
            }.onFailure { e ->
                _errorMessage.value = recommendFailure(e)
            }
            _isRecommending.value = false
        }
    }

    // FR-27: everything is in the laundry or worn recently -> the server explains it (CLOSET_NONE_AVAILABLE)
    private fun recommendFailure(e: Throwable): String {
        val error = e.serverError()
        if (error?.code == CODE_NONE_AVAILABLE) {
            _looks.value = emptyList()
            _ruleNotes.value = emptyList()
            return error.message ?: MSG_NONE_AVAILABLE
        }
        _recommendFailed.value = true
        // FR-39 (#173): connection and server failures say so; the body was read above, so only the code is used here
        val reason = NetworkErrors.connectionMessage(e)
        _recommendNotice.value = reason ?: MSG_RECOMMEND_FAILED_NOTICE
        return reason ?: MSG_RECOMMEND_FAILED
    }

    fun clearError() { _errorMessage.value = null }

    companion object {
        const val CODE_NONE_AVAILABLE = "CLOSET_NONE_AVAILABLE"
        const val MSG_NONE_AVAILABLE = "지금 입을 수 있는 옷이 없어요. 세탁이 끝난 옷은 옷장에서 세탁 끝을 눌러 주세요."
        const val MSG_RECOMMEND_FAILED = "코디 추천에 실패했습니다."
        const val MSG_RECOMMEND_FAILED_NOTICE = "코디를 추천하지 못했어요"
        const val MSG_CLOSET_FAILED = "옷장을 불러오지 못했어요"
        const val GUIDE_TITLE = "옷장에 옷을 등록하면\n내 옷으로 코디를 추천해드려요"

        /** FR-39: an unknown summary (request failed) does not block the normal flow. */
        fun closetOf(clothes: List<Clothes>, summary: ClosetSummary?): HomeCloset {
            if (clothes.isEmpty()) return HomeCloset(HomeClosetStatus.EMPTY)
            val hint = summary?.let { ComboHint.text(it.comboCount, it.missing) }
                ?: return HomeCloset(HomeClosetStatus.READY)
            return HomeCloset(HomeClosetStatus.NO_COMBO, hint)
        }
    }
}

/** FR-39: what the home tab shows in place of the recommendation flow. */
enum class HomeClosetStatus {
    LOADING,
    /** The closet could not be loaded: notice + "다시 시도", never the empty guide. */
    FAILED,
    /** 0 pieces: guide card (옷 등록하기 · 샘플 옷장으로 먼저 써보기) instead of the chips and the button. */
    EMPTY,
    /** Pieces but a required kind is missing: hint card instead of the looks. */
    NO_COMBO,
    READY
}

/** [notice] is the FAILED notice text (FR-39 #173: connection, server or the generic wording). */
data class HomeCloset(
    val status: HomeClosetStatus,
    val hint: String? = null,
    val notice: String = HomeViewModel.MSG_CLOSET_FAILED
)
