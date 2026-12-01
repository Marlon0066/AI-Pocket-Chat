package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import java.util.UUID

/**
 * 宠物成长/进化：每次照顾后检查累计 growthPoints 是否达当前阶段阈值，达到则升一阶；
 * 卷二起 `ADULT → SPECIAL` 保留原物种并点亮满级星光光环（`auraEnabled = true`），不再强制变种。
 * 同时提供 [legacyOriginalSpecies] 供历史已变种宠物免费一键恢复原物种。
 */
object PetGrowthService {

    data class EvolveResult(
        val pet: CharacterPetEntity,
        val didEvolve: Boolean,
        val didTransform: Boolean,
        val newStage: PetGrowthStage,
    )

    /** 检查并升级一阶（积分够才升）。 */
    fun checkAndEvolve(pet: CharacterPetEntity, now: Long = System.currentTimeMillis()): EvolveResult {
        val currentStage = PetGrowthStage.fromRaw(pet.growthStageRaw)
        val threshold = PetGrowthThresholds.threshold(currentStage)
        val nextStage = PetGrowthThresholds.nextStage(currentStage)
        if (threshold == null || nextStage == null) return EvolveResult(pet, false, false, currentStage)
        if (pet.growthPoints < threshold) return EvolveResult(pet, false, false, currentStage)

        var metadata = pet.metadata
        val summary = if (nextStage == PetGrowthStage.SPECIAL) {
            metadata = metadata.copy(auraEnabled = true)
            "${pet.name}步入挚友星光期，解锁了星光光环！"
        } else {
            "${pet.name}成长为${nextStage.displayName}了！"
        }
        val entry = PetGrowthLogEntry(
            UUID.randomUUID().toString(),
            now,
            PetGrowthEventType.STAGE_UP.raw,
            summary,
        )
        val log = (pet.growthLog + entry).let { if (it.size > 50) it.takeLast(50) else it }

        val updated = pet.copy(
            growthStageRaw = nextStage.raw,
            petMetadataJson = PetJson.encodeMetadata(metadata),
            petGrowthLogJson = PetJson.encodeGrowthLog(log),
        )
        return EvolveResult(updated, true, false, nextStage)
    }

    /** 识别因旧版满级强制变种而转换物种的老宠物原物种；非旧变种宠返回 null。 */
    fun legacyOriginalSpecies(pet: CharacterPetEntity): PetSpecies? = when (pet.metadata.unlockSource) {
        "从猫咪进化" -> PetSpecies.CAT
        "从狗狗进化" -> PetSpecies.DOG
        "从兔兔进化" -> PetSpecies.RABBIT
        "从仓鼠进化" -> PetSpecies.HAMSTER
        else -> null
    }
}
