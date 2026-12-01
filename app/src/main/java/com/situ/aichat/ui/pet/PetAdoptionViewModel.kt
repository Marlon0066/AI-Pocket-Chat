package com.situ.aichat.ui.pet

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.model.relationshipQuality
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.pet.PetAdoptionRules
import com.situ.aichat.pet.PetFactory
import com.situ.aichat.pet.PetSpecies
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 宠物领养页状态（角色名、奇幻灵宠解锁资格与防重入闩锁）。 */
data class PetAdoptionUiState(
    val characterName: String = "",
    val canChooseFantasy: Boolean = false,
    val adopting: Boolean = false,
)

/**
 * 宠物领养 VM（卷二 3 步温暖迎新仪式）：载入角色名与奇幻灵宠透明解锁资格，
 * 建宠严格保留所选物种与合法毛色并写入首条共同领养欢迎纸条；带双击与重入保护。
 */
@HiltViewModel
class PetAdoptionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val petRepository: PetRepository,
    private val characterRepository: CharacterRepository,
    private val messageDao: MessageDao,
) : ViewModel() {

    val characterUuid: String = savedStateHandle.get<String>(ARG_CHARACTER_UUID) ?: ""

    private val _state = MutableStateFlow(PetAdoptionUiState())
    val state: StateFlow<PetAdoptionUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val character = characterRepository.get(characterUuid) ?: return@launch
            val msgCount = messageDao.countAllForCharacter(characterUuid)
            val fantasyOk = PetAdoptionRules.canChooseFantasySpecies(
                rq = character.relationshipQuality,
                creationDate = character.creationDate,
                messageCount = msgCount,
            )
            _state.update { it.copy(characterName = character.name, canChooseFantasy = fantasyOk) }
        }
    }

    fun adopt(
        name: String,
        species: PetSpecies,
        coatId: String = "",
        onDone: () -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || _state.value.adopting) return
        _state.update { it.copy(adopting = true) }
        viewModelScope.launch {
            try {
                if (petRepository.getForCharacter(characterUuid) == null) {
                    val created = PetFactory.createAdoptedPet(
                        name = trimmed,
                        selectedSpecies = species,
                        characterUuid = characterUuid,
                        selectedCoatId = coatId,
                        characterName = _state.value.characterName,
                    )
                    petRepository.upsert(created)
                }
                onDone()
            } finally {
                _state.update { it.copy(adopting = false) }
            }
        }
    }

    companion object {
        const val ARG_CHARACTER_UUID = "characterUuid"
    }
}
