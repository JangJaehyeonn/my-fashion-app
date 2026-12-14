package com.fashionapp.ui.avatar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fashionapp.data.model.MyAvatar
import com.fashionapp.data.repository.AvatarRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface MyAvatarState {
    data object Loading : MyAvatarState
    data object None : MyAvatarState
    data object Failed : MyAvatarState
    // removed on this screen; the screen is leaving (not None, which would open the builder)
    data object Deleted : MyAvatarState
    data class Ready(val avatar: MyAvatar) : MyAvatarState
}

/** FR-46 내 아바타 화면 and the my tab row: show, change (back to step 1) and remove. */
@HiltViewModel
class MyAvatarViewModel @Inject constructor(
    private val avatarRepository: AvatarRepository
) : ViewModel() {

    private val _state = MutableStateFlow<MyAvatarState>(MyAvatarState.Loading)
    val state = _state.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun load() {
        viewModelScope.launch {
            avatarRepository.get()
                .onSuccess { _state.value = if (it == null) MyAvatarState.None else MyAvatarState.Ready(it) }
                .onFailure { if (_state.value !is MyAvatarState.Ready) _state.value = MyAvatarState.Failed }
        }
    }

    /** '아바타 지우기' after the confirm dialog: the avatar and its height and weight go away. */
    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            avatarRepository.delete()
                .onSuccess {
                    _state.value = MyAvatarState.Deleted
                    onDeleted()
                }
                .onFailure { _message.value = MSG_DELETE_FAILED }
        }
    }

    fun clearMessage() { _message.value = null }

    companion object {
        const val MENU_LABEL = "내 아바타"
        const val MENU_CREATE = "만들기"
        const val SCREEN_TITLE = "내 아바타"
        const val CHANGE = "체형·얼굴 바꾸기"
        const val DELETE = "아바타 지우기"
        const val DELETE_CONFIRM = "아바타와 키·몸무게를 지울까요?"
        const val MSG_DELETE_FAILED = "아바타를 지우지 못했어요. 잠시 뒤 다시 해 주세요."

        /** Right side of the my tab row: the body sentence, or '만들기' when there is no avatar. */
        fun menuValue(state: MyAvatarState): String? = when (state) {
            is MyAvatarState.Ready -> state.avatar.bodyDescription ?: ""
            MyAvatarState.None, MyAvatarState.Deleted -> MENU_CREATE
            else -> null
        }
    }
}
