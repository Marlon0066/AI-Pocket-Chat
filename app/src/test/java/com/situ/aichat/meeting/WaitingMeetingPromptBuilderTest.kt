package com.situ.aichat.meeting

import com.situ.aichat.data.local.entity.MeetingAppointmentEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.MeetingStatus
import com.situ.aichat.data.model.MeetingTimeGranularity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-8（卷一 §7 · E9）：[WaitingMeetingPromptBuilder] 等待期与到达宽限期全矩阵单测。
 * 所有锁定文案在测试里重新逐字打出（不照抄实现）。
 */
class WaitingMeetingPromptBuilderTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val profile = UserProfileEntity(nickname = "阿哲")

    private fun instant(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant()

    private fun appt(
        scheduledAt: Long,
        granularity: MeetingTimeGranularity = MeetingTimeGranularity.EXACT,
        status: MeetingStatus = MeetingStatus.CONFIRMED,
        activity: String = "喝咖啡",
        location: String = "星巴克",
    ) = MeetingAppointmentEntity(
        uuid = "a1",
        characterUuid = "c1",
        conversationUuid = "conv1",
        status = status.raw,
        scheduledAt = scheduledAt,
        timeGranularity = granularity.raw,
        activity = activity,
        location = location,
    )

    @Test
    fun exact_20MinutesAfterScheduled_returnsArrivingGracePrompt() {
        val sched = instant(2026, 12, 8, 15, 0)
        val now = instant(2026, 12, 8, 15, 20)
        val out = WaitingMeetingPromptBuilder.build(appt(sched.toEpochMilli()), profile, now, zone)
        assertEquals(
            "【待见约定】\n你和阿哲约好了「今天 15:00」喝咖啡在星巴克，现在已经到约定时间了（正在等你赴约）。" +
                "如果阿哲在线上发消息说迟到、堵车或临时有事，你心里清楚这正是你们此刻的约定，自然地回应、关心或体谅对方即可，不要假装忘了这个约。",
            out,
        )
    }

    @Test
    fun exact_crossMidnightWithin3hGrace_displaysLastNightTime() {
        val sched = instant(2026, 12, 8, 23, 0)
        val now = instant(2026, 12, 9, 0, 30)
        val out = WaitingMeetingPromptBuilder.build(appt(sched.toEpochMilli()), profile, now, zone)
        assertEquals(
            "【待见约定】\n你和阿哲约好了「昨晚 23:00」喝咖啡在星巴克，现在已经到约定时间了（正在等你赴约）。" +
                "如果阿哲在线上发消息说迟到、堵车或临时有事，你心里清楚这正是你们此刻的约定，自然地回应、关心或体谅对方即可，不要假装忘了这个约。",
            out,
        )
    }

    @Test
    fun exact_pastGraceBy1Ms_returnsNull() {
        val sched = instant(2026, 12, 8, 15, 0)
        val exactDeadline = sched.plusSeconds(3L * 3600)
        // 恰在 3h 边界仍有效
        assertTrue(WaitingMeetingPromptBuilder.build(appt(sched.toEpochMilli()), profile, exactDeadline, zone) != null)
        // 超过 3h 1ms 失效
        assertNull(WaitingMeetingPromptBuilder.build(appt(sched.toEpochMilli()), profile, exactDeadline.plusMillis(1), zone))
    }

    @Test
    fun dayOnly_sameDay22_00HitsGrace_nextDay00_01Expires() {
        val sched = instant(2026, 12, 8, 19, 0)
        val sameDayNight = instant(2026, 12, 8, 22, 0)
        val nextDayPast = instant(2026, 12, 9, 0, 1)

        val out = WaitingMeetingPromptBuilder.build(
            appt(sched.toEpochMilli(), granularity = MeetingTimeGranularity.DAY_ONLY, activity = "看展", location = "美术馆"),
            profile,
            sameDayNight,
            zone,
        )
        assertEquals(
            "【待见约定】\n你和阿哲约好了「今天」看展在美术馆，今天随时可以出发赴约。" +
                "你心里记着这个约，聊到合适时可以自然提起或回应对方关于今天见面的安排，不要假装忘了。",
            out,
        )
        assertNull(
            WaitingMeetingPromptBuilder.build(
                appt(sched.toEpochMilli(), granularity = MeetingTimeGranularity.DAY_ONLY),
                profile,
                nextDayPast,
                zone,
            ),
        )
    }

    @Test
    fun futureConfirmed_remainsByteIdenticalToLegacyWaitingPrompt() {
        val sched = instant(2026, 12, 10, 15, 0)
        val now = instant(2026, 12, 8, 12, 0)
        val out = WaitingMeetingPromptBuilder.build(
            appt(sched.toEpochMilli(), granularity = MeetingTimeGranularity.EXACT, activity = "看电影", location = ""),
            profile,
            now,
            zone,
        )
        assertEquals(
            "【待见约定】\n你和阿哲约好了「2天后」看电影。这是你们之间真实的约定，你心里记着、会自然期待。" +
                "聊到合适时可以自然提起或表达期待，但不要每次都生硬复述——像真人一样偶尔想起即可。",
            out,
        )
    }

    @Test
    fun nonConfirmed_returnsNullEvenWithinWindow() {
        val sched = instant(2026, 12, 8, 15, 0)
        val now = instant(2026, 12, 8, 15, 10)
        assertNull(WaitingMeetingPromptBuilder.build(appt(sched.toEpochMilli(), status = MeetingStatus.PROPOSED), profile, now, zone))
    }
}
