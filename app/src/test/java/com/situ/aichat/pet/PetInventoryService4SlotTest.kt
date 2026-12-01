package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-1：4 槽独立佩戴/摘下、旧单槽迁移不丢失、免费蘑菇夜灯切换、`equippedItemId` 提示词兼容与 `PetWriteLock` 串行化。
 */
class PetInventoryService4SlotTest {

    private val NOW = 1_700_000_000_000L

    private fun createService(initialPet: CharacterPetEntity): Pair<PetInventoryService, () -> CharacterPetEntity> {
        var stored = initialPet
        val repo = mockk<PetRepository>()
        coEvery { repo.getByUuid(initialPet.uuid) } coAnswers {
            delay(5)
            stored
        }
        coEvery { repo.upsert(any()) } coAnswers {
            stored = firstArg()
        }
        val bubble = mockk<PetChatBubbleService>(relaxed = true)
        val service = PetInventoryService(repo, PetWriteLock(), bubble)
        return service to { stored }
    }

    @Test fun `four slots equip and unequip independently without clobbering each other`() = runTest {
        val crown = PetItemCatalog.find("pet_costume_crown")!!
        val scarf = PetItemCatalog.find("pet_costume_scarf")!!
        val pack = PetItemCatalog.find("pet_costume_pack")!!
        val yarn = PetItemCatalog.find("pet_prop_yarn")!!
        val inv = PetInventoryData(owned = mapOf(crown.id to 1, scarf.id to 1, pack.id to 1, yarn.id to 1))
        val pet = CharacterPetEntity(
            uuid = "p4", name = "球球", speciesRaw = "cat", characterUuid = "c1",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(petInventory = inv)),
        )
        val (service, getStored) = createService(pet)

        // 并发同时佩戴 4 槽，验证 PetWriteLock 串行不互覆
        val outcomes = listOf(
            async { service.equip(crown, "p4", NOW) },
            async { service.equip(scarf, "p4", NOW + 1) },
            async { service.equip(pack, "p4", NOW + 2) },
            async { service.equip(yarn, "p4", NOW + 3) },
        ).awaitAll()
        assertTrue(outcomes.all { it is PetInventoryService.EquipOutcome.Done })

        val afterAll = getStored()
        val resolved = PetAppearanceCatalog.resolve(afterAll)
        assertEquals("crown", resolved.headAccId)
        assertEquals("scarf", resolved.neckAccId)
        assertEquals("pack", resolved.backAccId)
        assertEquals("yarn", resolved.propAccId)
        assertTrue(PetInventoryService.isItemEquipped(afterAll, crown))
        assertTrue(PetInventoryService.isItemEquipped(afterAll, scarf))
        assertTrue(PetInventoryService.isItemEquipped(afterAll, pack))
        assertTrue(PetInventoryService.isItemEquipped(afterAll, yarn))

        // 只摘下围巾，其余 3 槽原样保持
        assertEquals(PetInventoryService.EquipOutcome.Done, service.unequipItem(scarf, "p4", NOW + 10))
        val afterUnequipScarf = getStored()
        val resolved2 = PetAppearanceCatalog.resolve(afterUnequipScarf)
        assertEquals("crown", resolved2.headAccId)
        assertEquals("none", resolved2.neckAccId)
        assertEquals("pack", resolved2.backAccId)
        assertEquals("yarn", resolved2.propAccId)
        assertFalse(PetInventoryService.isItemEquipped(afterUnequipScarf, scarf))
        assertTrue(PetInventoryService.isItemEquipped(afterUnequipScarf, crown))
    }

    @Test fun `legacy single-slot crown is preserved when equipping neck scarf`() = runTest {
        val crown = PetItemCatalog.find("pet_costume_crown")!!
        val scarf = PetItemCatalog.find("pet_costume_scarf")!!
        // 旧版存档：3 新槽全 null，仅 petInventory.equippedItemId = crown
        val inv = PetInventoryData(owned = mapOf(crown.id to 1, scarf.id to 1), equippedItemId = crown.id)
        val legacyPet = CharacterPetEntity(
            uuid = "p-legacy", name = "球球", speciesRaw = "cat", characterUuid = "c1",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(petInventory = inv)),
        )
        val (service, getStored) = createService(legacyPet)

        service.equip(scarf, "p-legacy", NOW)
        val stored = getStored()
        val resolved = PetAppearanceCatalog.resolve(stored)
        assertEquals("crown", resolved.headAccId) // 老皇冠没有丢失！
        assertEquals("scarf", resolved.neckAccId)
        assertEquals(scarf.id, stored.metadata.petInventory.equippedItemId) // 同步回写兼容 PromptBuilderPet

        // 摘下围巾后，equippedItemId 自动回填剩余佩戴品（皇冠）
        service.unequipItem(scarf, "p-legacy", NOW + 1)
        assertEquals(crown.id, getStored().metadata.petInventory.equippedItemId)

        // 摘下皇冠后，全部装扮槽空，equippedItemId 归 null
        service.unequipItem(crown, "p-legacy", NOW + 2)
        assertNull(getStored().metadata.petInventory.equippedItemId)
    }

    @Test fun `toggleStarterLamp switches free built-in lamp on and off without ownership`() = runTest {
        val pet = CharacterPetEntity(uuid = "p-lamp", name = "球球", speciesRaw = "cat", characterUuid = "c1")
        val (service, getStored) = createService(pet)

        // 初始 equippedPropId == null → 默认解析为 "lamp"
        assertEquals("lamp", PetAppearanceCatalog.resolve(getStored()).propAccId)

        // 第一次切换 → 收起为 "none"
        service.toggleStarterLamp("p-lamp", NOW)
        assertEquals("none", PetAppearanceCatalog.resolve(getStored()).propAccId)

        // 第二次切换 → 重新摆上 "lamp"
        service.toggleStarterLamp("p-lamp", NOW + 1)
        assertEquals("lamp", PetAppearanceCatalog.resolve(getStored()).propAccId)
    }
}
