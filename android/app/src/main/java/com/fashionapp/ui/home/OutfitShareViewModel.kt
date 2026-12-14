package com.fashionapp.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.model.Situation
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.data.repository.ShareCardReporter
import com.fashionapp.data.repository.VtonRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.fitting.FittingCopy
import com.fashionapp.ui.outfittryon.OutfitBoardMaker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
 * FR-48: [collage] is the FR-43 card and [avatarContent] the avatar meme card once made; [content] is the one shown.
 */
data class ShareSheet(
    val content: OutfitShareContent,
    val defaultTitle: String,
    val titleInput: String,
    val ratio: ShareRatio,
    /** Week card only; null for a situation card. */
    val recordedDays: Int?,
    /** The user has an avatar, so "아바타로" can be offered. */
    val avatarAvailable: Boolean = false,
    val collage: OutfitShareContent = content,
    val avatarContent: OutfitShareContent? = null,
    /** Avatar fittings in progress ("아바타가 옷 갈아입는 중 k / M"). */
    val progress: AvatarProgress? = null,
    /** "이번 주 아바타 입혀보기가 N회 남아…" dialog before starting. */
    val shortage: AvatarShortage? = null
) {
    val effectiveTitle: String get() = titleInput.ifBlank { defaultTitle }

    /** "아바타로" is offered for FR-43 cards (not for the FR-45 try-on card, which already shows a result). */
    val canUseAvatar: Boolean
        get() = avatarAvailable && (collage as? OutfitShareContent.Situation)?.photo == null

    val isMakingAvatar: Boolean get() = progress != null || shortage != null
}

data class OutfitShareState(
    val sheet: ShareSheet? = null,
    val loadingWeek: Boolean = false,
    /** Snackbar line: the "N일 더 기록하면" guide or a failure. */
    val message: String? = null
)

/** How one avatar fitting ended. [Stop] ends the whole run (the rest of the days are not tried). */
private sealed interface AvatarFit {
    data class Done(val imageUrl: String) : AvatarFit
    data object Failed : AvatarFit
    data class Stop(val status: Int) : AvatarFit
}

/**
 * FR-43: weekly and situation outfit share cards on the outfit (home) tab.
 * The card is drawn on the device and handed to the share sheet (same as FR-33); nothing is uploaded.
 * FR-48: the same cards with the user's avatar wearing each outfit, made with the FR-47 avatar fitting
 * (one call per recorded day, reused on the server when the same outfit was fitted before).
 */
@HiltViewModel
class OutfitShareViewModel @Inject constructor(
    private val wearRepository: WearRepository,
    private val reporter: ShareCardReporter,
    private val clock: Clock,
    private val avatarRepository: AvatarRepository,
    private val vtonRepository: VtonRepository,
    private val boardMaker: OutfitBoardMaker
) : ViewModel() {

    private val _state = MutableStateFlow(OutfitShareState())
    val state = _state.asStateFlow()

    private var avatarJob: Job? = null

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
                        loadAvatar()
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
        viewModelScope.launch { loadAvatar() }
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

    fun dismissSheet() {
        avatarJob?.cancel()
        _state.update { it.copy(sheet = null) }
    }

    /** The share sheet opened: records SHARE_CARD_CREATED (kind, ratio, recordedDays only) and closes the size sheet. */
    fun onShared() {
        val sheet = _state.value.sheet ?: return
        _state.update { it.copy(sheet = null) }
        val event = OutfitShareFormatter.event(sheet.content.kind, sheet.ratio, sheet.recordedDays)
        viewModelScope.launch { reporter.report(event) }
    }

    fun onShareFailed() = _state.update { it.copy(message = MSG_SHARE_FAILED) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    // ---- FR-48 avatar meme cards ----

    /** "코디 그림": back to the FR-43 card. */
    fun chooseCollage() = updateSheet { it.copy(content = it.collage.withTitle(it.effectiveTitle)) }

    /** "아바타로 만들기" / "아바타로": shows the avatar card, making it first when needed. */
    fun chooseAvatar() {
        val sheet = _state.value.sheet ?: return
        if (!sheet.canUseAvatar || sheet.isMakingAvatar) return
        val made = sheet.avatarContent
        if (made != null) {
            updateSheet { it.copy(content = made.withTitle(it.effectiveTitle)) }
            return
        }
        when (val collage = sheet.collage) {
            is OutfitShareContent.Week -> planWeek(collage)
            is OutfitShareContent.Situation -> makeSituation(collage)
        }
    }

    /** "그만큼 만들기": makes avatars for as many days as fittings are left; the other days keep their collage. */
    fun confirmShortage() {
        val sheet = _state.value.sheet ?: return
        val shortage = sheet.shortage ?: return
        val collage = sheet.collage as? OutfitShareContent.Week ?: return
        updateSheet { it.copy(shortage = null) }
        avatarJob = viewModelScope.launch { makeWeek(collage, shortage.remaining) }
    }

    /** "코디 그림 카드로": no avatars, the FR-43 card stays. */
    fun declineShortage() = updateSheet { it.copy(shortage = null) }

    /** Checks the fittings left first: too few asks before starting, none tells the weekly limit. */
    private fun planWeek(collage: OutfitShareContent.Week) {
        val days = collage.cells.size
        updateSheet { it.copy(progress = AvatarProgress(0, days)) }
        avatarJob = viewModelScope.launch {
            val remaining = vtonRepository.quota().getOrNull()?.avatarRemainingThisWeek
            val toMake = AvatarMemeFormatter.daysToMake(days, remaining)
            when {
                toMake == 0 -> {
                    updateSheet { it.copy(progress = null) }
                    _state.update { it.copy(message = FittingCopy.MSG_WEEKLY_LIMIT) }
                }
                toMake < days -> updateSheet { it.copy(progress = null, shortage = AvatarShortage(toMake, days)) }
                else -> makeWeek(collage, days)
            }
        }
    }

    /** Fits the avatar day by day (first [limit] recorded days); a failed day keeps its collage. */
    private suspend fun makeWeek(collage: OutfitShareContent.Week, limit: Int) {
        updateSheet { it.copy(progress = AvatarProgress(0, limit)) }
        val photos = mutableListOf<String?>()
        var stop: AvatarFit.Stop? = null
        for ((index, cell) in collage.cells.withIndex()) {
            if (index >= limit || stop != null) {
                photos += null
                continue
            }
            val fit = fitAvatar(cell.pieces)
            photos += (fit as? AvatarFit.Done)?.imageUrl
            stop = fit as? AvatarFit.Stop
            updateSheet { it.copy(progress = AvatarProgress(index + 1, limit)) }
        }
        val aborted = stop?.takeIf { it.status != HTTP_TOO_MANY }
        when {
            aborted != null -> onStopped(aborted)
            photos.all { it == null } -> onAvatarFailed(stop)
            else -> showAvatar(AvatarMemeFormatter.week(collage, photos))
        }
    }

    private fun makeSituation(collage: OutfitShareContent.Situation) {
        updateSheet { it.copy(progress = AvatarProgress(0, 1)) }
        avatarJob = viewModelScope.launch {
            when (val fit = fitAvatar(collage.pieces)) {
                is AvatarFit.Done -> showAvatar(AvatarMemeFormatter.situation(collage, fit.imageUrl))
                is AvatarFit.Stop -> onStopped(fit)
                AvatarFit.Failed -> onAvatarFailed(null)
            }
        }
    }

    /** One FR-47 avatar fitting with the first outer, top, bottom and shoes of [pieces]. */
    private suspend fun fitAvatar(pieces: List<CollagePiece>): AvatarFit {
        val worn = AvatarMemeFormatter.wearablePieces(pieces)
        if (worn.isEmpty()) return AvatarFit.Failed
        val result = runCatching {
            vtonRepository.tryOnAvatarOutfit(boardMaker.png(worn), worn.map { it.key }).getOrThrow()
        }
        currentCoroutineContext().ensureActive()
        return result.fold(
            onSuccess = { AvatarFit.Done(it.resultImageUrl) },
            // 403 consent, 404 no avatar, 429 weekly limit end the run; anything else fails this day only
            onFailure = { e ->
                e.httpStatus?.takeIf { it in STOP_STATUSES }?.let { AvatarFit.Stop(it) } ?: AvatarFit.Failed
            }
        )
    }

    private fun showAvatar(made: OutfitShareContent) = updateSheet {
        it.copy(progress = null, avatarContent = made, content = made.withTitle(it.effectiveTitle))
    }

    /** Consent missing (403) or the avatar removed (404): the FR-43 card stays. */
    private fun onStopped(stop: AvatarFit.Stop) {
        if (stop.status == HTTP_TOO_MANY) return onAvatarFailed(stop)
        val gone = stop.status == HTTP_NOT_FOUND
        updateSheet { it.copy(progress = null, avatarAvailable = it.avatarAvailable && !gone) }
        _state.update { it.copy(message = if (gone) MSG_AVATAR_GONE else MSG_AVATAR_CONSENT) }
    }

    private fun onAvatarFailed(stop: AvatarFit.Stop?) {
        updateSheet { it.copy(progress = null) }
        val message = if (stop?.status == HTTP_TOO_MANY) FittingCopy.MSG_WEEKLY_LIMIT else MSG_AVATAR_FAILED
        _state.update { it.copy(message = message) }
    }

    private suspend fun loadAvatar() {
        val has = avatarRepository.get().getOrNull() != null
        updateSheet { it.copy(avatarAvailable = has) }
    }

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
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TOO_MANY = 429
        private val STOP_STATUSES = setOf(HTTP_FORBIDDEN, HTTP_NOT_FOUND, HTTP_TOO_MANY)
        const val MSG_WEEK_FAILED = "이번 주 착용 기록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요."
        const val MSG_SHARE_FAILED = "공유 카드를 만들지 못했어요. 잠시 후 다시 시도해 주세요."
        const val MSG_AVATAR_FAILED = "아바타 카드를 만들지 못했어요. 코디 그림 카드로 공유할 수 있어요."
        const val MSG_AVATAR_CONSENT =
            "아바타 입혀보기에는 가상 피팅 동의가 필요해요. 코디 탭 '아바타에 입혀보기'에서 동의한 뒤 다시 해 주세요."
        const val MSG_AVATAR_GONE = "아바타가 없어요. 마이 탭 '내 아바타'에서 만들어 주세요."
    }
}
