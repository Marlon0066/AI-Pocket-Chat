package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.notification.NotificationScheduleRules
import java.time.Instant
import java.time.ZoneId

/**
 * 宠物温柔陪伴提醒预测器（卷三 §3.5 升级）：
 * 1) 散步归来提醒（[CATEGORY_WALK_DONE]）精准到 `walkStart + walkDurationMs`；
 * 2) AI 共育代养轻拍提醒（[CATEGORY_CO_PARENT]）距上次互动/代养 12h 后提醒查看小纸条；
 * 3) 既有饥饿预测（[CATEGORY_HUNGRY]）保持零破；
 * 4) [deferPastQuietHours] 将落入免打扰静默窗的闹钟统一顺延至静默结束时刻（安全处理跨午夜窗）。
 */
object PetReminderPredictor {

    /** 一条预测的提醒计划：类别 + 绝对触发时刻（epoch millis）。 */
    data class Plan(val category: String, val fireAtMillis: Long)

    const val CATEGORY_HUNGRY = "pet_hungry"
    const val CATEGORY_SICK = "pet_sick"
    const val CATEGORY_WALK_DONE = "pet_walk_done"
    const val CATEGORY_CO_PARENT = "pet_co_parent"

    /** 1:1 iOS：hunger ≥ 70 触发「饿」提醒。 */
    const val HUNGRY_THRESHOLD = 70

    /** 1:1 iOS：连续 5 天（updateNeglectPhase `days >= 5`）无互动进入 sick（保留常量供旧闹钟清理）。 */
    const val SICK_DAYS = 5

    /** AI 代养轻拍提醒延迟（与 [PetCoParentService.CO_PARENT_AWAY_THRESHOLD_MS] 单源 12h 对齐）。 */
    const val CO_PARENT_NOTICE_DELAY_MS: Long = PetCoParentService.CO_PARENT_AWAY_THRESHOLD_MS

    private const val HOUR_MILLIS = 3_600_000L

    /** 已饿时给一个自然的提醒窗口（= iOS `UNTimeIntervalNotificationTrigger(timeInterval: 30*60)`）。 */
    const val WARMUP_MILLIS = 30 * 60 * 1000L

    /**
     * 将落入免打扰静默时段的闹钟顺延至静默结束时刻；未开免打扰或不在静默窗内则原样返回。
     * 跨午夜静默窗（如 23:00–07:30）：23:30 顺延至次日 07:30，03:00 顺延至当日 07:30。
     */
    fun deferPastQuietHours(
        fireAtMillis: Long,
        settings: AppSettings,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        if (!settings.quietHoursEnabled) return fireAtMillis
        val zdt = Instant.ofEpochMilli(fireAtMillis).atZone(zone)
        val minute = zdt.hour * 60 + zdt.minute
        if (!NotificationScheduleRules.isInQuietHours(minute, settings.quietHoursStartMinute, settings.quietHoursEndMinute)) {
            return fireAtMillis
        }
        val endMin = settings.quietHoursEndMinute.coerceIn(0, 1439)
        val endToday = zdt.toLocalDate().atTime(endMin / 60, endMin % 60).atZone(zone)
        val endTodayMs = endToday.toInstant().toEpochMilli()
        return if (endTodayMs > fireAtMillis) {
            endTodayMs
        } else {
            endToday.plusDays(1).toInstant().toEpochMilli()
        }
    }

    /**
     * 算出该宠物主提醒计划（优先散步归来；否则沿用既有饥饿预测公式）。
     * @param now 现在（epoch millis；注入便于单测）。
     */
    fun computePlan(pet: CharacterPetEntity, settings: AppSettings, now: Long): Plan? {
        // 优先级 1：正在散步 → 精准到散步归来时刻（即便 lastInteractionDate == null 也支持）
        val walkEndAt = activeWalkEndMillis(pet, now)
        if (walkEndAt != null) {
            return Plan(CATEGORY_WALK_DONE, walkEndAt)
        }

        // 优先级 2：既有饥饿提醒逻辑（从未互动过 → 无衰减基线早退）
        val lastInteraction = pet.lastInteractionDate ?: return null
        val decayBase = pet.metadata.lastDecayDate ?: lastInteraction

        // 零负罪软养护模式永不进入 SICK，彻底停发焦虑型生病提醒（保留 CATEGORY_SICK 常量供旧闹钟清理）。
        val rate = settings.petHungerDecayPerHour
        val hungryAt: Long? = when {
            pet.hunger >= HUNGRY_THRESHOLD -> now + WARMUP_MILLIS
            rate <= 0 -> null
            else -> {
                val hoursToHungry = (HUNGRY_THRESHOLD - pet.hunger).toDouble() / rate
                val t = decayBase + (hoursToHungry * HOUR_MILLIS).toLong()
                if (t > now) t else now + WARMUP_MILLIS
            }
        }
        return hungryAt?.let { Plan(CATEGORY_HUNGRY, it) }
    }

    /**
     * 计算 AI 共育代养轻拍提醒计划：距上次互动/代养满 12h 提醒用户来看看 TA 留的小纸条。
     * 正在散步或已超 12h（待回前台自动代养，不排过期闹钟）或从未互动时返回 null。
     */
    fun computeCoParentPlan(pet: CharacterPetEntity, now: Long): Plan? {
        val lastInteraction = pet.lastInteractionDate ?: return null
        if (activeWalkEndMillis(pet, now) != null) return null
        val base = maxOf(lastInteraction, pet.metadata.lastCoParentAt ?: 0L)
        val dueAt = base + CO_PARENT_NOTICE_DELAY_MS
        return if (dueAt > now) Plan(CATEGORY_CO_PARENT, dueAt) else null
    }

    private fun activeWalkEndMillis(pet: CharacterPetEntity, now: Long): Long? {
        val walkStart = pet.metadata.walkStartTime ?: return null
        val walkDur = pet.metadata.walkDurationMs.takeIf { it > 0L } ?: PetWalkService.WALK_DURATION_MS
        val endAt = walkStart + walkDur
        return endAt.takeIf { it > now }
    }
}
