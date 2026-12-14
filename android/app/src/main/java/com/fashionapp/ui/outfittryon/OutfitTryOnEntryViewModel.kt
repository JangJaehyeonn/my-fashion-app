package com.fashionapp.ui.outfittryon

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.Situation
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.OutfitTryOnStart
import com.fashionapp.data.repository.VtonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FR-45 entry on the outfit (home) tab: "이번 주 내 사진 입어보기 N / 3회 남음" under the look card buttons, and
 * "아바타에 입혀보기" handing the look to the outfit try-on screen. FR-47: with an avatar the line shows the avatar
 * count ("이번 주 아바타 입혀보기 N / 20회 남음"), since trying on goes to the avatar first.
 */
@HiltViewModel
class OutfitTryOnEntryViewModel @Inject constructor(
    private val vtonRepository: VtonRepository,
    private val handoff: OutfitTryOnHandoff,
    private val avatarRepository: AvatarRepository
) : ViewModel() {

    // null = not loaded or unknown (the line is hidden)
    private val _remainingThisWeek = MutableStateFlow<Int?>(null)
    val remainingThisWeek = _remainingThisWeek.asStateFlow()
    private val _weeklyLine = MutableStateFlow<String?>(null)
    val weeklyLineText = _weeklyLine.asStateFlow()

    /** Every time the tab shows: a fitting made on the try-on screen changes the count. */
    fun refresh() {
        viewModelScope.launch {
            val hasAvatar = avatarRepository.get().getOrNull() != null
            vtonRepository.quota().onSuccess { quota ->
                _remainingThisWeek.value = quota.remainingThisWeek
                _weeklyLine.value = if (hasAvatar) {
                    quota.avatarRemainingThisWeek?.let(OutfitTryOnCopy::avatarWeeklyLine)
                } else {
                    quota.remainingThisWeek?.let(OutfitTryOnCopy::weeklyLine)
                }
            }
        }
    }

    /** "아바타에 입혀보기": the look's outer, top, bottom and shoes go to the try-on screen as they are. */
    fun open(items: List<Clothes>, situation: Situation?) {
        handoff.put(OutfitTryOnStart(items, situation))
    }

    fun weeklyLine(): String? = _weeklyLine.value
}
