package com.situ.aichat.prompt.saver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-4（卷一 §7 · E4/E15）：[CacheDayWindow.startOfCalendarDaysAgo] 自然日零点回溯纯逻辑单测。
 */
class CacheDayWindowTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(shanghai).toInstant().toEpochMilli()

    @Test
    fun sameLocalDay_morningAndLateNight_returnIdenticalCutoff() {
        val morning = at(2026, 12, 8, 9, 0)
        val lateNight = at(2026, 12, 8, 23, 50)
        val expected7Days = at(2026, 12, 1, 0, 0)
        val expected1Day = at(2026, 12, 7, 0, 0)

        assertEquals(expected7Days, CacheDayWindow.startOfCalendarDaysAgo(morning, 7L, shanghai))
        assertEquals(expected7Days, CacheDayWindow.startOfCalendarDaysAgo(lateNight, 7L, shanghai))
        assertEquals(expected1Day, CacheDayWindow.startOfCalendarDaysAgo(morning, 1L, shanghai))
        assertEquals(expected1Day, CacheDayWindow.startOfCalendarDaysAgo(lateNight, 1L, shanghai))
    }

    @Test
    fun crossingMidnight_advancesToNextDayZero() {
        val beforeMidnight = at(2026, 12, 8, 23, 59, 59)
        val afterMidnight = at(2026, 12, 9, 0, 0, 1)

        assertEquals(at(2026, 12, 1, 0, 0), CacheDayWindow.startOfCalendarDaysAgo(beforeMidnight, 7L, shanghai))
        assertEquals(at(2026, 12, 2, 0, 0), CacheDayWindow.startOfCalendarDaysAgo(afterMidnight, 7L, shanghai))
        assertTrue(
            CacheDayWindow.startOfCalendarDaysAgo(afterMidnight, 7L, shanghai) >
                CacheDayWindow.startOfCalendarDaysAgo(beforeMidnight, 7L, shanghai),
        )
    }

    @Test
    fun negativeDaysAgo_clampedToZero_returnsTodayStart() {
        val noon = at(2026, 12, 8, 12, 30)
        val todayStart = at(2026, 12, 8, 0, 0)

        assertEquals(todayStart, CacheDayWindow.startOfCalendarDaysAgo(noon, 0L, shanghai))
        assertEquals(todayStart, CacheDayWindow.startOfCalendarDaysAgo(noon, -5L, shanghai))
    }
}
