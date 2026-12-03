package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.LogDailyStatEntity
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * T1-5（状态与日志重构·卷一 §7 · E1/E9）：
 * 7d/30d 窗口与上期环比、0 除保护、缓存 4 档边界、4 场景占比和=100%、Top5 角色与跨时区一致性。
 */
class LogRichTrendModelTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val todayKey = "2026-12-02"

    @Test
    fun emptyStats_returnsZeroBarsAndNullDeltas() {
        val state = buildRichTrend(
            stats = emptyList(),
            recentRows = emptyList(),
            characters = emptyList(),
            range = TrendRange.WEEK,
            todayKey = todayKey,
            zone = zone,
        )
        assertTrue(state.empty)
        assertEquals(7, state.days.size)
        assertEquals(6, state.defaultSelectedDayIndex)
        assertNull(state.callsDeltaPercent)
        assertNull(state.cacheRateDeltaPoints)
        assertNull(state.smoothnessPercent)
        assertEquals(LogCacheGrade.UNREPORTED, state.cacheGrade)
        assertTrue(state.sceneBreakdown.all { it.sharePercent == 0 })
    }

    @Test
    fun weekAndMonthDeltas_handleZeroPreviousAndExactPercent() {
        val stats = listOf(
            // 上期 7 天内（2026-11-19..2026-11-25）
            LogDailyStatEntity("2026-11-22", "m1", LogSource.CHAT, calls = 10, failures = 0, promptTokens = 1000, completionTokens = 200, cacheHitTokens = 500, cacheMissTokens = 500),
            // 当期 7 天内（2026-11-26..2026-12-02）
            LogDailyStatEntity("2026-12-01", "m1", LogSource.CHAT, calls = 15, failures = 1, promptTokens = 2000, completionTokens = 400, cacheHitTokens = 1400, cacheMissTokens = 600),
        )
        val week = buildRichTrend(stats, emptyList(), emptyList(), TrendRange.WEEK, todayKey, zone)
        assertFalse(week.empty)
        assertEquals(15, week.totalCalls)
        assertEquals(50, week.callsDeltaPercent) // (15-10)/10 = +50%
        assertEquals(70, week.chatCacheRatePercent)
        assertEquals(20, week.cacheRateDeltaPoints) // 70 - 50 = +20pp
        assertEquals(LogCacheGrade.EXCELLENT, week.cacheGrade)
        assertEquals(93, week.smoothnessPercent) // 14/15 = 93.33 -> 93
        assertEquals(5, week.defaultSelectedDayIndex) // 2026-12-01 是 7 天数组第 6 根（index 5）

        // 30 天窗口：上期 0 调用 → callsDeltaPercent 必为 null
        val month = buildRichTrend(stats, emptyList(), emptyList(), TrendRange.MONTH, todayKey, zone)
        assertEquals(30, month.days.size)
        assertEquals(25, month.totalCalls)
        assertNull("上期调用为 0 时绝不返回虚假百分比", month.callsDeltaPercent)
    }

    @Test
    fun cacheGradeBoundaries_70_40_39_null() {
        fun gradeFor(hit: Long, miss: Long): LogCacheGrade {
            val s = listOf(LogDailyStatEntity(todayKey, "m", LogSource.CHAT, calls = 1, failures = 0, promptTokens = 100, completionTokens = 10, cacheHitTokens = hit, cacheMissTokens = miss))
            return buildRichTrend(s, emptyList(), emptyList(), TrendRange.WEEK, todayKey, zone).cacheGrade
        }
        assertEquals(LogCacheGrade.EXCELLENT, gradeFor(70, 30))
        assertEquals(LogCacheGrade.GOOD, gradeFor(69, 31))
        assertEquals(LogCacheGrade.GOOD, gradeFor(40, 60))
        assertEquals(LogCacheGrade.LOW, gradeFor(39, 61))
        assertEquals(LogCacheGrade.UNREPORTED, gradeFor(0, 0))
    }

    @Test
    fun sceneBreakdown_sumsToExact100PercentWithLargestRemainder() {
        // 3 个非空场景各占 1/3，最大余数法应分出 34 + 33 + 33 + 0 = 100
        val stats = listOf(
            LogDailyStatEntity(todayKey, "m", LogSource.CHAT, calls = 1, failures = 0, promptTokens = 100, completionTokens = 0, cacheHitTokens = 0, cacheMissTokens = 0),
            LogDailyStatEntity(todayKey, "m", LogSource.MEMORY_SUMMARY, calls = 1, failures = 0, promptTokens = 100, completionTokens = 0, cacheHitTokens = 0, cacheMissTokens = 0),
            LogDailyStatEntity(todayKey, "m", LogSource.DIARY_GENERATION, calls = 1, failures = 0, promptTokens = 100, completionTokens = 0, cacheHitTokens = 0, cacheMissTokens = 0),
        )
        val state = buildRichTrend(stats, emptyList(), emptyList(), TrendRange.WEEK, todayKey, zone)
        assertEquals(100, state.sceneBreakdown.sumOf { it.sharePercent })
        assertEquals(listOf(34, 33, 33, 0), state.sceneBreakdown.map { it.sharePercent })
    }

    @Test
    fun topCharacters_excludesSystemTakesTop5_andComputesLatencySample() {
        val tsToday = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val chars = (1..6).map { i -> CharacterEntity(uuid = "c$i", name = "角色$i", creationDate = 0L) }
        val rows = mutableListOf<LogListRow>()
        // 系统任务不应进 Top5
        repeat(10) { idx ->
            rows += LogListRow(id = 100L + idx, timestampMillis = tsToday, characterName = "", durationMillis = 1000L)
        }
        // c1..c6 分别 1..6 次
        var nextId = 1L
        for (i in 1..6) {
            repeat(i) { idx ->
                rows += LogListRow(
                    id = nextId++,
                    timestampMillis = tsToday,
                    characterUuid = "c$i",
                    source = if (idx == 0) LogSource.DIARY_GENERATION else LogSource.CHAT,
                    isSuccess = !(i == 6 && idx == 0),
                    durationMillis = if (i == 6) 16_000L else 2_000L,
                    cacheHitTokens = if (i == 6 && idx > 0) 60 else 0,
                    cacheMissTokens = if (i == 6 && idx > 0) 40 else 0,
                )
            }
        }
        val state = buildRichTrend(emptyList(), rows, chars, TrendRange.WEEK, todayKey, zone)
        assertEquals(listOf("c6", "c5", "c4", "c3", "c2"), state.topCharacters.map { it.key })
        val top = state.topCharacters.first()
        assertEquals(5, top.chatCalls)
        assertEquals(1, top.backgroundCalls)
        assertEquals(60, top.cacheRatePercent)
        assertEquals(1, top.failures)
        assertEquals(31, state.latencySampleCount) // 10 system + 21 chars
        assertEquals(6, state.slowTurnCount) // c6 的 6 条 >= 15s
    }
}
