package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 宠物库存操作服务（卷二升级 4 槽自由混搭版）：消耗品使用 + 4 槽独立佩戴/摘下（头饰/脖饰/背饰/小窝摆件）
 * + 内置暖光蘑菇夜灯免费切换 + 旧单槽 `equippedItemId` 平滑迁移与回写兼容（确保 `PromptBuilderPet` 零改可读）。
 */
@Singleton
class PetInventoryService @Inject constructor(
    private val petRepository: PetRepository,
    private val petWriteLock: PetWriteLock,
    private val chatBubbleService: PetChatBubbleService,
) {

    /** 使用消耗品结果。 */
    sealed interface ConsumeOutcome {
        data class Consumed(val remaining: Int) : ConsumeOutcome
        data object ConsumedOut : ConsumeOutcome
        data class NotConsumable(val itemId: String) : ConsumeOutcome
        data class NotOwned(val itemId: String) : ConsumeOutcome
        data object PetNotFound : ConsumeOutcome
    }

    /** 佩戴/摘下结果。 */
    sealed interface EquipOutcome {
        data object Done : EquipOutcome
        data class NotEquippable(val itemId: String) : EquipOutcome
        data class NotOwned(val itemId: String) : EquipOutcome
        data object PetNotFound : EquipOutcome
    }

    /** 使用一件消耗品（直接 clamp 0-100 写回状态值，扣减 1 份库存）。 */
    suspend fun useConsumable(
        item: PetItem,
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): ConsumeOutcome {
        if (item.kind != PetItemKind.CONSUMABLE) return ConsumeOutcome.NotConsumable(item.id)
        var bubbleCharacterUuid: String? = null
        val outcome = petWriteLock.withPetLock(petUuid) {
            val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock ConsumeOutcome.PetNotFound
            val inventory = pet.metadata.petInventory
            if (!inventory.has(item.id)) return@withPetLock ConsumeOutcome.NotOwned(item.id)

            val boosted = applyBoosts(
                PetStatSnapshot(pet.hunger, pet.cleanliness, pet.happiness, pet.health),
                item.statBoosts,
            )
            val newInventory = inventory.removing(item.id, 1)
            val remaining = newInventory.quantity(item.id)
            val metadata = pet.metadata.copy(petInventory = newInventory)

            val updated = pet.copy(
                hunger = boosted.hunger,
                cleanliness = boosted.cleanliness,
                happiness = boosted.happiness,
                health = boosted.health,
                totalInteractions = pet.totalInteractions + 1,
                lastInteractionDate = now,
                petMetadataJson = PetJson.encodeMetadata(metadata),
                petGrowthLogJson = PetJson.encodeGrowthLog(appendInventoryLog(pet.growthLog, "用了「${item.name}」", now)),
            )
            petRepository.upsert(updated)
            bubbleCharacterUuid = pet.characterUuid
            if (remaining == 0) ConsumeOutcome.ConsumedOut else ConsumeOutcome.Consumed(remaining)
        }
        bubbleCharacterUuid?.let { chatBubbleService.notifyConsumableUsed(item.name, it, now) }
        return outcome
    }

    /**
     * 4 槽独立佩戴一件装扮或摆件：
     * 先经 [PetAppearanceCatalog.resolve] 物化既有 4 槽（避免旧单槽佩戴物丢失），
     * 仅覆写 [item.equipSlot] 对应槽，并同步将 `item.id` 写入 `petInventory.equippedItemId` 保持提示词兼容。
     */
    suspend fun equip(
        item: PetItem,
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): EquipOutcome {
        if (item.kind != PetItemKind.EQUIPPABLE) return EquipOutcome.NotEquippable(item.id)
        var bubbleCharacterUuid: String? = null
        val outcome = petWriteLock.withPetLock(petUuid) {
            val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock EquipOutcome.PetNotFound
            val inventory = pet.metadata.petInventory
            if (!inventory.has(item.id)) return@withPetLock EquipOutcome.NotOwned(item.id)

            val base = PetAppearanceCatalog.resolve(pet)
            val key = item.meshKey ?: "none"
            val nextHead = if (item.equipSlot == PetEquipSlot.HEAD) key else base.headAccId
            val nextNeck = if (item.equipSlot == PetEquipSlot.NECK) key else base.neckAccId
            val nextBack = if (item.equipSlot == PetEquipSlot.BACK) key else base.backAccId
            val nextProp = if (item.equipSlot == PetEquipSlot.PROP) key else base.propAccId

            val metadata = pet.metadata.copy(
                petInventory = inventory.equipping(item.id),
                equippedHeadId = nextHead,
                equippedNeckId = nextNeck,
                equippedBackId = nextBack,
                equippedPropId = nextProp,
            )
            val logText = if (item.category == PetItemCategory.PROP) "摆上了「${item.name}」" else "戴上了「${item.name}」"
            petRepository.upsert(
                pet.copy(
                    petMetadataJson = PetJson.encodeMetadata(metadata),
                    petGrowthLogJson = PetJson.encodeGrowthLog(appendInventoryLog(pet.growthLog, logText, now)),
                ),
            )
            bubbleCharacterUuid = pet.characterUuid
            EquipOutcome.Done
        }
        bubbleCharacterUuid?.let { chatBubbleService.notifyEquipped(item.name, it, now) }
        return outcome
    }

    /** 仅摘下指定单件装扮/摆件（只清空其所属槽为 `"none"`，不触碰其余 3 槽，并同步回填 `equippedItemId`）。 */
    suspend fun unequipItem(
        item: PetItem,
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): EquipOutcome {
        if (item.kind != PetItemKind.EQUIPPABLE) return EquipOutcome.NotEquippable(item.id)
        val slot = item.equipSlot ?: return unequip(petUuid, now)
        return petWriteLock.withPetLock(petUuid) {
            val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock EquipOutcome.PetNotFound
            val base = PetAppearanceCatalog.resolve(pet)
            val nextHead = if (slot == PetEquipSlot.HEAD) "none" else base.headAccId
            val nextNeck = if (slot == PetEquipSlot.NECK) "none" else base.neckAccId
            val nextBack = if (slot == PetEquipSlot.BACK) "none" else base.backAccId
            val nextProp = if (slot == PetEquipSlot.PROP) "none" else base.propAccId

            val inventory = pet.metadata.petInventory
            val syncedEquippedId = if (inventory.equippedItemId == item.id) {
                firstCatalogItemId(nextHead, nextNeck, nextBack, nextProp)
            } else {
                inventory.equippedItemId
            }
            val metadata = pet.metadata.copy(
                petInventory = inventory.copy(equippedItemId = syncedEquippedId),
                equippedHeadId = nextHead,
                equippedNeckId = nextNeck,
                equippedBackId = nextBack,
                equippedPropId = nextProp,
            )
            val logText = if (item.category == PetItemCategory.PROP) "收起了「${item.name}」" else "摘下了「${item.name}」"
            petRepository.upsert(
                pet.copy(
                    petMetadataJson = PetJson.encodeMetadata(metadata),
                    petGrowthLogJson = PetJson.encodeGrowthLog(appendInventoryLog(pet.growthLog, logText, now)),
                ),
            )
            EquipOutcome.Done
        }
    }

    /** 清空指定单个槽位为 `"none"`，保留其余 3 槽。 */
    suspend fun unequipSlot(
        slot: PetEquipSlot,
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): EquipOutcome = petWriteLock.withPetLock(petUuid) {
        val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock EquipOutcome.PetNotFound
        val base = PetAppearanceCatalog.resolve(pet)
        val removedMesh = when (slot) {
            PetEquipSlot.HEAD -> base.headAccId
            PetEquipSlot.NECK -> base.neckAccId
            PetEquipSlot.BACK -> base.backAccId
            PetEquipSlot.PROP -> base.propAccId
        }
        val removedItem = PetItemCatalog.findBySlotAndMesh(slot, removedMesh)
        val nextHead = if (slot == PetEquipSlot.HEAD) "none" else base.headAccId
        val nextNeck = if (slot == PetEquipSlot.NECK) "none" else base.neckAccId
        val nextBack = if (slot == PetEquipSlot.BACK) "none" else base.backAccId
        val nextProp = if (slot == PetEquipSlot.PROP) "none" else base.propAccId

        val inventory = pet.metadata.petInventory
        val syncedEquippedId = if (removedItem != null && inventory.equippedItemId == removedItem.id) {
            firstCatalogItemId(nextHead, nextNeck, nextBack, nextProp)
        } else {
            inventory.equippedItemId
        }
        val metadata = pet.metadata.copy(
            petInventory = inventory.copy(equippedItemId = syncedEquippedId),
            equippedHeadId = nextHead,
            equippedNeckId = nextNeck,
            equippedBackId = nextBack,
            equippedPropId = nextProp,
        )
        val newLog = removedItem?.let {
            val verb = if (it.category == PetItemCategory.PROP) "收起了" else "摘下了"
            appendInventoryLog(pet.growthLog, "$verb「${it.name}」", now)
        } ?: pet.growthLog
        petRepository.upsert(
            pet.copy(
                petMetadataJson = PetJson.encodeMetadata(metadata),
                petGrowthLogJson = PetJson.encodeGrowthLog(newLog),
            ),
        )
        EquipOutcome.Done
    }

    /** 免费切换内置初始摆件「暖光蘑菇夜灯（"lamp"）」：已摆上则收起为 `"none"`，否则摆上 `"lamp"`。 */
    suspend fun toggleStarterLamp(
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): EquipOutcome = petWriteLock.withPetLock(petUuid) {
        val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock EquipOutcome.PetNotFound
        val base = PetAppearanceCatalog.resolve(pet)
        val nextProp = if (base.propAccId == STARTER_LAMP_KEY) "none" else STARTER_LAMP_KEY
        val inventory = pet.metadata.petInventory
        val currentEquipped = inventory.equippedItemId?.let { PetItemCatalog.find(it) }
        val syncedEquippedId = if (currentEquipped?.equipSlot == PetEquipSlot.PROP) {
            firstCatalogItemId(base.headAccId, base.neckAccId, base.backAccId, nextProp)
        } else {
            inventory.equippedItemId
        }
        val metadata = pet.metadata.copy(
            petInventory = inventory.copy(equippedItemId = syncedEquippedId),
            equippedHeadId = base.headAccId,
            equippedNeckId = base.neckAccId,
            equippedBackId = base.backAccId,
            equippedPropId = nextProp,
        )
        val logText = if (nextProp == STARTER_LAMP_KEY) "摆上了「暖光蘑菇夜灯」" else "收起了「暖光蘑菇夜灯」"
        petRepository.upsert(
            pet.copy(
                petMetadataJson = PetJson.encodeMetadata(metadata),
                petGrowthLogJson = PetJson.encodeGrowthLog(appendInventoryLog(pet.growthLog, logText, now)),
            ),
        )
        EquipOutcome.Done
    }

    /** 兼容既有接口：清空全部 3 装扮槽为 `"none"` 并清 `petInventory.equippedItemId`。 */
    suspend fun unequip(
        petUuid: String,
        now: Long = System.currentTimeMillis(),
    ): EquipOutcome = petWriteLock.withPetLock(petUuid) {
        val pet = petRepository.getByUuid(petUuid) ?: return@withPetLock EquipOutcome.PetNotFound
        val inventory = pet.metadata.petInventory
        val previouslyEquipped = inventory.equippedItemId
        val metadata = pet.metadata.copy(
            petInventory = inventory.unequipping(),
            equippedHeadId = "none",
            equippedNeckId = "none",
            equippedBackId = "none",
        )
        val newLog = previouslyEquipped
            ?.let { PetItemCatalog.find(it) }
            ?.let { appendInventoryLog(pet.growthLog, "摘下了「${it.name}」", now) }
            ?: pet.growthLog
        petRepository.upsert(
            pet.copy(
                petMetadataJson = PetJson.encodeMetadata(metadata),
                petGrowthLogJson = PetJson.encodeGrowthLog(newLog),
            ),
        )
        EquipOutcome.Done
    }

    private fun firstCatalogItemId(head: String, neck: String, back: String, prop: String): String? {
        if (head != "none") PetItemCatalog.findBySlotAndMesh(PetEquipSlot.HEAD, head)?.let { return it.id }
        if (neck != "none") PetItemCatalog.findBySlotAndMesh(PetEquipSlot.NECK, neck)?.let { return it.id }
        if (back != "none") PetItemCatalog.findBySlotAndMesh(PetEquipSlot.BACK, back)?.let { return it.id }
        if (prop != "none" && prop != STARTER_LAMP_KEY) {
            PetItemCatalog.findBySlotAndMesh(PetEquipSlot.PROP, prop)?.let { return it.id }
        }
        return null
    }

    companion object {
        const val STARTER_LAMP_KEY: String = "lamp"

        /** 判断指定商品当前是否在宠物的 4 槽解析结果中处于佩戴/摆上状态。 */
        fun isItemEquipped(pet: CharacterPetEntity, item: PetItem): Boolean {
            val slot = item.equipSlot ?: return pet.metadata.petInventory.equippedItemId == item.id
            val key = item.meshKey ?: return false
            val resolved = PetAppearanceCatalog.resolve(pet)
            return when (slot) {
                PetEquipSlot.HEAD -> resolved.headAccId == key
                PetEquipSlot.NECK -> resolved.neckAccId == key
                PetEquipSlot.BACK -> resolved.backAccId == key
                PetEquipSlot.PROP -> resolved.propAccId == key
            }
        }

        internal fun clampStat(value: Int): Int = value.coerceIn(0, 100)

        internal fun applyBoosts(current: PetStatSnapshot, boosts: PetStatBoosts?): PetStatSnapshot {
            if (boosts == null) return current
            return PetStatSnapshot(
                hunger = boosts.hunger?.let { clampStat(current.hunger + it) } ?: current.hunger,
                cleanliness = boosts.cleanliness?.let { clampStat(current.cleanliness + it) } ?: current.cleanliness,
                happiness = boosts.happiness?.let { clampStat(current.happiness + it) } ?: current.happiness,
                health = boosts.health?.let { clampStat(current.health + it) } ?: current.health,
            )
        }

        internal fun appendInventoryLog(
            existing: List<PetGrowthLogEntry>,
            summary: String,
            now: Long,
        ): List<PetGrowthLogEntry> {
            val entry = PetGrowthLogEntry(
                id = UUID.randomUUID().toString(),
                timestamp = now,
                type = PetGrowthEventType.SPECIAL_EVENT.raw,
                summary = summary,
            )
            return (existing + entry).let { if (it.size > 50) it.takeLast(50) else it }
        }
    }
}

/** 宠物 4 项状态快照（[PetInventoryService.applyBoosts] 纯函数 I/O）。 */
internal data class PetStatSnapshot(
    val hunger: Int,
    val cleanliness: Int,
    val happiness: Int,
    val health: Int,
)
