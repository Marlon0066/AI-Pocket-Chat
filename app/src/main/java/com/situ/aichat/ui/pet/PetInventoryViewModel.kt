package com.situ.aichat.ui.pet

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetInventoryService
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCatalog
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.metadata
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * 宠物背包 VM（卷二 4 槽自由混搭版）：支持零食/装扮/摆件 3 分段、4 槽独立佩戴/摘下与免费内置蘑菇夜灯切换。
 */
@HiltViewModel
class PetInventoryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val petRepository: PetRepository,
    private val petInventoryService: PetInventoryService,
) : ViewModel() {

    val characterUuid: String = savedStateHandle.get<String>(ARG_CHARACTER_UUID) ?: ""

    val pet: StateFlow<CharacterPetEntity?> = petRepository.observeForCharacter(characterUuid)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selectedCategory = MutableStateFlow(PetItemCategory.FOOD)
    val selectedCategory: StateFlow<PetItemCategory> = _selectedCategory.asStateFlow()

    fun selectCategory(category: PetItemCategory) {
        _selectedCategory.value = category
    }

    /** 当前分类下已拥有的物品（按价格升序）。 */
    fun displayedItems(pet: CharacterPetEntity?, category: PetItemCategory): List<PetItem> {
        val owned = pet?.metadata?.petInventory?.owned ?: return emptyList()
        return owned.keys.mapNotNull { PetItemCatalog.find(it) }
            .filter { it.category == category }
            .sortedBy { it.price }
    }

    /** 零食总份数。 */
    fun foodCount(pet: CharacterPetEntity?): Int {
        val inv = pet?.metadata?.petInventory ?: return 0
        return inv.owned.keys.mapNotNull { PetItemCatalog.find(it) }
            .filter { it.category == PetItemCategory.FOOD }
            .sumOf { inv.quantity(it.id) }
    }

    /** 装扮件数。 */
    fun costumeCount(pet: CharacterPetEntity?): Int {
        val owned = pet?.metadata?.petInventory?.owned ?: return 0
        return owned.keys.mapNotNull { PetItemCatalog.find(it) }.count { it.category == PetItemCategory.COSTUME }
    }

    /** 摆件件数（含 1 枚免费内置暖光蘑菇夜灯）。 */
    fun propCount(pet: CharacterPetEntity?): Int {
        val owned = pet?.metadata?.petInventory?.owned ?: emptyMap()
        return 1 + owned.keys.mapNotNull { PetItemCatalog.find(it) }.count { it.category == PetItemCategory.PROP }
    }

    fun countFor(pet: CharacterPetEntity?, category: PetItemCategory): Int = when (category) {
        PetItemCategory.FOOD -> foodCount(pet)
        PetItemCategory.COSTUME -> costumeCount(pet)
        PetItemCategory.PROP -> propCount(pet)
    }

    fun quantityOf(pet: CharacterPetEntity?, itemId: String): Int = pet?.metadata?.petInventory?.quantity(itemId) ?: 0

    /** 按 4 槽单源解析判定指定商品当前是否处于佩戴/摆上状态。 */
    fun isEquipped(pet: CharacterPetEntity?, item: PetItem): Boolean =
        pet != null && PetInventoryService.isItemEquipped(pet, item)

    fun isEquipped(pet: CharacterPetEntity?, itemId: String): Boolean {
        val item = PetItemCatalog.find(itemId) ?: return false
        return isEquipped(pet, item)
    }

    /** 免费内置暖光蘑菇夜灯当前是否处于摆上状态。 */
    fun isStarterLampActive(pet: CharacterPetEntity?): Boolean =
        pet != null && PetAppearanceCatalog.resolve(pet).propAccId == PetInventoryService.STARTER_LAMP_KEY

    suspend fun useConsumable(item: PetItem): PetInventoryService.ConsumeOutcome {
        val p = pet.value ?: return PetInventoryService.ConsumeOutcome.PetNotFound
        return petInventoryService.useConsumable(item, p.uuid)
    }

    /** 4 槽独立佩戴/摘下切换（仅操作该件所属槽，不覆盖其它 3 槽）。 */
    suspend fun toggleEquip(item: PetItem): PetInventoryService.EquipOutcome {
        val p = pet.value ?: return PetInventoryService.EquipOutcome.PetNotFound
        return if (PetInventoryService.isItemEquipped(p, item)) {
            petInventoryService.unequipItem(item, p.uuid)
        } else {
            petInventoryService.equip(item, p.uuid)
        }
    }

    /** 免费切换内置暖光蘑菇夜灯摆上/收起。 */
    suspend fun toggleStarterLamp(): PetInventoryService.EquipOutcome {
        val p = pet.value ?: return PetInventoryService.EquipOutcome.PetNotFound
        return petInventoryService.toggleStarterLamp(p.uuid)
    }

    fun consumeReaction(itemName: String): String = listOf(
        "好好吃的${itemName}!",
        "${itemName}真好吃~",
        "还想要更多的${itemName}!",
        "吃到${itemName} 开心!",
        "${itemName}太美味啦!",
    ).randomOrNull() ?: "好吃!"

    fun equipReaction(itemName: String, wasEquipped: Boolean): String =
        if (wasEquipped) "把${itemName}摘下来啦" else "戴上${itemName},好看吗?"

    companion object {
        const val ARG_CHARACTER_UUID = "characterUuid"
    }
}
