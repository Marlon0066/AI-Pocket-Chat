package com.situ.aichat.pet

import com.situ.aichat.data.model.RelationshipQuality
import kotlin.math.max
import kotlin.math.min

/**
 * 领养解锁条件（卷二放宽门槛）：纯函数，便于单测。
 * 基础领养条件：陪伴 ≥ 3 天 && 消息 ≥ 50 条。
 * 奇幻灵宠（龙/独角兽/精灵）自选解锁：陪伴 ≥ 14 天 || 消息 ≥ 200 条 || 信任 ≥ 40。
 */
object PetAdoptionRules {

    const val REQUIRED_COMPANION_DAYS: Int = 3
    const val REQUIRED_MESSAGES: Int = 50
    const val FANTASY_DAYS: Int = 14
    const val FANTASY_MESSAGES: Int = 200
    const val FANTASY_TRUST: Int = 40

    /** 陪伴天数 = 24h 整段数 + 1（创建当天算第 1 天）。 */
    fun companionDays(creationDate: Long, now: Long): Int =
        max(((now - creationDate) / 86_400_000L).toInt() + 1, 1)

    fun evaluate(
        rq: RelationshipQuality,
        creationDate: Long,
        messageCount: Int,
        now: Long = System.currentTimeMillis(),
    ): AdoptionEligibility {
        val days = companionDays(creationDate, now)
        val progress = AdoptionProgress(days, rq.trust, rq.familiarity, rq.closeness, messageCount)
        val canAdopt = days >= REQUIRED_COMPANION_DAYS && messageCount >= REQUIRED_MESSAGES
        return AdoptionEligibility(canAdopt, progress)
    }

    /** 奇幻 3 物种（小龙/独角兽/精灵）深度羁绊解锁判定：三项满足任一即解锁。 */
    fun canChooseFantasySpecies(
        rq: RelationshipQuality,
        creationDate: Long,
        messageCount: Int,
        now: Long = System.currentTimeMillis(),
    ): Boolean = companionDays(creationDate, now) >= FANTASY_DAYS ||
        messageCount >= FANTASY_MESSAGES ||
        rq.trust >= FANTASY_TRUST
}

data class AdoptionEligibility(val canAdopt: Boolean, val progress: AdoptionProgress)

/** 领养进度（保留 5 字段构造签名兼容调用方；总进度按陪伴 3 天与对话 50 条等权平均）。 */
data class AdoptionProgress(
    val companionDays: Int,
    val trust: Int,
    val familiarity: Int,
    val closeness: Int,
    val messageCount: Int,
) {
    val companionDaysPercent: Float get() = min(1f, companionDays / 3f)
    val trustPercent: Float get() = min(1f, trust / 40f)
    val familiarityPercent: Float get() = min(1f, familiarity / 35f)
    val closenessPercent: Float get() = min(1f, closeness / 30f)
    val messageCountPercent: Float get() = min(1f, messageCount / 50f)

    /** 总体完成度（陪伴天数与对话条数 2 项等权平均）。 */
    val overallPercent: Float
        get() = (companionDaysPercent + messageCountPercent) / 2f
}
