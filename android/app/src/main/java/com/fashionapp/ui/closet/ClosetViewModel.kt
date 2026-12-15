package com.fashionapp.ui.closet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.ProgressRequestBody
import com.fashionapp.data.image.BackgroundNotice
import com.fashionapp.data.image.PhotoChoices
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.NextBest
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.DownloadedImage
import com.fashionapp.data.repository.ProductPage
import com.fashionapp.data.repository.ProductPageRepository
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.common.ComboHint
import com.fashionapp.ui.common.NetworkErrors
import com.fashionapp.ui.onboarding.PickedPhoto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class ClosetViewModel @Inject constructor(
    private val clothesRepository: ClothesRepository,
    private val productPageRepository: ProductPageRepository,
    private val closetChanges: ClosetChanges,
    private val wearRepository: WearRepository,
    private val compressor: UploadImageCompressor,
    private val sampleClosetRepository: SampleClosetRepository,
    private val clock: Clock
) : ViewModel() {

    /** FR-19: today's date for the "잘 안 입는 옷" grace period; refreshed on every closet load. */
    private val _today = MutableStateFlow(LocalDate.now(clock))
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    private val _clothes = MutableStateFlow<List<Clothes>>(emptyList())

    // null = 전체
    private val _selectedCategory = MutableStateFlow<ClothesCategory?>(null)
    val selectedCategory = _selectedCategory.asStateFlow()

    // FR-30: the laundry basket chip shows pieces in the laundry only (with the "세탁 끝" button)
    private val _laundryOnly = MutableStateFlow(false)
    val laundryOnly = _laundryOnly.asStateFlow()

    private val _isFinishingLaundry = MutableStateFlow(false)
    val isFinishingLaundry = _isFinishingLaundry.asStateFlow()

    // FR-19: default order is most combos first
    private val _sort = MutableStateFlow(ClosetSort.MOST_COMBOS)
    val sort = _sort.asStateFlow()

    /** FR-19: pieces bought through "살래요" in this session get the NEW badge. */
    val boughtIds: StateFlow<Set<String>> = closetChanges.boughtIds

    // FR-19: bumped only when a chip, the sort or the summary row actually changes the filter or order
    private val _scrollToTopVersion = MutableStateFlow(0)

    // 파생 상태는 plain getter가 아니라 combine().stateIn()으로 노출해야 Compose가 변경을 감지함
    // The list and its scroll version are emitted together so the grid scrolls only once the new list is shown
    val grid: StateFlow<ClosetGrid> =
        combine(_clothes, _selectedCategory, _sort, _laundryOnly, _scrollToTopVersion) { clothes, category, sort, laundryOnly, version ->
            ClosetGrid(ClosetList.sort(ClosetList.filter(clothes, category, laundryOnly), sort), version)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ClosetGrid())

    val filteredClothes: StateFlow<List<Clothes>> =
        grid.map { it.items }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** FR-30 "세탁 바구니 N" chip; the chip is hidden at 0. */
    val laundryCount: StateFlow<Int> =
        _clothes.map { ClosetList.laundryCount(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** FR-32 notice line "샘플 옷 N벌 · 내 옷을 등록하면 지워 주세요"; null (hidden) without sample pieces. */
    val sampleNotice: StateFlow<String?> =
        _clothes.map { ClosetList.sampleNotice(ClosetList.sampleCount(it)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isDeletingSamples = MutableStateFlow(false)
    val isDeletingSamples = _isDeletingSamples.asStateFlow()

    // FR-19: result of the last closet list request; a failure is not an empty closet
    private val _loadState = MutableStateFlow(ClosetLoadState.LOADING)
    val loadState = _loadState.asStateFlow()

    // FR-39 (#173): failure notice text (connection, server or the generic wording)
    private val _loadNotice = MutableStateFlow(ClosetList.MSG_LOAD_FAILED)
    val loadNotice = _loadNotice.asStateFlow()

    /** Chip counts; empty (shown as "—", never 0) while the closet is unknown (FR-39 #173). */
    val countByCategory: StateFlow<Map<ClothesCategory?, Int>> =
        combine(_clothes, _loadState) { clothes, state -> ClosetList.countsOrEmpty(clothes, state) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** FR-39 (#173): "옷장 N", or "옷장" alone while the closet is unknown. */
    val title: StateFlow<String> =
        countByCategory.map { ClosetList.title(it[null]) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ClosetList.title(null))

    // Server totals; null until loaded (or when the request fails, the cell shows "-")
    private val _comboCount = MutableStateFlow<Int?>(null)
    // FR-39: required kinds the closet has none of, from the server summary
    private val _missingForCombo = MutableStateFlow<List<ClothesCategory>>(emptyList())
    private val _monthWearCount = MutableStateFlow<Int?>(null)

    val summary: StateFlow<ClosetSummaryRow> =
        combine(_clothes, _comboCount, _monthWearCount, _today, _loadState) { clothes, combos, month, today, state ->
            if (closetUnavailable(state, clothes)) ClosetSummaryRow.UNKNOWN
            else ClosetSummaryRow(combos, month, ClosetList.unwornCount(clothes, today))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ClosetSummaryRow())

    /** FR-19: spinner, failure notice with "다시 시도", empty notice or the grid. */
    val body: StateFlow<ClosetBody> =
        combine(_loadState, _clothes, grid) { state, clothes, grid ->
            ClosetList.body(state, clothes.isEmpty(), grid.items.isEmpty())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ClosetBody.LOADING)

    /**
     * FR-39: "신발을 1벌 등록하면 코디를 만들 수 있어요" under the summary row while the closet has pieces but no combo.
     * An empty closet shows the empty notice (with the sample button) instead.
     */
    val comboHint: StateFlow<String?> =
        combine(_clothes, _comboCount, _missingForCombo) { clothes, combos, missing ->
            if (clothes.isEmpty()) null else ComboHint.text(combos, missing)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isCreatingSample = MutableStateFlow(false)
    val isCreatingSample = _isCreatingSample.asStateFlow()

    /** FR-39: the home tab's "옷 등록하기" asked this tab to open the register menu. */
    val registerMenuRequested: StateFlow<Boolean> = closetChanges.registerMenuRequested

    // 등록 진행 상황 (null = 등록 중 아님). current는 지금 처리 중인 사진 번호(1부터)
    private val _registerProgress = MutableStateFlow<RegisterProgress?>(null)
    val registerProgress = _registerProgress.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    // FR-42: the +N sheet after a registration (null = hidden)
    private val _reward = MutableStateFlow<RegisterReward?>(null)
    val reward = _reward.asStateFlow()

    // FR-42: GET /api/clothes/next-best as sent; a failure keeps the previous rows
    private val _nextBest = MutableStateFlow<List<NextBest>>(emptyList())

    /** FR-42 "다음에 등록하면 좋은 옷": up to 3 rows with maxPlus above 0; empty = the card is hidden. */
    val nextBestRows: StateFlow<List<NextBestRow>> =
        _nextBest.map { NextBestRow.rows(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun dismissReward() { _reward.value = null }

    init {
        // The first value loads the closet; later values mean clothes were added elsewhere (FR-18 "살래요")
        viewModelScope.launch { closetChanges.version.collect { loadClothes() } }
    }

    fun loadClothes() {
        viewModelScope.launch {
            _loadState.value = ClosetLoadState.LOADING
            _today.value = LocalDate.now(clock)
            clothesRepository.getMyClothes()
                .onSuccess { clothes ->
                    _clothes.value = clothes
                    // Nothing left in the laundry (e.g. its days passed): the basket chip is gone, go back to all
                    if (ClosetList.laundryCount(clothes) == 0) _laundryOnly.value = false
                    _loadState.value = ClosetLoadState.SUCCESS
                }
                .onFailure { e ->
                    val notice = NetworkErrors.messageOf(e, ClosetList.MSG_LOAD_FAILED)
                    _loadNotice.value = notice
                    _loadState.value = ClosetLoadState.FAILED
                    // The failure notice covers an empty screen; a kept list only gets a toast
                    if (_clothes.value.isNotEmpty()) {
                        _message.value = if (notice == ClosetList.MSG_LOAD_FAILED) "$notice." else notice
                    }
                }
        }
        loadSummary()
    }

    /** FR-19 "다시 시도" button under the failure notice. */
    fun retry() = loadClothes()

    /** FR-19: the closet tab shows again (tab switch, back to the app); reload only if the last load failed. */
    fun onResume() {
        if (_loadState.value == ClosetLoadState.FAILED) loadClothes()
    }

    private fun closetUnavailable(state: ClosetLoadState, clothes: List<Clothes>) =
        state == ClosetLoadState.FAILED && clothes.isEmpty()

    // Combo and wear totals come from the server; a failure leaves the previous value
    private fun loadSummary() {
        viewModelScope.launch {
            clothesRepository.getSummary().onSuccess {
                _comboCount.value = it.comboCount
                _missingForCombo.value = it.missing
            }
        }
        viewModelScope.launch {
            wearRepository.getSummary().onSuccess { _monthWearCount.value = it.monthCount }
        }
        viewModelScope.launch {
            clothesRepository.getNextBest().onSuccess { _nextBest.value = it }
        }
    }

    fun selectCategory(category: ClothesCategory?) = changeView {
        _laundryOnly.value = false
        _selectedCategory.value = category
    }

    /** FR-30 laundry basket chip: pieces in the laundry only. */
    fun showLaundry() = changeView {
        _selectedCategory.value = null
        _laundryOnly.value = true
    }

    /** FR-19: applies a user filter/sort change and asks the grid to go back to the top only if the view changed. */
    private fun changeView(apply: () -> Unit) {
        val before = currentView()
        apply()
        if (currentView() != before) _scrollToTopVersion.update { it + 1 }
    }

    private fun currentView() = Triple(_selectedCategory.value, _laundryOnly.value, _sort.value)

    /** FR-30 "세탁 끝": every piece in the laundry becomes available again in one request. */
    fun finishLaundry() {
        val ids = _clothes.value.filter { it.isInLaundry }.map { it.id }
        if (ids.isEmpty() || _isFinishingLaundry.value) return
        viewModelScope.launch {
            _isFinishingLaundry.value = true
            clothesRepository.finishLaundry(ids)
                .onSuccess {
                    _clothes.update { list -> list.map { if (it.id in ids) it.copy(status = ClothesRepository.STATUS_AVAILABLE) else it } }
                    _laundryOnly.value = false
                    _message.value = "세탁을 끝냈어요. ${ids.size}벌을 다시 입을 수 있어요"
                    loadClothes()
                }
                .onFailure { _message.value = "세탁 끝 처리에 실패했어요. 다시 시도해 주세요." }
            _isFinishingLaundry.value = false
        }
    }

    /** FR-32 "샘플 지우기": the server removes the sample pieces and their wear records; real pieces stay. */
    fun deleteSamples() {
        if (_isDeletingSamples.value || _clothes.value.none { it.isSample }) return
        viewModelScope.launch {
            _isDeletingSamples.value = true
            sampleClosetRepository.delete()
                .onSuccess { result ->
                    _clothes.update { list -> list.filterNot { it.isSample } }
                    _message.value = MSG_SAMPLES_DELETED.format(result.removed)
                    // Fewer pieces change the combo counts and the summary; other tabs reload too
                    closetChanges.notifyChanged()
                }
                .onFailure { _message.value = MSG_SAMPLES_DELETE_FAILED }
            _isDeletingSamples.value = false
        }
    }

    /** FR-39 "샘플 옷장으로 먼저 써보기" in the empty closet notice: same as the onboarding button (FR-32). */
    fun createSampleCloset() {
        if (_isCreatingSample.value || _clothes.value.isNotEmpty()) return
        viewModelScope.launch {
            _isCreatingSample.value = true
            sampleClosetRepository.create()
                // The version change reloads this tab and the other tabs
                .onSuccess { closetChanges.notifyChanged() }
                .onFailure { _message.value = ComboHint.MSG_SAMPLE_FAILED }
            _isCreatingSample.value = false
        }
    }

    fun onRegisterMenuShown() = closetChanges.consumeRegisterMenuRequest()

    fun selectSort(sort: ClosetSort) = changeView {
        _sort.value = sort
    }

    /** Summary row "잘 안 입는 옷": least worn first across all categories. */
    fun showUnworn() = changeView {
        _laundryOnly.value = false
        _selectedCategory.value = null
        _sort.value = ClosetSort.LEAST_WORN
    }

    // ---- FR-44: review step before upload ("다듬은 사진 / 원본" per photo, default cleaned) ----

    private val _review = MutableStateFlow<RegisterReview?>(null) // null = no review sheet
    val review = _review.asStateFlow()

    /** Camera (one photo) and gallery (several): cleans each photo on the device, then shows the review sheet. */
    fun reviewPhotos(photos: List<PickedPhoto>) {
        if (photos.isEmpty() || _registerProgress.value != null || _review.value != null) return
        _review.value = RegisterReview(preparing = true, total = photos.size)
        viewModelScope.launch {
            val items = photos.mapIndexedNotNull { index, photo ->
                _review.update { it?.copy(prepared = index) }
                runCatching { choicesOf(photo) }.getOrNull()?.let { ReviewItem(it) }
            }
            if (items.isEmpty()) {
                _review.value = null
                _message.value = "옷 등록에 실패했어요. 다시 시도해주세요."
            } else {
                _review.value = RegisterReview(preparing = false, total = items.size, prepared = items.size, items = items)
            }
        }
    }

    /** Toggle of one photo: true = "다듬은 사진", false = "원본". Photos that could not be cleaned stay original. */
    fun chooseCleaned(index: Int, useCleaned: Boolean) {
        _review.update { review ->
            review?.copy(items = review.items.mapIndexed { i, item -> if (i == index) item.copy(useCleaned = useCleaned) else item })
        }
    }

    fun cancelReview() { _review.value = null }

    /** "등록하기": uploads each photo as chosen, one at a time (same flow as before). */
    fun confirmReview() {
        val review = _review.value?.takeIf { !it.preparing && it.items.isNotEmpty() } ?: return
        if (_registerProgress.value != null) return
        _review.value = null
        runRegistration(review.items.map { item -> suspend { uploadChoice(item) } })
    }

    private suspend fun uploadChoice(item: ReviewItem): Registered {
        val photo = item.upload
        // FR-39 notice only when the cleaned photo went up without its background removed (not a chosen original)
        val backgroundFailed = item.choices.backgroundFailed && item.uploadsCleaned
        return Registered(uploadBytes(photo.bytes, photo.mimeType, photo.fileName), backgroundFailed)
    }

    // Decoding failed (e.g. HEIC on an old device): the raw file is the only choice, as before
    private suspend fun choicesOf(photo: PickedPhoto): PhotoChoices =
        runCatching { compressor.prepareChoices(photo.open) }.getOrElse {
            withContext(Dispatchers.IO) {
                val raw = photo.open()?.use { it.readBytes() } ?: error("파일을 열 수 없습니다")
                PhotoChoices.rawOnly(raw, photo.mimeType)
            }
        }

    fun register(photo: PickedPhoto) = registerAll(listOf(photo))

    // 여러 장을 한 장씩 순서대로 등록 — 동시에 보내면 AI 서버(OpenAI) 분당 토큰 한도에 걸리기 쉬움
    fun registerAll(photos: List<PickedPhoto>) =
        runRegistration(photos.map { photo -> suspend { uploadOne(photo) } })

    private fun runRegistration(jobs: List<suspend () -> Registered>) {
        if (jobs.isEmpty() || _registerProgress.value != null) return
        viewModelScope.launch {
            val added = mutableListOf<Clothes>()
            var failed = 0
            var originals = 0
            jobs.forEachIndexed { index, job ->
                _registerProgress.value = RegisterProgress(current = index + 1, total = jobs.size)
                runCatching { job() }
                    .onSuccess { (clothes, backgroundFailed) ->
                        added += clothes
                        if (backgroundFailed) originals++
                        // 끝까지 기다리지 않고 등록되는 대로 그리드에 바로 반영
                        _clothes.value = listOf(clothes) + _clothes.value
                    }
                    .onFailure { failed++ }
            }
            _registerProgress.value = null
            // FR-42: one +N sheet at the end with the total (first before -> last after); none for unclassified only
            val reward = RegisterReward.of(added, _clothes.value)
            _reward.value = reward
            // The sheet already says what was registered; only failures and the FR-39 notice stay as a message
            val result = if (reward != null && failed == 0) null else resultMessage(added, failed)
            // FR-39: once per registration, say how many went up with the original photo
            _message.value = BackgroundNotice.append(result, added.size, originals)
            // New pieces change every card's combo count; reload so the cards show server values (FR-19)
            if (added.isNotEmpty()) loadClothes()
        }
    }

    // ---- 상품 주소(URL)로 등록: 피팅 탭과 같은 ProductPageRepository로 이미지를 찾아 기존 업로드·AI 분류 흐름에 태움 ----

    private val _urlState = MutableStateFlow<UrlRegisterState?>(null) // null = 다이얼로그 닫힘
    val urlState = _urlState.asStateFlow()

    fun openUrlDialog() { if (_registerProgress.value == null) _urlState.value = UrlRegisterState() }
    fun closeUrlDialog() { _urlState.value = null }
    fun setUrl(url: String) { _urlState.update { it?.copy(url = url, error = null) } }
    fun selectUrlImage(imageUrl: String) { _urlState.update { it?.copy(selectedImageUrl = imageUrl) } }

    fun fetchProduct() {
        val url = _urlState.value?.url?.trim().orEmpty()
        if (url.isEmpty()) { _urlState.update { it?.copy(error = "상품 페이지 주소를 입력해주세요.") }; return }
        if (_urlState.value?.isFetching == true) return
        _urlState.update { it?.copy(isFetching = true, error = null, product = null, selectedImageUrl = null) }
        viewModelScope.launch {
            productPageRepository.fetchProductPage(url)
                .onSuccess { page ->
                    _urlState.update { it?.copy(isFetching = false, product = page, selectedImageUrl = page.imageUrls.firstOrNull()) }
                }
                .onFailure { e ->
                    _urlState.update { it?.copy(isFetching = false, error = e.message ?: "상품 정보를 불러오지 못했어요.") }
                }
        }
    }

    fun registerFromUrl() {
        val imageUrl = _urlState.value?.selectedImageUrl ?: return
        if (_registerProgress.value != null) return
        _urlState.value = null
        runRegistration(listOf(suspend { uploadFromUrl(imageUrl) }))
    }

    private suspend fun uploadFromUrl(imageUrl: String): Registered {
        setStage(RegisterStage.DOWNLOADING)
        val downloaded = productPageRepository.downloadImage(imageUrl).getOrThrow()
        setStage(RegisterStage.COMPRESSING)
        val prepared = prepareDownloaded(downloaded)
        return Registered(uploadBytes(prepared.bytes, prepared.mimeType), prepared.backgroundFailed)
    }

    // FR-44: a product image has no review step, so its cleaned-up photo (the default) goes up when there is one
    private suspend fun prepareDownloaded(image: DownloadedImage): PreparedImage =
        runCatching {
            val choices = compressor.prepareChoices(image.bytes)
            choices.pick(useCleaned = true).let { PreparedImage(it.bytes, it.mimeType, choices.backgroundFailed) }
        }.getOrElse { PreparedImage(image.bytes, image.mimeType, backgroundFailed = false) }

    private suspend fun uploadOne(photo: PickedPhoto): Registered {
        setStage(RegisterStage.COMPRESSING)
        // 카메라 원본(수 MB)을 그대로 올리면 모바일 회선에서 업로드가 가장 오래 걸리므로 긴 변 1024px JPEG로 줄여서 올림.
        // FR-21: 압축 전에 기기 안에서 배경을 지운다(설정에서 끌 수 있고, 실패하면 원본 사진 그대로)
        val prepared = prepareImage(photo)
        return Registered(uploadBytes(prepared.bytes, prepared.mimeType), prepared.backgroundFailed)
    }

    private suspend fun uploadBytes(bytes: ByteArray, mimeType: String, fileName: String = "clothes.jpg"): Clothes {
        setStage(RegisterStage.UPLOADING, percent = 0)
        val body = ProgressRequestBody(bytes.toRequestBody(mimeType.toMediaType())) { written, total ->
            // 본문을 다 보냈으면 이후는 서버의 AI 분류 대기
            if (total > 0 && written >= total) setStage(RegisterStage.ANALYZING)
            else if (total > 0) setStage(RegisterStage.UPLOADING, percent = (written * 100 / total).toInt())
        }
        val part = MultipartBody.Part.createFormData("image", fileName, body)
        return clothesRepository.register(part).getOrThrow()
    }

    // 압축에 실패하면(예: 구형 기기의 HEIC) 예전처럼 원본을 그대로 보냄. 실제 MIME 타입을 보내야 서버 허용 목록을 통과함 — "image/*" 금지
    private suspend fun prepareImage(photo: PickedPhoto): PreparedImage =
        runCatching {
            compressor.compressReporting(photo.open)
                .let { PreparedImage(it.bytes, "image/jpeg", it.backgroundFailed) }
        }.getOrElse {
            withContext(Dispatchers.IO) {
                val raw = photo.open()?.use { it.readBytes() } ?: error("파일을 열 수 없습니다")
                PreparedImage(raw, photo.mimeType ?: "image/jpeg", backgroundFailed = false)
            }
        }

    // 진행률 콜백은 OkHttp 스레드에서 오므로 StateFlow.update로 안전하게 갱신하고, 값이 같으면 갱신하지 않음
    private fun setStage(stage: RegisterStage, percent: Int = 0) {
        _registerProgress.update { it?.copy(stage = stage, uploadPercent = percent)?.takeIf { next -> next != it } ?: it }
    }

    private fun resultMessage(added: List<Clothes>, failed: Int): String = when {
        added.isEmpty() -> "옷 등록에 실패했어요. 다시 시도해주세요."
        added.size == 1 && failed == 0 -> {
            val one = added.first()
            val color = one.color?.let { " · $it" } ?: ""
            "${one.category.label}$color(으)로 등록했어요"
        }
        failed == 0 -> "${added.size}벌을 등록했어요"
        else -> "${added.size}벌 등록, ${failed}벌은 실패했어요"
    }

    fun delete(clothes: Clothes) {
        viewModelScope.launch {
            clothesRepository.delete(clothes.id)
                .onSuccess {
                    _clothes.value = _clothes.value.filterNot { it.id == clothes.id }
                    // Removing a piece changes the other cards' combo counts
                    loadClothes()
                }
                .onFailure { _message.value = "삭제에 실패했어요." }
        }
    }

    fun setMessage(message: String) { _message.value = message }
    fun clearMessage() { _message.value = null }

    companion object {
        const val MSG_SAMPLES_DELETED = "샘플 옷 %d벌을 지웠어요"
        const val MSG_SAMPLES_DELETE_FAILED = "샘플을 지우지 못했어요. 다시 시도해 주세요."
    }
}

/** FR-39: one registered piece and whether its photo kept the background (removal failed). */
private data class Registered(val clothes: Clothes, val backgroundFailed: Boolean)

private class PreparedImage(val bytes: ByteArray, val mimeType: String, val backgroundFailed: Boolean)

/** FR-44: one photo in the review sheet. [useCleaned] is the toggle; without a cleaned photo the original goes up. */
data class ReviewItem(val choices: PhotoChoices, val useCleaned: Boolean = true) {
    val canClean: Boolean get() = choices.cleaned != null
    val uploadsCleaned: Boolean get() = canClean && useCleaned
    val upload: UploadPhoto get() = choices.pick(useCleaned)

    /** Gray line instead of the toggle when the photo could not be cleaned. */
    val notice: String? get() = if (canClean) null else MSG_NOT_CLEANED

    companion object {
        const val MSG_NOT_CLEANED = "이 사진은 다듬지 못해 원본으로 올려요"
    }
}

/** FR-44 review sheet: "사진 다듬는 중 (prepared / total)" while [preparing], then the photos to confirm. */
data class RegisterReview(
    val preparing: Boolean,
    val total: Int,
    val prepared: Int = 0,
    val items: List<ReviewItem> = emptyList()
)

/** FR-19: the grid's items and a version that changes only when the user changes the filter or sort. */
data class ClosetGrid(
    val items: List<Clothes> = emptyList(),
    val scrollToTopVersion: Int = 0
)

// 한 장을 등록하는 동안의 단계: (URL 등록이면 이미지 내려받기) → 사진 줄이기 → 업로드(%) → 서버 AI 분류 대기
enum class RegisterStage { DOWNLOADING, COMPRESSING, UPLOADING, ANALYZING }

data class RegisterProgress(
    val current: Int,
    val total: Int,
    val stage: RegisterStage = RegisterStage.COMPRESSING,
    val uploadPercent: Int = 0
)

// 상품 주소로 등록 다이얼로그 상태 — product가 있으면 후보 이미지 중 selectedImageUrl을 등록
data class UrlRegisterState(
    val url: String = "",
    val isFetching: Boolean = false,
    val product: ProductPage? = null,
    val selectedImageUrl: String? = null,
    val error: String? = null
)
