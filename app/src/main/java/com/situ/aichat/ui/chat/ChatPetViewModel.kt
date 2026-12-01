package com.situ.aichat.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.notification.NotificationNavigator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 聊天屏独立宠物观测 VM（暖陶与琉璃双脸共用，零触碰 `ChatViewModel` 与 `AIChatApp`）：
 * 实时订阅当前角色的宠物实体，并在用户点击萌宠气泡时经 [NotificationNavigator.requestPet] 直达宠物详情页。
 */
@HiltViewModel
class ChatPetViewModel @Inject constructor(
    private val petRepo: PetRepository,
    private val notificationNavigator: NotificationNavigator,
) : ViewModel() {

    private val characterUuidFlow = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val pet: StateFlow<CharacterPetEntity?> = characterUuidFlow
        .flatMapLatest { uuid ->
            if (uuid.isNullOrBlank()) flowOf(null) else petRepo.observeForCharacter(uuid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun bindCharacter(characterUuid: String?) {
        characterUuidFlow.value = characterUuid
    }

    fun openPetDetail() {
        characterUuidFlow.value?.takeIf { it.isNotBlank() }?.let(notificationNavigator::requestPet)
    }
}
