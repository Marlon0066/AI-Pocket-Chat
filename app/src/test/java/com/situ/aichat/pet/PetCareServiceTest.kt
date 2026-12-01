package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * 宠物养护引擎 ★算法核心★（1:1 iOS PetCareService）。断言全部从 iOS 真实数值反推：照顾收益/性格加成、
 * 惰性衰减整数公式、independent 心情减半、健康连锁、散步惩罚、忽略阶段只恶化、治疗 3 次/寻找 5 次、
 * 信任倍率 0.5+0.5t、技能门槛。用固定 UTC zone + 固定 now 保证确定性。
 */
class PetCareServiceTest {

    private val settings = AppSettings()
    private val zone = ZoneId.of("UTC")
    private val HOUR = 3_600_000L
    private val DAY = 86_400_000L
    private val NOW = 1_700_000_000_000L

    private fun pet(
        hunger: Int = 0,
        cleanliness: Int = 100,
        happiness: Int = 80,
        health: Int = 100,
        growthPoints: Int = 0,
        totalInteractions: Int = 0,
        speciesRaw: String = "cat",
        isHidden: Boolean = false,
        growthStageRaw: String = "baby",
        personalityRaw: String = "lively",
        neglectRaw: String = "none",
        lastInteractionDate: Long? = null,
        adoptedDate: Long = NOW,
        metadata: PetMetadata = PetMetadata.EMPTY,
    ) = CharacterPetEntity(
        uuid = "p", name = "球球", speciesRaw = speciesRaw, isHiddenSpecies = isHidden,
        personalityTypeRaw = personalityRaw, adoptedDate = adoptedDate,
        hunger = hunger, cleanliness = cleanliness, happiness = happiness, health = health,
        growthStageRaw = growthStageRaw, growthPoints = growthPoints, totalInteractions = totalInteractions,
        lastInteractionDate = lastInteractionDate, neglectPhaseRaw = neglectRaw,
        petMetadataJson = PetJson.encodeMetadata(metadata), characterUuid = "c",
    )

    // ---- 照顾收益 ----

    @Test fun `feed reduces hunger 30 + growth 5`() {
        val r = PetCareService.feed(pet(hunger = 50), settings, NOW)
        assertEquals(20, r.hunger)
        assertEquals(5, r.growthPoints)
        assertEquals(1, r.totalInteractions)
        assertEquals(NOW, r.lastFedDate)
        assertEquals(NOW, r.lastInteractionDate)
    }

    @Test fun `feed clamps hunger at 0`() {
        assertEquals(0, PetCareService.feed(pet(hunger = 10), settings, NOW).hunger)
    }

    @Test fun `clean adds 30 + growth 3`() {
        val r = PetCareService.clean(pet(cleanliness = 50), settings, NOW)
        assertEquals(80, r.cleanliness)
        assertEquals(3, r.growthPoints)
    }

    @Test fun `clean lazy gets +10 cleanliness`() {
        assertEquals(90, PetCareService.clean(pet(cleanliness = 50, personalityRaw = "lazy"), settings, NOW).cleanliness)
    }

    @Test fun `clean timid gets +5 happiness`() {
        val r = PetCareService.clean(pet(cleanliness = 50, happiness = 50, personalityRaw = "timid"), settings, NOW)
        assertEquals(80, r.cleanliness)
        assertEquals(55, r.happiness)
    }

    @Test fun `play adds 25 happiness + growth 8 + playCount`() {
        // 用 lazy（玩耍无性格加成）测基础值；lively/clingy 的玩耍加成另有专测。
        val r = PetCareService.play(pet(happiness = 50, personalityRaw = "lazy"), settings, NOW)
        assertEquals(75, r.happiness)
        assertEquals(8, r.growthPoints)
        assertEquals(1, r.metadata.playCount)
    }

    @Test fun `play clingy +10 happiness`() {
        assertEquals(85, PetCareService.play(pet(happiness = 50, personalityRaw = "clingy"), settings, NOW).happiness)
    }

    @Test fun `play lively +5 happiness +2 growth`() {
        val r = PetCareService.play(pet(happiness = 50, personalityRaw = "lively"), settings, NOW)
        assertEquals(80, r.happiness)
        assertEquals(10, r.growthPoints)
    }

    @Test fun `chatInteraction +1 growth`() {
        val r = PetCareService.chatInteraction(pet(growthPoints = 0), settings, NOW)
        assertEquals(1, r.growthPoints)
        assertEquals(NOW, r.lastInteractionDate)
    }

    // ---- 忽略恢复 ----

    @Test fun `feed recovers unhappy to none`() {
        assertEquals("none", PetCareService.feed(pet(neglectRaw = "unhappy"), settings, NOW).neglectPhaseRaw)
    }

    @Test fun `feed recovers legacy sick gently to none`() {
        assertEquals("none", PetCareService.feed(pet(neglectRaw = "sick"), settings, NOW).neglectPhaseRaw)
    }

    // ---- 零负罪软衰减 ----

    @Test fun `decay 5h default rates uses gentle 0_6 factor without health drop`() {
        val r = PetCareService.applyDecay(pet(lastInteractionDate = NOW - 5 * HOUR), settings, NOW, zone)
        assertEquals(6, r.hunger)         // (5*2*0.6).toInt() = 6
        assertEquals(97, r.cleanliness)   // 100 - (5*1*0.6).toInt() = 97
        assertEquals(77, r.happiness)     // 80 - (5*1*0.6).toInt() = 77
        assertEquals(100, r.health)       // 软养护永不扣健康
        assertEquals(NOW, r.metadata.lastDecayDate)
        assertEquals("none", r.neglectPhaseRaw)
    }

    @Test fun `decay independent halves gentle happiness loss`() {
        val r = PetCareService.applyDecay(pet(happiness = 80, personalityRaw = "independent", lastInteractionDate = NOW - 10 * HOUR), settings, NOW, zone)
        assertEquals(77, r.happiness) // rawMoodLoss=(10*1*0.6)=6 -> halved=3 -> 80-3=77
    }

    @Test fun `decay clamps at gentle floors and never drops health even at ceiling`() {
        val r = PetCareService.applyDecay(pet(hunger = 70, cleanliness = 30, happiness = 30, health = 85, lastInteractionDate = NOW - 20 * HOUR), settings, NOW, zone)
        assertEquals(PetCareService.SOFT_HUNGER_CEILING, r.hunger)
        assertEquals(PetCareService.SOFT_CLEANLINESS_FLOOR, r.cleanliness)
        assertEquals(PetCareService.SOFT_HAPPINESS_FLOOR, r.happiness)
        assertEquals(85, r.health)
    }

    @Test fun `decay does not worsen or pull back out-of-bounds legacy stats`() {
        val r = PetCareService.applyDecay(
            pet(hunger = 90, cleanliness = 10, happiness = 10, health = 50, lastInteractionDate = NOW - 5 * HOUR),
            settings, NOW, zone,
        )
        assertEquals(90, r.hunger)
        assertEquals(10, r.cleanliness)
        assertEquals(10, r.happiness)
        assertEquals(50, r.health)
    }

    @Test fun `decay under 1 hour is no-op`() {
        val p = pet(lastInteractionDate = NOW - 1800_000L) // 30 min
        assertEquals(p, PetCareService.applyDecay(p, settings, NOW, zone))
    }

    @Test fun `decay with no interaction date is no-op`() {
        val p = pet(lastInteractionDate = null)
        assertEquals(p, PetCareService.applyDecay(p, settings, NOW, zone))
    }

    @Test fun `decay caps at 720 hours and respects soft floors`() {
        val r = PetCareService.applyDecay(pet(lastInteractionDate = NOW - 1000 * DAY), settings, NOW, zone)
        assertEquals(PetCareService.SOFT_HUNGER_CEILING, r.hunger)
        assertEquals(PetCareService.SOFT_CLEANLINESS_FLOOR, r.cleanliness)
        assertEquals(PetCareService.SOFT_HAPPINESS_FLOOR, r.happiness)
        assertTrue(r.health >= PetCareService.SOFT_HEALTH_FLOOR)
    }

    @Test fun `decay caps neglect at unhappy even after 8 days and never reaches sick or ranAway`() {
        val r = PetCareService.applyDecay(
            pet(lastInteractionDate = NOW - 8 * DAY, metadata = PetMetadata(lastDecayDate = NOW - 2 * HOUR)),
            settings, NOW, zone,
        )
        assertEquals("unhappy", r.neglectPhaseRaw)
    }

    @Test fun `legacy sick and ranAway auto-heal gently and idempotently`() {
        val sickPet = pet(
            neglectRaw = "sick",
            hunger = 88,
            cleanliness = 30,
            happiness = 20,
            health = 35,
            lastInteractionDate = NOW - 2 * DAY,
            metadata = PetMetadata(lastDecayDate = NOW - 2 * HOUR, treatmentCount = 2, trustRecovery = 0.3),
        )
        val healed = PetCareService.applyDecay(sickPet, settings, NOW, zone, characterName = "林晚")
        assertEquals("none", healed.neglectPhaseRaw)
        assertTrue(healed.health >= 80)
        assertTrue(healed.happiness >= 65)
        assertTrue(healed.hunger <= 40)
        assertTrue(healed.cleanliness >= 70)
        assertEquals(0, healed.metadata.treatmentCount)
        assertEquals(1.0, healed.metadata.trustRecovery, 0.0001)
        assertEquals(1, healed.metadata.coParentNotes.size)
        assertEquals("heal", healed.metadata.coParentNotes.first().actionKind)
        assertTrue(healed.metadata.coParentNotes.first().summary.contains("林晚"))

        // 幂等：再次调用不重复写第二条纸条
        val again = PetCareService.healLegacyNeglectIfNeeded(healed, "林晚", NOW + 1000L)
        assertEquals(healed, again)
        assertEquals(1, again.metadata.coParentNotes.size)

        val ranAwayHealed = PetCareService.healLegacyNeglectIfNeeded(
            pet(neglectRaw = "ranAway", health = 40, happiness = 10, metadata = PetMetadata(searchAttempts = 3)),
            "阿砚",
            NOW,
        )
        assertEquals("none", ranAwayHealed.neglectPhaseRaw)
        assertEquals(0, ranAwayHealed.metadata.searchAttempts)
        assertTrue(ranAwayHealed.health >= 80)
    }

    @Test fun `decay has zero no-walk penalty after 5 days`() {
        val r = PetCareService.applyDecay(
            pet(lastInteractionDate = NOW - 1 * HOUR, adoptedDate = NOW - 5 * DAY, metadata = PetMetadata(lastDecayDate = NOW - 1 * HOUR)),
            settings, NOW, zone,
        )
        assertEquals(79, r.happiness) // 仅 1h 软衰减 -1，无未散步惩罚
        assertEquals(100, r.health)   // 无扣健康
    }

    @Test fun `decay has zero over-walk penalty when today walks exceed 3`() {
        val r = PetCareService.applyDecay(
            pet(lastInteractionDate = NOW - 1 * HOUR, metadata = PetMetadata(lastDecayDate = NOW - 1 * HOUR, lastWalkDate = NOW, lastWalkCountDate = NOW, dailyWalkCount = 5)),
            settings, NOW, zone,
        )
        assertEquals(1, r.hunger)       // 仅 1h 软衰减 (1*2*0.6)=1，无超散步惩罚
        assertEquals(99, r.cleanliness) // 仅 1h 软衰减 -1
    }

    // ---- 信任（软养护不再打折） ----

    @Test fun `soft care does not discount feed when trustRecovery is below 1`() {
        val r = PetCareService.feed(pet(hunger = 50, metadata = PetMetadata(trustRecovery = 0.5)), settings, NOW)
        assertEquals(20, r.hunger) // 全额 -30，不打折
        assertEquals(0.7, r.metadata.trustRecovery, 0.0001)
    }

    @Test fun `trust reaches full at or above 1`() {
        val r = PetCareService.feed(pet(metadata = PetMetadata(trustRecovery = 0.9)), settings, NOW)
        assertEquals(1.0, r.metadata.trustRecovery, 0.0001)
    }

    // ---- 治疗 / 寻找 ----

    @Test fun `treat sick adds 25 health + count`() {
        val r = PetCareService.treat(pet(neglectRaw = "sick", health = 30, metadata = PetMetadata(treatmentCount = 0)), settings, NOW)
        assertEquals(55, r.health)
        assertEquals(1, r.metadata.treatmentCount)
        assertEquals("sick", r.neglectPhaseRaw)
    }

    @Test fun `treat third time heals to none with health floor 60`() {
        val r = PetCareService.treat(pet(neglectRaw = "sick", health = 30, metadata = PetMetadata(treatmentCount = 2)), settings, NOW)
        assertEquals("none", r.neglectPhaseRaw)
        assertEquals(60, r.health) // max(30+25=55, 60)
        assertEquals(0, r.metadata.treatmentCount)
    }

    @Test fun `treat non-sick is no-op`() {
        val p = pet(neglectRaw = "none")
        assertEquals(p, PetCareService.treat(p, settings, NOW))
    }

    @Test fun `search increments attempts`() {
        val r = PetCareService.searchForPet(pet(neglectRaw = "ranAway", metadata = PetMetadata(searchAttempts = 0)), NOW)
        assertTrue(r is PetCareService.SearchResult.Searching)
        r as PetCareService.SearchResult.Searching
        assertEquals(1, r.attempts)
        assertEquals(NOW, r.pet.metadata.searchStartDate)
    }

    @Test fun `search fifth attempt finds pet sick`() {
        val r = PetCareService.searchForPet(pet(neglectRaw = "ranAway", metadata = PetMetadata(searchAttempts = 4)), NOW)
        assertTrue(r is PetCareService.SearchResult.Found)
        val p = r.pet
        assertEquals("sick", p.neglectPhaseRaw)
        assertEquals(30, p.health)
        assertEquals(20, p.happiness)
        assertEquals(0.01, p.metadata.trustRecovery, 0.0001)
        assertEquals(0, p.metadata.searchAttempts)
    }

    @Test fun `search non-ranAway is searching with zero`() {
        val r = PetCareService.searchForPet(pet(neglectRaw = "none"), NOW)
        assertTrue(r is PetCareService.SearchResult.Searching)
    }

    // ---- 技能 ----

    @Test fun `learn trick at play threshold`() {
        assertEquals("坐下", PetCareService.learnTrickIfUnlocked(pet(metadata = PetMetadata(playCount = 10)), NOW).learnedName)
        assertEquals(null, PetCareService.learnTrickIfUnlocked(pet(metadata = PetMetadata(playCount = 9)), NOW).learnedName)
    }

    @Test fun `learn next unlearned trick`() {
        val r = PetCareService.learnTrickIfUnlocked(
            pet(metadata = PetMetadata(playCount = 100, learnedTricks = listOf("sit", "shake", "roll"))), NOW,
        )
        assertEquals("跳舞", r.learnedName)
    }
}
