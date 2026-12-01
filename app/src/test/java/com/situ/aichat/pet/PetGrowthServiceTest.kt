package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宠物成长/进化（1:1 iOS PetGrowthService）。断言反推 iOS：累计阈值 100/300/600/1000，adult→special 普通宠
 * 变身奇幻（cat→spirit/dog→dragon/rabbit→unicorn/hamster→spirit），隐藏款不再变身，满级不升。
 */
class PetGrowthServiceTest {

    private val NOW = 1_700_000_000_000L

    private fun pet(stage: String, points: Int, species: String = "cat", hidden: Boolean = false) =
        CharacterPetEntity(
            uuid = "p", name = "球球", speciesRaw = species, isHiddenSpecies = hidden,
            growthStageRaw = stage, growthPoints = points, characterUuid = "c",
        )

    @Test fun `evolve baby to young at 100 points`() {
        val r = PetGrowthService.checkAndEvolve(pet("baby", 100), NOW)
        assertTrue(r.didEvolve)
        assertFalse(r.didTransform)
        assertEquals(PetGrowthStage.YOUNG, r.newStage)
        assertEquals("young", r.pet.growthStageRaw)
    }

    @Test fun `no evolve below threshold`() {
        assertFalse(PetGrowthService.checkAndEvolve(pet("baby", 99), NOW).didEvolve)
    }

    @Test fun `adult to special preserves original species and enables starlight aura`() {
        for (species in listOf("cat", "dog", "rabbit", "hamster")) {
            val r = PetGrowthService.checkAndEvolve(pet("adult", 1000, species), NOW)
            assertTrue(r.didEvolve)
            assertFalse(r.didTransform)
            assertEquals(PetGrowthStage.SPECIAL, r.newStage)
            assertEquals(species, r.pet.speciesRaw)
            assertFalse(r.pet.isHiddenSpecies)
            assertTrue(r.pet.metadata.auraEnabled)
            assertTrue(r.pet.growthLog.last().summary.contains("星光光环"))
        }
    }

    @Test fun `legacyOriginalSpecies recognizes all 4 legacy transformed sources and returns null otherwise`() {
        fun legacyPet(source: String) = CharacterPetEntity(
            uuid = "p", name = "球球", speciesRaw = "spirit", isHiddenSpecies = true,
            growthStageRaw = "special", growthPoints = 1200, characterUuid = "c",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(unlockSource = source)),
        )
        assertEquals(PetSpecies.CAT, PetGrowthService.legacyOriginalSpecies(legacyPet("从猫咪进化")))
        assertEquals(PetSpecies.DOG, PetGrowthService.legacyOriginalSpecies(legacyPet("从狗狗进化")))
        assertEquals(PetSpecies.RABBIT, PetGrowthService.legacyOriginalSpecies(legacyPet("从兔兔进化")))
        assertEquals(PetSpecies.HAMSTER, PetGrowthService.legacyOriginalSpecies(legacyPet("从仓鼠进化")))
        assertEquals(null, PetGrowthService.legacyOriginalSpecies(legacyPet("")))
        assertEquals(null, PetGrowthService.legacyOriginalSpecies(legacyPet("已恢复原物种")))
    }

    @Test fun `special stage never evolves`() {
        assertFalse(PetGrowthService.checkAndEvolve(pet("special", 99999), NOW).didEvolve)
    }

    @Test fun `hidden species adult to special preserves species and enables aura`() {
        val r = PetGrowthService.checkAndEvolve(pet("adult", 1000, "dragon", hidden = true), NOW)
        assertTrue(r.didEvolve)
        assertFalse(r.didTransform)
        assertEquals(PetGrowthStage.SPECIAL, r.newStage)
        assertEquals("dragon", r.pet.speciesRaw)
        assertTrue(r.pet.metadata.auraEnabled)
    }
}
