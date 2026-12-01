package com.situ.aichat.ui.pet

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.economy.CurrencyService
import com.situ.aichat.pet.PetEquipSlot
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCatalog
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetItemKind
import com.situ.aichat.pet.PetShopService
import com.situ.aichat.pet.species
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * 宠物商店 VM（💰 钱路不变：购买严格仅经 [PetShopService.purchase]）：
 * 响应式余额 + 宠物（3 分类过滤：零食/装扮/摆件）+ 纯内存临时 3D 试穿态 [previewOverrides]（绝不写库）。
 */
@HiltViewModel
class PetShopViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val petRepository: PetRepository,
    private val petShopService: PetShopService,
    currencyService: CurrencyService,
) : ViewModel() {

    val characterUuid: String = savedStateHandle.get<String>(ARG_CHARACTER_UUID) ?: ""

    val balance: StateFlow<Int> = currencyService.observeUserCoinBalance()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pet: StateFlow<CharacterPetEntity?> = petRepository.observeForCharacter(characterUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selectedCategory = MutableStateFlow(PetItemCategory.FOOD)
    val selectedCategory: StateFlow<PetItemCategory> = _selectedCategory.asStateFlow()

    private val _previewOverrides = MutableStateFlow(PetTryOnOverrides())
    val previewOverrides: StateFlow<PetTryOnOverrides> = _previewOverrides.asStateFlow()

    fun selectCategory(category: PetItemCategory) {
        _selectedCategory.value = category
    }

    /** 切换某件装扮/摆件的临时 3D 试穿（纯内存态，再次点击同件则取消该槽试穿）。 */
    fun togglePreview(item: PetItem) {
        if (item.kind != PetItemKind.EQUIPPABLE) return
        val slot = item.equipSlot ?: return
        val key = item.meshKey ?: return
        _previewOverrides.update { cur ->
            val alreadyOn = cur.isPreviewing(item)
            val next = when (slot) {
                PetEquipSlot.HEAD -> cur.copy(headAccId = if (alreadyOn) null else key)
                PetEquipSlot.NECK -> cur.copy(neckAccId = if (alreadyOn) null else key)
                PetEquipSlot.BACK -> cur.copy(backAccId = if (alreadyOn) null else key)
                PetEquipSlot.PROP -> cur.copy(propAccId = if (alreadyOn) null else key)
            }
            val label = when {
                !alreadyOn -> item.name
                next.hasAny -> next.lastPreviewItemName()
                else -> null
            }
            next.copy(previewingItemName = label)
        }
    }

    /** 复位全部临时试穿，恢复宠物真实穿着。 */
    fun resetPreview() {
        _previewOverrides.value = PetTryOnOverrides()
    }

    /** 按物种 + 分类过滤、按价格升序。 */
    fun displayedItems(pet: CharacterPetEntity?, category: PetItemCategory): List<PetItem> {
        val species = pet?.species ?: return emptyList()
        return PetItemCatalog.items(species).filter { it.category == category }.sortedBy { it.price }
    }

    /** 💰 扣币 + 入库（原子，唯一入口 [PetShopService.purchase]）。无宠物 → PetNotFound。 */
    suspend fun purchase(item: PetItem): PetShopService.PurchaseOutcome {
        val p = pet.value ?: return PetShopService.PurchaseOutcome.PetNotFound
        return petShopService.purchase(item, p.uuid)
    }

    private fun PetTryOnOverrides.lastPreviewItemName(): String? {
        headAccId?.let { PetItemCatalog.findBySlotAndMesh(PetEquipSlot.HEAD, it)?.let { item -> return item.name } }
        neckAccId?.let { PetItemCatalog.findBySlotAndMesh(PetEquipSlot.NECK, it)?.let { item -> return item.name } }
        backAccId?.let { PetItemCatalog.findBySlotAndMesh(PetEquipSlot.BACK, it)?.let { item -> return item.name } }
        propAccId?.let { PetItemCatalog.findBySlotAndMesh(PetEquipSlot.PROP, it)?.let { item -> return item.name } }
        return null
    }

    companion object {
        const val ARG_CHARACTER_UUID = "characterUuid"
    }
}
