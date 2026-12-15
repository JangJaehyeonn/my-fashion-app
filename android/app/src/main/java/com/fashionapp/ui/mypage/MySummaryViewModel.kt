package com.fashionapp.ui.mypage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.PurchaseDecision
import com.fashionapp.data.model.PurchaseRecord
import com.fashionapp.data.repository.PurchaseCheckRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.common.NetworkErrors
import com.fashionapp.ui.purchase.PurchaseResultFormatter.won
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** FR-20 my tab "이번 달" cells; null = the server value could not be loaded ("—"). */
data class MonthSummaryUi(
    val wearText: String? = null,
    val checkText: String? = null,
    val plusText: String? = null
)

/** FR-20 one row of "살까 말까로 산 옷". [unworn] rows show [costText] in the accent brown. */
data class BoughtRow(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val costText: String,
    val unworn: Boolean
)

/** FR-20: this month's summary and the pieces bought through 살까 말까, all from server values. */
@HiltViewModel
class MySummaryViewModel @Inject constructor(
    private val wearRepository: WearRepository,
    private val purchaseCheckRepository: PurchaseCheckRepository
) : ViewModel() {

    private val _summary = MutableStateFlow(MonthSummaryUi())
    val summary = _summary.asStateFlow()

    private val _bought = MutableStateFlow<List<BoughtRow>>(emptyList())
    val bought = _bought.asStateFlow()

    // FR-39: a month cell has never loaded because its request failed; the row becomes a notice with "다시 시도"
    private val _failed = MutableStateFlow(false)
    val failed = _failed.asStateFlow()

    // FR-39 (#173): notice text while failed (connection, server or the generic wording)
    private val _notice = MutableStateFlow(MSG_LOAD_FAILED)
    val notice = _notice.asStateFlow()

    /** Called whenever the my tab shows. A failed part keeps its previous value. */
    fun load() {
        viewModelScope.launch {
            val wear = async { wearRepository.getSummary() }
            val purchase = async { purchaseCheckRepository.summary() }
            val history = async { purchaseCheckRepository.history() }
            val wearResult = wear.await()
            val purchaseResult = purchase.await()
            val current = _summary.value
            val next = MonthSummaryUi(
                wearText = wearResult.getOrNull()?.let { "${it.monthCount}회" } ?: current.wearText,
                checkText = purchaseResult.getOrNull()?.let { "${it.monthCount}회" } ?: current.checkText,
                plusText = purchaseResult.getOrNull()?.let { "+${it.monthPlus}개" } ?: current.plusText
            )
            _summary.value = next
            (wearResult.exceptionOrNull() ?: purchaseResult.exceptionOrNull())
                ?.let { _notice.value = NetworkErrors.messageOf(it, MSG_LOAD_FAILED) }
            _failed.value = next.wearText == null || next.checkText == null || next.plusText == null
            history.await().onSuccess { records -> _bought.value = records.mapNotNull(::toBoughtRow) }
        }
    }

    /** FR-39: back to the app on the my tab; reload only after a failure. */
    fun onResume() {
        if (_failed.value) load()
    }

    companion object {
        const val MSG_UNWORN = "아직 안 입었어요"
        const val MSG_LOAD_FAILED = "이번 달 요약을 불러오지 못했어요"

        /** Bought pieces that still exist (the server sends wearCount only for those). */
        fun toBoughtRow(record: PurchaseRecord): BoughtRow? {
            if (record.decision != PurchaseDecision.BOUGHT) return null
            val wears = record.wearCount ?: return null
            return BoughtRow(
                id = record.id,
                name = record.name ?: "이름 없는 옷",
                imageUrl = record.imageUrl,
                costText = costText(record.expectedCostPerWear, record.currentCostPerWear, wears),
                unworn = wears == 0
            )
        }

        fun costText(expected: Long?, current: Long?, wears: Int): String = when {
            wears == 0 -> MSG_UNWORN
            expected != null && current != null -> "예상 1회 ${won(expected)} → 지금 1회 ${won(current)}"
            current != null -> "지금 1회 ${won(current)} · 착용 ${wears}회"
            else -> "착용 ${wears}회"
        }
    }
}
