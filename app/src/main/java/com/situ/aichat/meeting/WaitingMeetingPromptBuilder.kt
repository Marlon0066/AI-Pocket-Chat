package com.situ.aichat.meeting

import com.situ.aichat.data.local.entity.MeetingAppointmentEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.MeetingStatus
import com.situ.aichat.data.model.MeetingTimeGranularity
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 渲染等待期与到达宽限期（`EXACT` 3h / `DAY_ONLY`·`VAGUE` 当日）的 `【待见约定】` 提示段。
 * 纯函数单源：段标题刻意避开 `DirtyMessageDetector` 保留的 `【见面 · 】`/`【长期事实】`/`【你今天完整的日程】`。
 */
object WaitingMeetingPromptBuilder {

    fun build(
        appt: MeetingAppointmentEntity,
        userProfile: UserProfileEntity?,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        if (MeetingStatus.fromRaw(appt.status) != MeetingStatus.CONFIRMED) return null
        val granularity = MeetingTimeGranularity.fromRaw(appt.timeGranularity)
        val nowMillis = now.toEpochMilli()
        if (!MeetingArrivalPolicy.isWithinArrivalWindow(appt.scheduledAt, granularity, nowMillis, zone)) return null

        val userName = userProfile?.nickname?.takeIf { it.isNotEmpty() } ?: "对方"
        val what = listOfNotNull(
            appt.activity.takeIf { it.isNotBlank() },
            appt.location.takeIf { it.isNotBlank() }?.let { "在$it" },
        ).joinToString("").ifEmpty { "见面" }

        if (appt.scheduledAt > nowMillis) {
            val countdown = MeetingDisplayFormatter.countdownText(appt.scheduledAt, granularity, nowMillis, zone)
            return "【待见约定】\n你和${userName}约好了「$countdown」$what。这是你们之间真实的约定，你心里记着、会自然期待。" +
                "聊到合适时可以自然提起或表达期待，但不要每次都生硬复述——像真人一样偶尔想起即可。"
        }

        if (granularity == MeetingTimeGranularity.EXACT) {
            val schedDt = Instant.ofEpochMilli(appt.scheduledAt).atZone(zone)
            val nowDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val daysDiff = ChronoUnit.DAYS.between(schedDt.toLocalDate(), nowDate)
            val whenText = when (daysDiff) {
                0L -> "今天 %02d:%02d".format(Locale.ROOT, schedDt.hour, schedDt.minute)
                1L -> "昨晚 %02d:%02d".format(Locale.ROOT, schedDt.hour, schedDt.minute)
                else -> MeetingDisplayFormatter.whenDisplay(appt.scheduledAt, MeetingTimeGranularity.EXACT, zone, Locale.CHINESE)
            }
            return "【待见约定】\n你和${userName}约好了「$whenText」$what，现在已经到约定时间了（正在等你赴约）。" +
                "如果${userName}在线上发消息说迟到、堵车或临时有事，你心里清楚这正是你们此刻的约定，自然地回应、关心或体谅对方即可，不要假装忘了这个约。"
        }

        return "【待见约定】\n你和${userName}约好了「今天」$what，今天随时可以出发赴约。" +
            "你心里记着这个约，聊到合适时可以自然提起或回应对方关于今天见面的安排，不要假装忘了。"
    }
}
