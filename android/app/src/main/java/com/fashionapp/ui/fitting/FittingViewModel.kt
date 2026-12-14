package com.fashionapp.ui.fitting

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.image.VtonUploadParts
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.VtonResult
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.CandidateGarment
import com.fashionapp.data.repository.CandidateOrigin
import com.fashionapp.data.repository.FittingGarmentHandoff
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.OutfitTryOnStart
import com.fashionapp.data.repository.ProductPage
import com.fashionapp.data.repository.ProductPageRepository
import com.fashionapp.data.repository.VtonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

// 피팅에 쓸 옷 사진의 출처 — 쇼핑몰 URL에서 추출한 이미지 또는 내 갤러리 사진
sealed interface GarmentSource {
    data class Remote(val imageUrl: String) : GarmentSource
    data class Local(val uri: Uri) : GarmentSource
    // FR-18 "입어보기": the compressed purchase check photo (JPEG)
    class Photo(val jpeg: ByteArray) : GarmentSource
}

/** The multipart request of one fitting. */
class VtonParts(val person: MultipartBody.Part, val garment: MultipartBody.Part, val description: RequestBody)

@HiltViewModel
class FittingViewModel @Inject constructor(
    private val productPageRepository: ProductPageRepository,
    private val vtonRepository: VtonRepository,
    private val authRepository: AuthRepository,
    private val garmentHandoff: FittingGarmentHandoff,
    private val uploadParts: VtonUploadParts,
    private val outfitHandoff: OutfitTryOnHandoff
) : ViewModel() {

    // ---- FR-49 '내 옷이랑 같이 입혀보기' ----

    /** '이 옷은' chip: the garment's kind (preselected from the product title; null = not chosen). */
    private val _candidateCategory = MutableStateFlow<ClothesCategory?>(null)
    val candidateCategory = _candidateCategory.asStateFlow()

    /** The garment was handed to the outfit try-on screen, which should open now. */
    private val _openOutfitTryOn = MutableStateFlow(false)
    val openOutfitTryOn = _openOutfitTryOn.asStateFlow()

    private val _isPreparingCandidate = MutableStateFlow(false)
    val isPreparingCandidate = _isPreparingCandidate.asStateFlow()

    fun selectCandidateCategory(category: ClothesCategory) {
        _candidateCategory.value = category
    }

    /** '내 옷이랑 같이 입혀보기': reads the garment photo and opens outfit picking with only the candidate slot filled. */
    fun tryOnWithMyClothes(context: Context) {
        val garment = _garment.value ?: return
        tryOnWithMyClothes {
            when (garment) {
                is GarmentSource.Photo -> garment.jpeg
                is GarmentSource.Remote -> productPageRepository.downloadImage(garment.imageUrl).getOrThrow().bytes
                is GarmentSource.Local -> withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(garment.uri)?.use { it.readBytes() }
                        ?: error(MSG_GARMENT_UNREADABLE)
                }
            }
        }
    }

    internal fun tryOnWithMyClothes(loadPhoto: suspend () -> ByteArray) {
        val category = _candidateCategory.value ?: return
        if (_isPreparingCandidate.value) return
        viewModelScope.launch {
            _isPreparingCandidate.value = true
            runCatching { loadPhoto() }
                .onSuccess { bytes ->
                    val name = _garmentDesc.value.ifBlank { category.label }
                    val candidate = CandidateGarment(bytes, category, name, CandidateOrigin.FITTING)
                    outfitHandoff.put(OutfitTryOnStart(pieces = emptyList(), situation = null, candidate = candidate))
                    _openOutfitTryOn.value = true
                }
                .onFailure { _errorMessage.value = it.message ?: MSG_GARMENT_UNREADABLE }
            _isPreparingCandidate.value = false
        }
    }

    fun onOutfitTryOnOpened() {
        _openOutfitTryOn.value = false
    }

    /** FR-18: puts a photo handed over from the purchase check result into the garment slot. */
    fun takeHandedOffGarment() {
        val handed = garmentHandoff.take() ?: return
        _garment.value = GarmentSource.Photo(handed.jpeg)
        _garmentDesc.value = handed.description
        _result.value = null
    }

    // 가상 피팅 사진 전송 동의 여부 (null = 아직 확인 전). 서버가 최종 판단(미동의면 403)하고, 앱은 첫 사용 때 동의 화면을 띄움
    private val _hasConsent = MutableStateFlow<Boolean?>(null)
    val hasConsent = _hasConsent.asStateFlow()

    private val _showConsentDialog = MutableStateFlow(false)
    val showConsentDialog = _showConsentDialog.asStateFlow()

    private val _isSavingConsent = MutableStateFlow(false)
    val isSavingConsent = _isSavingConsent.asStateFlow()

    // FR-37: successful fittings left this week (null = not loaded yet or unknown → start stays enabled)
    private val _remainingThisWeek = MutableStateFlow<Int?>(null)
    val remainingThisWeek = _remainingThisWeek.asStateFlow()

    // 화면에 들어올 때마다 — 마이 탭에서 철회했을 수 있으므로.
    // FR-37: 옛 안내문(Hugging Face)에만 동의한 사용자는 서버가 vtonConsentAt을 null로 줘서 동의 화면이 다시 뜬다
    fun refreshConsent() {
        viewModelScope.launch {
            authRepository.getMyProfile().onSuccess { _hasConsent.value = it.vtonConsentAt != null }
        }
    }

    /** FR-37: '이번 주 남은 피팅 N회' when the screen opens. */
    fun refreshQuota() {
        viewModelScope.launch {
            vtonRepository.remainingThisWeek().onSuccess { _remainingThisWeek.value = it }
        }
    }

    /** "가상 피팅 시작": 이번 주 횟수를 다 썼으면 안내, 동의했으면 바로 진행, 아니면(또는 확인 전이면) 동의 화면 */
    fun requestTryOn(context: Context) {
        requestTryOn { tryOn(context) }
    }

    internal fun requestTryOn(start: () -> Unit) {
        when {
            _remainingThisWeek.value == 0 -> _errorMessage.value = FittingCopy.MSG_WEEKLY_LIMIT
            _hasConsent.value == true -> start()
            else -> _showConsentDialog.value = true
        }
    }

    fun dismissConsent() { _showConsentDialog.value = false }

    fun agreeAndTryOn(context: Context) {
        agreeAndThen { tryOn(context) }
    }

    internal fun agreeAndThen(next: () -> Unit) {
        viewModelScope.launch {
            _isSavingConsent.value = true
            authRepository.grantVtonConsent()
                .onSuccess {
                    _hasConsent.value = true
                    _showConsentDialog.value = false
                    next()
                }
                .onFailure { _errorMessage.value = "동의를 저장하지 못했어요. 다시 시도해 주세요." }
            _isSavingConsent.value = false
        }
    }

    private val _productUrl = MutableStateFlow("")
    val productUrl = _productUrl.asStateFlow()

    private val _isExtracting = MutableStateFlow(false)
    val isExtracting = _isExtracting.asStateFlow()

    private val _product = MutableStateFlow<ProductPage?>(null)
    val product = _product.asStateFlow()

    private val _garment = MutableStateFlow<GarmentSource?>(null)
    val garment = _garment.asStateFlow()

    private val _garmentDesc = MutableStateFlow("")
    val garmentDesc = _garmentDesc.asStateFlow()

    private val _personImageUri = MutableStateFlow<Uri?>(null)
    val personImageUri = _personImageUri.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val _result = MutableStateFlow<VtonResult?>(null)
    val result = _result.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    fun setProductUrl(url: String) { _productUrl.value = url }
    fun setPersonImage(uri: Uri) { _personImageUri.value = uri; _result.value = null }
    fun selectRemoteGarment(imageUrl: String) { _garment.value = GarmentSource.Remote(imageUrl); _result.value = null }
    fun setError(message: String) { _errorMessage.value = message }
    fun clearError() { _errorMessage.value = null }

    fun setLocalGarment(uri: Uri) {
        _garment.value = GarmentSource.Local(uri)
        _result.value = null
    }

    fun extract() {
        val url = _productUrl.value
        if (url.isBlank()) {
            _errorMessage.value = "쇼핑몰 상품 페이지 주소를 입력해주세요."
            return
        }
        viewModelScope.launch {
            _isExtracting.value = true
            productPageRepository.fetchProductPage(url)
                .onSuccess(::showProduct)
                .onFailure { _errorMessage.value = it.message ?: "상품 정보를 불러오지 못했어요." }
            _isExtracting.value = false
        }
    }

    internal fun showProduct(page: ProductPage) {
        _product.value = page
        // 첫 후보(대개 og:image 대표 사진)를 기본 선택
        _garment.value = GarmentSource.Remote(page.imageUrls.first())
        _garmentDesc.value = page.title.orEmpty()
        // FR-49: '이 옷은' preselected from the title words
        _candidateCategory.value = CandidateKind.fromTitle(page.title)
        _result.value = null
    }

    fun tryOn(context: Context) {
        val personUri = _personImageUri.value
        val garment = _garment.value
        if (personUri == null || garment == null) {
            _errorMessage.value = "전신 사진과 옷 사진을 모두 준비해주세요."
            return
        }

        submit {
            // FR-18: every photo is a compressed JPEG with EXIF rotation applied
            val personPart = uploadParts.person { context.contentResolver.openInputStream(personUri) }
            val garmentPart = when (garment) {
                is GarmentSource.Local -> uploadParts.garment { context.contentResolver.openInputStream(garment.uri) }
                is GarmentSource.Photo -> uploadParts.compressedGarment(garment.jpeg)
                is GarmentSource.Remote ->
                    uploadParts.garment(productPageRepository.downloadImage(garment.imageUrl).getOrThrow().bytes)
            }
            VtonParts(personPart, garmentPart, _garmentDesc.value.toRequestBody("text/plain".toMediaType()))
        }
    }

    internal fun submit(buildParts: suspend () -> VtonParts) {
        viewModelScope.launch {
            _isProcessing.value = true
            runCatching {
                val parts = buildParts()
                vtonRepository.tryOn(parts.person, parts.garment, parts.description).getOrThrow()
            }.onSuccess {
                _result.value = it
                it.remainingThisWeek?.let { remaining -> _remainingThisWeek.value = remaining }
            }.onFailure(::onTryOnFailure)
            _isProcessing.value = false
        }
    }

    private fun onTryOnFailure(e: Throwable) {
        when (e.httpStatus) {
            // 다른 기기에서 철회했거나, 동의 정보가 없거나, 옛 안내문에만 동의한 경우(FR-37) — 동의 화면을 다시 띄움
            HTTP_FORBIDDEN -> {
                _hasConsent.value = false
                _showConsentDialog.value = true
            }
            // FR-37: 429 VTON_WEEKLY_LIMIT — the only 429 of /api/vton
            HTTP_TOO_MANY -> {
                _remainingThisWeek.value = 0
                _errorMessage.value = FittingCopy.MSG_WEEKLY_LIMIT
            }
            else -> _errorMessage.value = e.message ?: "가상 피팅에 실패했어요."
        }
    }

    private companion object {
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY = 429
        const val MSG_GARMENT_UNREADABLE = "옷 사진을 읽지 못했어요. 다른 사진을 골라 주세요."
    }
}
