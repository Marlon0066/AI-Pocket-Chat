package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import java.time.ZoneId
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * 宠物养护引擎（卷二零负罪软养护版）：喂食/清洁/玩耍/聊天收益、温柔底线惰性衰减、
 * 存量旧负面态自动自愈、性格加成与技能学习；保留 [treat] / [searchForPet] 兼容旧 API。
 */
object PetCareService {

    /** 零负罪软养护温柔安全底线（饱饱度≥25 对应 hunger≤75，香香≥25，心情≥25，元气≥60）。 */
    const val SOFT_HUNGER_CEILING: Int = 75
    const val SOFT_CLEANLINESS_FLOOR: Int = 25
    const val SOFT_HAPPINESS_FLOOR: Int = 25
    const val SOFT_HEALTH_FLOOR: Int = 60

    data class TrickResult(val pet: CharacterPetEntity, val learnedName: String?)

    /** 寻找结果（1:1 iOS `PetSearchResult`）。 */
    sealed interface SearchResult {
        val pet: CharacterPetEntity
        data class Found(override val pet: CharacterPetEntity) : SearchResult
        data class Searching(override val pet: CharacterPetEntity, val attempts: Int, val needed: Int) : SearchResult
    }

    // MARK: - 照顾操作

    fun feed(pet: CharacterPetEntity, settings: AppSettings, now: Long = System.currentTimeMillis()): CharacterPetEntity {
        val m = PetMut(pet)
        val baseReduction = applyTrustMultiplier(m, 30)
        m.hunger = max(0, m.hunger - baseReduction)
        m.lastFedDate = now
        m.growthPoints += settings.petGrowthPointsPerFeed
        m.totalInteractions += 1
        m.lastInteractionDate = now
        val bonus = personalityBonus(PetGrowthEventType.FED, m.personality)
        if (bonus.stat != 0) m.hunger = max(0, m.hunger - bonus.stat)
        m.growthPoints += bonus.growth
        advanceTrustRecovery(m, now)
        recoverNeglect(m, now)
        m.appendLog(PetGrowthEventType.FED, "喂食了${m.species.displayName}", now)
        return m.toEntity()
    }

    fun clean(pet: CharacterPetEntity, settings: AppSettings, now: Long = System.currentTimeMillis()): CharacterPetEntity {
        val m = PetMut(pet)
        val baseIncrease = applyTrustMultiplier(m, 30)
        m.cleanliness = min(100, m.cleanliness + baseIncrease)
        m.lastCleanedDate = now
        m.growthPoints += settings.petGrowthPointsPerClean
        m.totalInteractions += 1
        m.lastInteractionDate = now
        val bonus = personalityBonus(PetGrowthEventType.CLEANED, m.personality)
        if (bonus.stat != 0) m.cleanliness = min(100, m.cleanliness + bonus.stat)
        if (bonus.happiness != 0) m.happiness = min(100, m.happiness + bonus.happiness)
        m.growthPoints += bonus.growth
        advanceTrustRecovery(m, now)
        recoverNeglect(m, now)
        m.appendLog(PetGrowthEventType.CLEANED, "给${m.species.displayName}洗了澡", now)
        return m.toEntity()
    }

    fun play(pet: CharacterPetEntity, settings: AppSettings, now: Long = System.currentTimeMillis()): CharacterPetEntity {
        val m = PetMut(pet)
        val baseIncrease = applyTrustMultiplier(m, 25)
        m.happiness = min(100, m.happiness + baseIncrease)
        m.lastPlayedDate = now
        m.growthPoints += settings.petGrowthPointsPerPlay
        m.totalInteractions += 1
        m.lastInteractionDate = now
        val bonus = personalityBonus(PetGrowthEventType.PLAYED, m.personality)
        if (bonus.stat != 0) m.happiness = min(100, m.happiness + bonus.stat)
        m.growthPoints += bonus.growth
        m.metadata = m.metadata.copy(playCount = m.metadata.playCount + 1)
        advanceTrustRecovery(m, now)
        recoverNeglect(m, now)
        m.appendLog(PetGrowthEventType.PLAYED, "和${m.species.displayName}玩耍了", now)
        return m.toEntity()
    }

    /** 聊天互动加成（聊天服务里调，轻微辅助成长）。 */
    fun chatInteraction(pet: CharacterPetEntity, settings: AppSettings, now: Long = System.currentTimeMillis()): CharacterPetEntity {
        val m = PetMut(pet)
        m.growthPoints += settings.petGrowthPointsPerChat
        m.lastInteractionDate = now
        return m.toEntity()
    }

    /** 玩耍后检查解锁新技能；学会返回中文名（每个只学一次）。1:1 iOS `checkAndLearnTrick`。 */
    fun learnTrickIfUnlocked(pet: CharacterPetEntity, now: Long = System.currentTimeMillis()): TrickResult {
        val m = PetMut(pet)
        for (milestone in PetTrickMilestones.milestones) {
            if (m.metadata.playCount >= milestone.plays && !m.metadata.learnedTricks.contains(milestone.trickId)) {
                m.metadata = m.metadata.copy(learnedTricks = m.metadata.learnedTricks + milestone.trickId)
                m.appendLog(PetGrowthEventType.TRICK_LEARNED, "${m.name}学会了${milestone.name}！", now)
                return TrickResult(m.toEntity(), milestone.name)
            }
        }
        return TrickResult(pet, null)
    }

    // MARK: - 治疗（仅 .sick）

    fun treat(pet: CharacterPetEntity, settings: AppSettings, now: Long = System.currentTimeMillis()): CharacterPetEntity {
        if (PetNeglectPhase.fromRaw(pet.neglectPhaseRaw) != PetNeglectPhase.SICK) return pet
        val m = PetMut(pet)
        m.health = min(100, m.health + 25)
        m.growthPoints += settings.petGrowthPointsPerFeed
        m.totalInteractions += 1
        m.lastInteractionDate = now
        val treatmentCount = m.metadata.treatmentCount + 1
        if (treatmentCount >= PetRecoveryThresholds.TREATMENTS_TO_HEAL) {
            m.neglectPhaseRaw = PetNeglectPhase.NONE.raw
            m.health = max(m.health, 60)
            m.metadata = m.metadata.copy(treatmentCount = 0)
            m.appendLog(PetGrowthEventType.TREATED, "${m.name}治愈了！", now)
        } else {
            m.metadata = m.metadata.copy(treatmentCount = treatmentCount)
            m.appendLog(PetGrowthEventType.TREATED, "给${m.name}治疗了（$treatmentCount/${PetRecoveryThresholds.TREATMENTS_TO_HEAL}）", now)
        }
        return m.toEntity()
    }

    // MARK: - 寻找（仅 .ranAway）

    fun searchForPet(pet: CharacterPetEntity, now: Long = System.currentTimeMillis()): SearchResult {
        if (PetNeglectPhase.fromRaw(pet.neglectPhaseRaw) != PetNeglectPhase.RAN_AWAY) {
            return SearchResult.Searching(pet, 0, PetRecoveryThresholds.ATTEMPTS_TO_FIND)
        }
        val m = PetMut(pet)
        val attempts = m.metadata.searchAttempts + 1
        var md = m.metadata.copy(searchAttempts = attempts)
        if (md.searchStartDate == null) md = md.copy(searchStartDate = now)
        m.metadata = md
        return if (attempts >= PetRecoveryThresholds.ATTEMPTS_TO_FIND) {
            m.neglectPhaseRaw = PetNeglectPhase.SICK.raw
            m.health = 30
            m.happiness = 20
            m.metadata = m.metadata.copy(searchAttempts = 0, searchStartDate = null, trustRecovery = 0.01, treatmentCount = 0)
            m.lastInteractionDate = now
            m.appendLog(PetGrowthEventType.FOUND, "找到了${m.name}！但它状态很差，需要治疗", now)
            SearchResult.Found(m.toEntity())
        } else {
            m.appendLog(PetGrowthEventType.SEARCH_ATTEMPT, "寻找${m.name}（$attempts/${PetRecoveryThresholds.ATTEMPTS_TO_FIND}）", now)
            SearchResult.Searching(m.toEntity(), attempts, PetRecoveryThresholds.ATTEMPTS_TO_FIND)
        }
    }

    // MARK: - 老负面态自动温柔自愈

    /**
     * 存量处于旧版 `UPSET`/`SICK`/`RAN_AWAY` 或 `trustRecovery ∈ (0, 1)` 的老宠物，
     * 升级进入零负罪模式后自动温柔康复归家，并附 1 条共育暖心小纸条（幂等，已康复不重复写）。
     */
    fun healLegacyNeglectIfNeeded(
        pet: CharacterPetEntity,
        characterName: String = "",
        now: Long = System.currentTimeMillis(),
    ): CharacterPetEntity {
        val phase = PetNeglectPhase.fromRaw(pet.neglectPhaseRaw)
        val trust = pet.metadata.trustRecovery
        val needsHeal = phase == PetNeglectPhase.SICK ||
            phase == PetNeglectPhase.RAN_AWAY ||
            phase == PetNeglectPhase.UPSET ||
            (trust > 0.0 && trust < 1.0)
        if (!needsHeal) return pet

        val m = PetMut(pet)
        val caregiver = characterName.ifBlank { "小伙伴" }
        val summary = "${caregiver}已经把${pet.name}安顿好，现在元气满满地在等你啦"
        m.neglectPhaseRaw = PetNeglectPhase.NONE.raw
        m.health = max(pet.health, 80)
        m.happiness = max(pet.happiness, 65)
        m.hunger = min(pet.hunger, 40)
        m.cleanliness = max(pet.cleanliness, 70)
        val note = PetCoParentNote(
            id = UUID.randomUUID().toString(),
            timestamp = now,
            characterName = caregiver,
            actionKind = "heal",
            summary = summary,
        )
        m.metadata = m.metadata.copy(
            treatmentCount = 0,
            searchAttempts = 0,
            searchStartDate = null,
            trustRecovery = 1.0,
            coParentNotes = (m.metadata.coParentNotes + note).takeLast(PetCoParentService.MAX_CO_PARENT_NOTES),
        )
        m.appendLog(PetGrowthEventType.NEGLECT_RECOVER, summary, now)
        return m.toEntity()
    }

    // MARK: - 零负罪软衰减（启动/回前台批量调；惰性增量补算）

    /**
     * 零负罪惰性软衰减：速率放缓至 0.6 倍并设温柔安全底线（饱饱/香香/心情≥25，元气≥60），
     * 不再扣健康、不再因未散步/超散步惩罚、忽略阶段封顶 [PetNeglectPhase.UNHAPPY]。
     * 越界存量（如老数据 hunger=90）不继续恶化也不强拉；存量旧负面态经 [healLegacyNeglectIfNeeded] 温柔自愈。
     */
    @Suppress("UNUSED_PARAMETER")
    fun applyDecay(
        pet: CharacterPetEntity,
        settings: AppSettings,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        characterName: String = "",
    ): CharacterPetEntity {
        val lastInteraction = pet.lastInteractionDate ?: return healLegacyNeglectIfNeeded(pet, characterName, now)
        val decayBaseDate = pet.metadata.lastDecayDate ?: lastInteraction
        val hoursSinceDecay = (now - decayBaseDate) / 3_600_000.0
        if (hoursSinceDecay < 1) return healLegacyNeglectIfNeeded(pet, characterName, now)

        val m = PetMut(pet)
        val hours = min(hoursSinceDecay.toInt(), 720)
        val hungerRate = settings.petHungerDecayPerHour
        val cleanRate = settings.petCleanlinessDecayPerHour
        val happyRate = settings.petHappinessDecayPerHour

        val hungerLoss = if (hungerRate > 0) max(1, (hours * hungerRate * 0.6).toInt()) else 0
        val cleanLoss = if (cleanRate > 0) max(1, (hours * cleanRate * 0.6).toInt()) else 0
        val rawMoodLoss = if (happyRate > 0) max(1, (hours * happyRate * 0.6).toInt()) else 0
        val effectiveMoodLoss = if (rawMoodLoss > 0 && m.personality == PetPersonalityType.INDEPENDENT) {
            max(1, rawMoodLoss / 2)
        } else {
            rawMoodLoss
        }

        // 边界防倒拉：原值在安全区内才衰减并钳至安全底线，已在底线外则保持原值不继续恶化。
        if (m.hunger < SOFT_HUNGER_CEILING && hungerLoss > 0) {
            m.hunger = min(SOFT_HUNGER_CEILING, m.hunger + hungerLoss)
        }
        if (m.cleanliness > SOFT_CLEANLINESS_FLOOR && cleanLoss > 0) {
            m.cleanliness = max(SOFT_CLEANLINESS_FLOOR, m.cleanliness - cleanLoss)
        }
        if (m.happiness > SOFT_HAPPINESS_FLOOR && effectiveMoodLoss > 0) {
            m.happiness = max(SOFT_HAPPINESS_FLOOR, m.happiness - effectiveMoodLoss)
        }
        // 零负罪软养护：不再因饥饿/清洁扣健康，不再做未散步或超散步惩罚。

        m.metadata = m.metadata.copy(lastDecayDate = now)

        val hoursSinceInteraction = (now - lastInteraction) / 3_600_000.0
        updateNeglectPhase(m, hoursSinceInteraction, now)
        return healLegacyNeglectIfNeeded(m.toEntity(), characterName, now)
    }

    // MARK: - 忽略阶段

    /** 软养护忽略阶段封顶为 [PetNeglectPhase.UNHAPPY]（≥24h 轻度想念），永不进入 UPSET / SICK / RAN_AWAY。 */
    private fun updateNeglectPhase(m: PetMut, hoursSinceLastInteraction: Double, now: Long) {
        val days = hoursSinceLastInteraction / 24.0
        val oldPhase = m.neglectPhase
        val newPhase = if (days >= 1.0) PetNeglectPhase.UNHAPPY else PetNeglectPhase.NONE
        if (newPhase.severity <= oldPhase.severity) return
        m.neglectPhaseRaw = newPhase.raw
        m.appendLog(PetGrowthEventType.NEGLECT_ADVANCE, "${m.name}有点想念你了", now)
    }

    /** 照顾后即温柔恢复忽略状态（零负罪模式下任何非 NONE 状态皆可由日常照顾恢复）。 */
    private fun recoverNeglect(m: PetMut, now: Long) {
        val phase = m.neglectPhase
        if (phase != PetNeglectPhase.NONE) {
            m.neglectPhaseRaw = PetNeglectPhase.NONE.raw
            m.appendLog(PetGrowthEventType.NEGLECT_RECOVER, "${m.name}从${phase.displayName}恢复了", now)
        }
    }

    // MARK: - 性格加成

    private data class Bonus(val stat: Int, val happiness: Int, val growth: Int)

    /** 性格对照顾操作的额外加成（1:1 iOS `personalityBonus`）。 */
    private fun personalityBonus(action: PetGrowthEventType, personality: PetPersonalityType): Bonus = when {
        action == PetGrowthEventType.PLAYED && personality == PetPersonalityType.CLINGY -> Bonus(10, 0, 0)
        action == PetGrowthEventType.PLAYED && personality == PetPersonalityType.LIVELY -> Bonus(5, 0, 2)
        action == PetGrowthEventType.CLEANED && personality == PetPersonalityType.LAZY -> Bonus(10, 0, 0)
        action == PetGrowthEventType.CLEANED && personality == PetPersonalityType.TIMID -> Bonus(0, 5, 0)
        else -> Bonus(0, 0, 0)
    }

    // MARK: - 信任恢复

    /** 零负罪软养护下取消惩罚性打折，原额返回 [baseAmount]。 */
    @Suppress("UNUSED_PARAMETER")
    private fun applyTrustMultiplier(m: PetMut, baseAmount: Int): Int = baseAmount

    /** 照顾后递增信任恢复（找回后适用，每次 +0.2，达 1.0 写日志）。1:1 iOS `advanceTrustRecovery`。 */
    private fun advanceTrustRecovery(m: PetMut, now: Long) {
        val trust = m.metadata.trustRecovery
        if (!(trust > 0 && trust < 1.0)) return
        val newTrust = min(1.0, trust + PetRecoveryThresholds.TRUST_RECOVERY_PER_CARE)
        m.metadata = m.metadata.copy(trustRecovery = newTrust)
        if (newTrust >= 1.0) {
            m.appendLog(PetGrowthEventType.NEGLECT_RECOVER, "${m.name}完全信任你了！", now)
        }
    }

    /**
     * 可变工作对象：从不可变 [CharacterPetEntity] 解出可变字段 + 解码 metadata/growthLog，逐行复刻 iOS
     * 原地改，最后 [toEntity] 重新冻结回不可变行（含 growthLog 裁剪至 50）。
     */
    private class PetMut(private val base: CharacterPetEntity) {
        var speciesRaw = base.speciesRaw
        var isHiddenSpecies = base.isHiddenSpecies
        var hunger = base.hunger
        var cleanliness = base.cleanliness
        var happiness = base.happiness
        var health = base.health
        var growthStageRaw = base.growthStageRaw
        var growthPoints = base.growthPoints
        var totalInteractions = base.totalInteractions
        var lastFedDate = base.lastFedDate
        var lastCleanedDate = base.lastCleanedDate
        var lastPlayedDate = base.lastPlayedDate
        var lastInteractionDate = base.lastInteractionDate
        var neglectPhaseRaw = base.neglectPhaseRaw
        var metadata: PetMetadata = base.metadata
        val adoptedDate = base.adoptedDate
        val name = base.name
        private val log = base.growthLog.toMutableList()

        val species: PetSpecies get() = PetSpecies.fromRaw(speciesRaw)
        val personality: PetPersonalityType get() = PetPersonalityType.fromRaw(base.personalityTypeRaw)
        val neglectPhase: PetNeglectPhase get() = PetNeglectPhase.fromRaw(neglectPhaseRaw)

        fun appendLog(type: PetGrowthEventType, summary: String, now: Long) {
            log.add(PetGrowthLogEntry(id = UUID.randomUUID().toString(), timestamp = now, type = type.raw, summary = summary))
        }

        fun toEntity(): CharacterPetEntity {
            val trimmed = if (log.size > 50) log.takeLast(50) else log
            return base.copy(
                speciesRaw = speciesRaw,
                isHiddenSpecies = isHiddenSpecies,
                hunger = hunger,
                cleanliness = cleanliness,
                happiness = happiness,
                health = health,
                growthStageRaw = growthStageRaw,
                growthPoints = growthPoints,
                totalInteractions = totalInteractions,
                lastFedDate = lastFedDate,
                lastCleanedDate = lastCleanedDate,
                lastPlayedDate = lastPlayedDate,
                lastInteractionDate = lastInteractionDate,
                neglectPhaseRaw = neglectPhaseRaw,
                petMetadataJson = PetJson.encodeMetadata(metadata),
                petGrowthLogJson = PetJson.encodeGrowthLog(trimmed),
            )
        }
    }
}
