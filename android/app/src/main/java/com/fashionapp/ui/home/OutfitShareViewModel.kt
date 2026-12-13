package com.fashionapp.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.Situation
import com.fashionapp.data.repository.ShareCardReporter
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.common.CollagePiece
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * FR-43 size sheet: the card being prepared, the title being typed (one line, max 12) and the chosen size.
 * [content] already carries the effective title (the default when the input is blank).
 */
data class ShareSheet(
    val content: OutfitShareContent,
    val defaultTitle: String,
    val titleInput: String,
    val ratio: ShareRatio,
    /** Week card only; null for a situation card. */
    val recordedDays: Int?
)

data class OutfitShareState(
    val sheet: ShareSheet? = null,
    val loadingWeek: Boolean = false,
    /** Snackbar line: the "N일 더 기록하면" guide or a failure. */
    val message: String? = null
)

/**
 * FR-43: weekly and situation outfit share cards on the outfit (home) tab.
 * The card is drawn on the device and handed to the share sheet (same as FR-33); nothing is uploaded.
 */
@HiltViewModel
class OutfitShareViewModel @Inject constructor(
    private val wearRepository: WearRepository,
    private val reporter: ShareCardReporter,
    private val clock: Clock
) : ViewModel() {

    private val _state = MutableStateFlow(OutfitShareState())
    val state = _state.asStateFlow()

    /** '이번 주 코디 공유': loads this Korean week; under 3 recorded days shows the guide instead of the sheet. */
    fun openWeek() {
        if (_state.value.loadingWeek) return
        _state.update { it.copy(loadingWeek = true) }
        viewModelScope.launch {
            wearRepository.getWeek(today().toString())
                .onSuccess { week ->
                    if (OutfitShareFormatter.canMakeWeekCard(week.recordedDays)) {
                        val content = OutfitShareFormatter.week(week)
                        _state.update { it.copy(sheet = sheetOf(content, week.recordedDays)) }
                    } else {
                        _state.update { it.copy(message = OutfitShareFormatter.weekGuide(week.recordedDays)) }
                    }
                }
                .onFailure { _state.update { it.copy(message = MSG_WEEK_FAILED) } }
            _state.update { it.copy(loadingWeek = false) }
        }
    }

    /** Share icon on a recommended look card. */
    fun openSituation(look: LookCard, situation: Situation) {
        if (look.items.isEmpty()) return
        _state.update { it.copy(sheet = sheetOf(OutfitShareFormatter.situation(look, situation), null)) }
    }

    /** FR-45 "공유 카드로" on the outfit try-on result. */
    fun openTryOn(pieces: List<CollagePiece>, resultImageUrl: String, situation: Situation?) {
        if (pieces.isEmpty()) return
        _state.update { it.copy(sheet = sheetOf(OutfitShareFormatter.tryOn(pieces, resultImageUrl, situation), null)) }
    }

    fun setTitle(input: String) = updateSheet { sheet ->
        val cleaned = OutfitShareFormatter.cleanTitle(input)
        sheet.copy(titleInput = cleaned, content = sheet.content.withTitle(cleaned.ifBlank { sheet.defaultTitle }))
    }

    fun selectRatio(ratio: ShareRatio) = updateSheet { it.copy(ratio = ratio) }

    fun dismissSheet() = _state.update { it.copy(sheet = null) }

    /** The share sheet opened: records SHARE_CARD_CREATED (kind, ratio, recordedDays only) and closes the size sheet. */
    fun onShared() {
        val sheet = _state.value.sheet ?: return
        _state.update { it.copy(sheet = null) }
        val event = OutfitShareFormatter.event(sheet.content.kind, sheet.ratio, sheet.recordedDays)
        viewModelScope.launch { reporter.report(event) }
    }

    fun onShareFailed() = _state.update { it.copy(message = MSG_SHARE_FAILED) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun updateSheet(change: (ShareSheet) -> ShareSheet) =
        _state.update { state -> state.sheet?.let { state.copy(sheet = change(it)) } ?: state }

    private fun sheetOf(content: OutfitShareContent, recordedDays: Int?) = ShareSheet(
        content = content,
        defaultTitle = content.title,
        titleInput = content.title,
        ratio = ShareRatio.FEED,
        recordedDays = recordedDays
    )

    // The server's week is the Korean calendar week
    private fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), KOREA)

    companion object {
        private val KOREA: ZoneId = ZoneId.of("Asia/Seoul")
        const val MSG_WEEK_FAILED = "이번 주 착용 기록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요."
        const val MSG_SHARE_FAILED = "공유 카드를 만들지 못했어요. 잠시 후 다시 시도해 주세요."
    }
}
