package com.fashionapp.ui.shopping

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.PurchaseDecision
import com.fashionapp.data.model.PurchaseRecord
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.PurchaseCheckRepository
import com.fashionapp.ui.common.ComboHint
import com.fashionapp.ui.common.NetworkErrors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeParseException
import javax.inject.Inject

/** Result badge of a recent check: bought = black, skipped = light beige. Undecided checks have no badge. */
enum class ResultBadge(val label: String) {
    BOUGHT("샀어요"), SKIPPED("안 샀어요")
}

/** One row of the recent purchase check list (FR-16). */
data class RecentCheckRow(
    val id: String,
    val title: String,
    val category: ClothesCategory?,
    /** Only bought checks keep a photo; the others show a category icon. */
    val photoUrl: String?,
    val subtitle: String,
    val badge: ResultBadge?,
    val plusText: String?
)

data class ShoppingHomeState(
    val isLoading: Boolean = false,
    val closetCount: Int? = null,
    val comboCount: Int? = null,
    /** FR-42: TOP/BOTTOM/SHOES the closet has none of (server summary). */
    val missingForCombo: List<ClothesCategory> = emptyList(),
    val recentChecks: List<RecentCheckRow> = emptyList(),
    val errorMessage: String? = null,
    /** FR-39: the closet size or combo count has never loaded because the request failed (not "0"). */
    val summaryFailed: Boolean = false,
    /** FR-39: the recent checks have never loaded because the request failed (not "no checks"). */
    val historyFailed: Boolean = false,
    val historyLoaded: Boolean = false,
    /** FR-39 (#173): notice texts while [summaryFailed] / [historyFailed] (connection, server or the generic wording). */
    val summaryNotice: String = ShoppingViewModel.MSG_SUMMARY_FAILED,
    val historyNotice: String = ShoppingViewModel.MSG_HISTORY_FAILED
) {
    /** FR-39: something failed and is shown as a notice; the tab reloads when it shows again. */
    val hasFailure: Boolean
        get() = summaryFailed || historyFailed

    /**
     * FR-42: capture, gallery and product URL buttons are enabled only when the closet already makes a combo
     * (same rule as the backend purchase check, PurchaseCheckService.MIN_CLOSET_COMBOS).
     */
    val canCompare: Boolean
        get() = comboCount != null && comboCount > 0

    val showClosetGuide: Boolean
        get() = closetCount != null && comboCount == 0

    /** FR-42 "신발을 1벌 등록하면 비교할 수 있어요": only the missing kinds are named (FR-39 wording). */
    val closetGuideText: String
        get() = ComboHint.compareGuide(missingForCombo)
}

@HiltViewModel
class ShoppingViewModel @Inject constructor(
    private val clothesRepository: ClothesRepository,
    private val purchaseCheckRepository: PurchaseCheckRepository,
    private val zoneId: ZoneId
) : ViewModel() {

    private val _state = MutableStateFlow(ShoppingHomeState())
    val state = _state.asStateFlow()

    /** Loads closet size, combo count and recent checks together. A failed part keeps its previous value. */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val clothes = async { clothesRepository.getMyClothes() }
            val summary = async { clothesRepository.getSummary() }
            val history = async { purchaseCheckRepository.history() }
            val clothesResult = clothes.await()
            val summaryResult = summary.await()
            val historyResult = history.await()
            // FR-39 (#173): the error body can be read once, so each failure's wording is worked out once here
            val summaryReason = (clothesResult.exceptionOrNull() ?: summaryResult.exceptionOrNull())
                ?.let { NetworkErrors.messageOf(it, MSG_SUMMARY_FAILED) }
            val historyReason = historyResult.exceptionOrNull()?.let { NetworkErrors.messageOf(it, MSG_HISTORY_FAILED) }
            _state.update { current ->
                val closetCount = clothesResult.getOrNull()?.size ?: current.closetCount
                val comboCount = summaryResult.getOrNull()?.comboCount ?: current.comboCount
                val historyLoaded = current.historyLoaded || historyResult.isSuccess
                current.copy(
                    isLoading = false,
                    closetCount = closetCount,
                    comboCount = comboCount,
                    missingForCombo = summaryResult.getOrNull()?.missing ?: current.missingForCombo,
                    recentChecks = historyResult.getOrNull()?.map { toRow(it) } ?: current.recentChecks,
                    errorMessage = toastOf(summaryReason, historyReason),
                    summaryFailed = closetCount == null || comboCount == null,
                    historyFailed = !historyLoaded,
                    historyLoaded = historyLoaded,
                    summaryNotice = summaryReason ?: MSG_SUMMARY_FAILED,
                    historyNotice = historyReason ?: MSG_HISTORY_FAILED
                )
            }
        }
    }

    /** FR-39: back to the app on the shopping tab; reload only after a failure. */
    fun onResume() {
        if (_state.value.hasFailure && !_state.value.isLoading) load()
    }

    fun clearError() = _state.update { it.copy(errorMessage = null) }

    /** Toast after a load: the connection or server wording when that was the cause, else the generic line. */
    private fun toastOf(vararg reasons: String?): String? {
        val failed = reasons.filterNotNull()
        if (failed.isEmpty()) return null
        return failed.firstOrNull { it == NetworkErrors.MSG_NETWORK || it == NetworkErrors.MSG_SERVER } ?: MSG_LOAD_FAILED
    }

    private fun toRow(record: PurchaseRecord): RecentCheckRow {
        val bought = record.decision == PurchaseDecision.BOUGHT
        return RecentCheckRow(
            id = record.id,
            title = record.name?.takeIf { it.isNotBlank() } ?: record.category?.label ?: DEFAULT_TITLE,
            category = record.category,
            photoUrl = if (bought) record.imageUrl else null,
            subtitle = listOfNotNull(dateText(record.createdAt), record.verdict?.label).joinToString(" · "),
            badge = when (record.decision) {
                PurchaseDecision.BOUGHT -> ResultBadge.BOUGHT
                PurchaseDecision.SKIPPED -> ResultBadge.SKIPPED
                else -> null
            },
            plusText = record.plus?.let { "+$it" }
        )
    }

    private fun dateText(createdAt: String?): String? {
        if (createdAt == null) return null
        return try {
            val date = Instant.parse(createdAt).atZone(zoneId).toLocalDate()
            "${date.monthValue}월 ${date.dayOfMonth}일"
        } catch (e: DateTimeParseException) {
            null
        }
    }

    companion object {
        const val MSG_LOAD_FAILED = "비교 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요."
        const val MSG_SUMMARY_FAILED = "옷장 요약을 불러오지 못했어요"
        const val MSG_HISTORY_FAILED = "최근 판정을 불러오지 못했어요"
        private const val DEFAULT_TITLE = "옷"
    }
}
