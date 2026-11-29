package com.situ.aichat.prompt.growth

import com.situ.aichat.data.model.AffectField
import com.situ.aichat.data.model.MoodHistoryEntry
import java.time.ZoneId

/**
 * 活人感场内核到视觉/情绪色族的领域枚举（纯逻辑层，绝不反向依赖 `ui/`）。
 * 由 `ui/liuli/chat/LiuliMoodRing.kt` 做 1:1 穷举映射到 `LiuliMoodFamily`。
 */
enum class AffectMoodTone { JOY, SHY, SAD, ANGER, CALM }

/**
 * 全库 `AffectField → 情绪投影` 唯一纯函数单源（无状态、零 IO、零裸系统时钟）。
 *
 * 实时读值一律委托既有 [fieldForRead]（严禁另写半衰期公式），供琉璃呼吸环/背景柔光、
 * 送礼低落加成、主动暖心送礼、成长分析低频快照与日程/故事/见面结束次要读点共用。
 */
object AffectMoodBridge {

    /** 低落业务阈值（锁定）：与 `InnerStateRenderer` 效价场句阈值 `|v| >= 20` 单源一致。 */
    const val LOW_MOOD_VALENCE = -20

    /** 琉璃视觉色族效价门槛（锁定）：比业务低落略灵敏，细腻反映氛围变化。 */
    const val VISUAL_VALENCE_THRESHOLD = 12

    /** 负效价高唤醒 → ANGER（烦躁/生气）；低唤醒 → SAD（低落/难过）。 */
    const val ANGER_AROUSAL_MIN = 55

    /** 正效价高唤醒 → JOY（开心/雀跃）；低唤醒 → SHY（温柔/心动）。 */
    const val JOY_AROUSAL_MIN = 45

    /** 成长分析场快照写入 `moodHistoryJSON` 的 id 前缀（锁定：与 `GiftImpressionTagService` 互指）。 */
    const val SNAPSHOT_ID_PREFIX = "affect:"

    /** 快照与既有 `moodHistory` 共用的颜色语义名（锁定）。 */
    const val COLOR_RED = "red"
    const val COLOR_YELLOW = "yellow"
    const val COLOR_GREEN = "green"

    /** 是否存在已落库的真实场信号（新角色冷启 `updatedAt == 0L` 为无信号）。 */
    fun hasSignal(field: AffectField): Boolean = field.updatedAt > 0L

    /** 实时松弛读值：单源委托 [fieldForRead]。 */
    fun read(field: AffectField, nowMs: Long, zone: ZoneId): AffectField = fieldForRead(field, nowMs, zone)

    /** 业务低落判定（送礼时机 ×1.5 加成、主动暖心送礼触发共用）。 */
    fun isLowMood(field: AffectField, nowMs: Long, zone: ZoneId): Boolean {
        if (!hasSignal(field)) return false
        return read(field, nowMs, zone).valence <= LOW_MOOD_VALENCE
    }

    /** 琉璃五色族映射；成长系统关或新角色无场信号时返回 `null`。 */
    fun moodTone(
        field: AffectField,
        nowMs: Long,
        zone: ZoneId,
        growthEnabled: Boolean,
    ): AffectMoodTone? {
        if (!growthEnabled || !hasSignal(field)) return null
        val f = read(field, nowMs, zone)
        return when {
            f.valence <= -VISUAL_VALENCE_THRESHOLD && f.arousal >= ANGER_AROUSAL_MIN -> AffectMoodTone.ANGER
            f.valence <= -VISUAL_VALENCE_THRESHOLD -> AffectMoodTone.SAD
            f.valence >= VISUAL_VALENCE_THRESHOLD && f.arousal >= JOY_AROUSAL_MIN -> AffectMoodTone.JOY
            f.valence >= VISUAL_VALENCE_THRESHOLD -> AffectMoodTone.SHY
            else -> AffectMoodTone.CALM
        }
    }

    /**
     * 成长分析落场后写入 `moodHistoryJSON` 的低频快照条目。
     * 入参 [field] 应为刚在分析通道落库的最新场值（已于 [nowMs] 松弛过）。
     */
    fun snapshotEntry(field: AffectField, nowMs: Long): MoodHistoryEntry = when {
        field.valence <= LOW_MOOD_VALENCE -> MoodHistoryEntry(
            id = "${SNAPSHOT_ID_PREFIX}$nowMs",
            timestamp = nowMs,
            emoji = "😔",
            colorName = COLOR_RED,
            text = "情绪低落",
        )
        field.valence <= -VISUAL_VALENCE_THRESHOLD -> MoodHistoryEntry(
            id = "${SNAPSHOT_ID_PREFIX}$nowMs",
            timestamp = nowMs,
            emoji = "😕",
            colorName = COLOR_YELLOW,
            text = "有点闷",
        )
        field.valence >= VISUAL_VALENCE_THRESHOLD -> MoodHistoryEntry(
            id = "${SNAPSHOT_ID_PREFIX}$nowMs",
            timestamp = nowMs,
            emoji = "😊",
            colorName = COLOR_GREEN,
            text = "心情不错",
        )
        else -> MoodHistoryEntry(
            id = "${SNAPSHOT_ID_PREFIX}$nowMs",
            timestamp = nowMs,
            emoji = "😌",
            colorName = COLOR_GREEN,
            text = "平静",
        )
    }

    /** 外围叙事短语（主动送礼上下文 / 日程生成 / 故事聊天影响共用）。 */
    fun summaryLabel(field: AffectField, nowMs: Long, zone: ZoneId): String? {
        if (!hasSignal(field)) return null
        val v = read(field, nowMs, zone).valence
        return when {
            v <= -40 -> "情绪很低落"
            v <= LOW_MOOD_VALENCE -> "心情低落"
            v <= -VISUAL_VALENCE_THRESHOLD -> "有点低落"
            v >= 40 -> "非常开心"
            v >= VISUAL_VALENCE_THRESHOLD -> "心情不错"
            else -> "平静"
        }
    }

    /** 日程近期心情走向回退行（在无足量 `moodHistory` 时使用）。 */
    fun moodTrendFallback(field: AffectField, nowMs: Long, zone: ZoneId): String? {
        if (!hasSignal(field)) return null
        val v = read(field, nowMs, zone).valence
        return when {
            v <= LOW_MOOD_VALENCE -> "最近心情走向：持续低落"
            v <= -VISUAL_VALENCE_THRESHOLD -> "最近心情走向：有些起伏"
            v >= 20 -> "最近心情走向：不错"
            else -> null
        }
    }

    /** 线下见面结束落日程心情（返回 null 时由调用方回退默认）。 */
    fun meetingEndMood(field: AffectField, nowMs: Long, zone: ZoneId): Pair<String, String>? {
        if (!hasSignal(field)) return null
        val v = read(field, nowMs, zone).valence
        return when {
            v <= LOW_MOOD_VALENCE -> "😔" to "有些沉重"
            v <= -VISUAL_VALENCE_THRESHOLD -> "😕" to "有点低落"
            v >= 20 -> "😊" to "开心"
            else -> null
        }
    }
}
