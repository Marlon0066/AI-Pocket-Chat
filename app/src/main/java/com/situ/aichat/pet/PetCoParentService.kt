package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 纯本地 AI 伴侣共养引擎（零额外 LLM / 网络调用）：
 * 用户离开 ≥ [CO_PARENT_AWAY_THRESHOLD_MS] 且距上次代养 ≥ [CO_PARENT_COOLDOWN_MS] 时，
 * 自动替用户温和照看最需要关注的维度并留下一张带时段与伴侣署名的「共育手账」小纸条。
 */
object PetCoParentService {

    const val CO_PARENT_AWAY_THRESHOLD_MS: Long = 12L * 3_600_000L
    const val CO_PARENT_COOLDOWN_MS: Long = 12L * 3_600_000L
    const val MAX_CO_PARENT_NOTES: Int = 20
    const val CO_PARENT_GROWTH_GAIN: Int = 3

    data class CoParentResult(
        val pet: CharacterPetEntity,
        val didCoParent: Boolean,
        val note: PetCoParentNote?,
    )

    /**
     * 检查是否满足 AI 代养条件；满足则执行一次温和照看并追加 1 张小纸条。
     * 注意：不修改 `lastInteractionDate`，保留用户上次亲手互动时间，改由 `lastCoParentAt` 节流。
     */
    fun coParentIfDue(
        pet: CharacterPetEntity,
        characterName: String,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): CoParentResult {
        val lastInt = pet.lastInteractionDate ?: return CoParentResult(pet, false, null)
        if (now - lastInt < CO_PARENT_AWAY_THRESHOLD_MS) return CoParentResult(pet, false, null)
        val lastCo = pet.metadata.lastCoParentAt
        if (lastCo != null && now - lastCo < CO_PARENT_COOLDOWN_MS) return CoParentResult(pet, false, null)
        if (pet.metadata.walkStartTime != null) return CoParentResult(pet, false, null)

        val caregiver = characterName.ifBlank { "小伙伴" }
        var hunger = pet.hunger
        var cleanliness = pet.cleanliness
        var happiness = pet.happiness
        val actionKind: String
        when {
            hunger >= 45 -> {
                actionKind = "feed"
                hunger = max(10, hunger - 28)
            }
            cleanliness <= 65 -> {
                actionKind = "clean"
                cleanliness = min(95, cleanliness + 28)
            }
            else -> {
                actionKind = "play"
                happiness = min(95, happiness + 22)
            }
        }
        val health = max(pet.health, 80)
        val growthPoints = pet.growthPoints + CO_PARENT_GROWTH_GAIN

        val timeWord = timePeriodWord(now, zone)
        val summary = buildSummary(
            actionKind = actionKind,
            timeWord = timeWord,
            caregiver = caregiver,
            petName = pet.name,
            petUuid = pet.uuid,
            now = now,
        )
        val note = PetCoParentNote(
            id = UUID.randomUUID().toString(),
            timestamp = now,
            characterName = caregiver,
            actionKind = actionKind,
            summary = summary,
        )
        val updatedNotes = (pet.metadata.coParentNotes + note).takeLast(MAX_CO_PARENT_NOTES)
        val updatedMetadata = pet.metadata.copy(
            coParentNotes = updatedNotes,
            lastCoParentAt = now,
        )
        val logEntry = PetGrowthLogEntry(
            id = UUID.randomUUID().toString(),
            timestamp = now,
            type = PetGrowthEventType.SPECIAL_EVENT.raw,
            summary = summary,
        )
        val updatedLog = (pet.growthLog + logEntry).let { if (it.size > 50) it.takeLast(50) else it }

        val updated = pet.copy(
            hunger = hunger,
            cleanliness = cleanliness,
            happiness = happiness,
            health = health,
            growthPoints = growthPoints,
            neglectPhaseRaw = PetNeglectPhase.NONE.raw,
            petMetadataJson = PetJson.encodeMetadata(updatedMetadata),
            petGrowthLogJson = PetJson.encodeGrowthLog(updatedLog),
        )
        return CoParentResult(updated, true, note)
    }

    internal fun timePeriodWord(now: Long, zone: ZoneId): String {
        val hour = Instant.ofEpochMilli(now).atZone(zone).hour
        return when (hour) {
            in 5..10 -> "清晨"
            in 11..16 -> "午后"
            in 17..21 -> "傍晚"
            else -> "深夜"
        }
    }

    private fun buildSummary(
        actionKind: String,
        timeWord: String,
        caregiver: String,
        petName: String,
        petUuid: String,
        now: Long,
    ): String {
        val templates = when (actionKind) {
            "feed" -> listOf(
                "${timeWord}，${caregiver}看${petName}蹲在食盆旁等你，先给它添了一小碗温热口粮",
                "${timeWord}，${caregiver}听见${petName}肚子咕噜响，悄悄拌好香喷喷的加餐喂饱了它",
                "${timeWord}，${caregiver}替忙碌的你给${petName}倒满清水和小零食，它吃得超香",
                "${timeWord}，${caregiver}陪${petName}慢慢吃完了营养小点心，还帮它擦干净了嘴角",
            )
            "clean" -> listOf(
                "${timeWord}，${caregiver}用温热毛巾把${petName}擦得香喷喷，还顺手理顺了小绒毛",
                "${timeWord}，${caregiver}看${petName}滚了一身小灰尘，帮它舒舒服服泡了个暖水澡",
                "${timeWord}，${caregiver}给${petName}梳得蓬松柔软，还把它的小窝垫子拍得暖乎乎的",
                "${timeWord}，${caregiver}细心替${petName}擦亮小爪爪，现在闻起来全是淡淡清香",
            )
            else -> listOf(
                "${timeWord}，${caregiver}看${petName}有点想你，陪它玩了好一会儿毛线球逗得直打滚",
                "${timeWord}，${caregiver}轻轻挠着${petName}的小下巴讲你的趣事，它听得呼噜呼噜的",
                "${timeWord}，${caregiver}陪${petName}在窗边晒了会儿太阳，小家伙心情一下子明朗起来",
                "${timeWord}，${caregiver}和${petName}玩了藏猫猫游戏，它现在正元气满满地等你回来",
            )
        }
        val seed = (petUuid.hashCode() * 31 + (now / CO_PARENT_COOLDOWN_MS).toInt()).toLong()
        val index = (abs(seed) % templates.size).toInt()
        return templates[index]
    }
}
