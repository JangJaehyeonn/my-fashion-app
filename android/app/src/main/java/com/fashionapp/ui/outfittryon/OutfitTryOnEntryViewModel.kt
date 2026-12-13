package com.fashionapp.ui.outfittryon

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.Situation
import com.fashionapp.data.repository.OutfitTryOnHandoff
import com.fashionapp.data.repository.OutfitTryOnStart
import com.fashionapp.data.repository.VtonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FR-45 entry on the outfit (home) tab: "이번 주 입어보기 N / 3회 남음" under the look card buttons, and
 * "이 코디 입어보기" handing the look to the outfit try-on screen.
 */
@HiltViewModel
class OutfitTryOnEntryViewModel @Inject constructor(
    private val vtonRepository: VtonRepository,
    private val handoff: OutfitTryOnHandoff
) : ViewModel() {

    // null = not loaded or unknown (the line is hidden)
    private val _remainingThisWeek = MutableStateFlow<Int?>(null)
    val remainingThisWeek = _remainingThisWeek.asStateFlow()

    /** Every time the tab shows: a fitting made on the try-on screen changes the count. */
    fun refresh() {
        viewModelScope.launch {
            vtonRepository.remainingThisWeek().onSuccess { _remainingThisWeek.value = it }
        }
    }

    /** "이 코디 입어보기": the look's outer, top, bottom and shoes go to the try-on screen as they are. */
    fun open(items: List<Clothes>, situation: Situation?) {
        handoff.put(OutfitTryOnStart(items, situation))
    }

    fun weeklyLine(): String? = _remainingThisWeek.value?.let(OutfitTryOnCopy::weeklyLine)
}
