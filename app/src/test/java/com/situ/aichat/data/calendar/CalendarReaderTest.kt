package com.situ.aichat.data.calendar

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 日历事件格式化纯函数单测（P5.3a / P5.3b / P12.6 D7）+ 卷二 E13 查询窗行为测试。格式 **D7 后**：`[#E{n}] 标题（相对日 M月d日 HH:mm~HH:mm · 地点）`
 * ——标题在前、时间(+地点)入括号，使卡片解析器 splitTitleAndDate（括号即日期）正确得 标题/时间·地点（修 iOS 格式器↔解析器
 * 错配，有意偏离 iOS）。相对日来自 DateFormatters.relativeDay；P5.3b 增 `#E{n}` → 事件 id 映射断言。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarReaderTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun formatEventsBlock_refsRelativeTimeTitleLocation() {
        val now = ms(2026, 5, 31, 10, 0)
        val events = listOf(
            CalendarReader.CalEvent("开会", ms(2026, 5, 31, 14, 0), ms(2026, 5, 31, 15, 0), "A会议室"),
            CalendarReader.CalEvent("体检", ms(2026, 6, 1, 9, 0), ms(2026, 6, 1, 10, 0), null),
        )
        val block = CalendarReader.formatEventsBlock(events, now, zone)
        assertEquals(
            "[#E1] 开会（今天 5月31日 14:00~15:00 · A会议室）\n" +
                "[#E2] 体检（明天 6月1日 09:00~10:00）",
            block.text,
        )
    }

    @Test fun formatEventsBlock_blankTitleFallbackAndBlankLocationDropped() {
        val now = ms(2026, 5, 31, 10, 0)
        val events = listOf(
            CalendarReader.CalEvent("  ", ms(2026, 5, 31, 14, 0), ms(2026, 5, 31, 15, 0), "   "),
        )
        assertEquals(
            "[#E1] 无标题（今天 5月31日 14:00~15:00）",
            CalendarReader.formatEventsBlock(events, now, zone).text,
        )
    }

    @Test fun formatEventsBlock_buildsRefMapToEventIds() {
        val now = ms(2026, 5, 31, 10, 0)
        val events = listOf(
            CalendarReader.CalEvent("开会", ms(2026, 5, 31, 14, 0), ms(2026, 5, 31, 15, 0), null, eventId = 42L),
            CalendarReader.CalEvent("体检", ms(2026, 6, 1, 9, 0), ms(2026, 6, 1, 10, 0), null, eventId = 99L),
        )
        assertEquals(mapOf("#E1" to 42L, "#E2" to 99L), CalendarReader.formatEventsBlock(events, now, zone).eventRefMap)
    }

    @Test fun e13_upcomingWindowStart_stableDailyWindowPinsToStartOfDay() {
        val now1 = ms(2026, 11, 28, 10, 5)
        val now2 = ms(2026, 11, 28, 18, 45)
        val startOfDay = ms(2026, 11, 28, 0, 0)
        // stableDailyWindow=true：当天任意时刻起点均固定 0 点（已结束事件不移出，#E1/#E2 编号不重排）
        assertEquals(startOfDay, CalendarReader.upcomingWindowStart(now1, zone, stableDailyWindow = true))
        assertEquals(startOfDay, CalendarReader.upcomingWindowStart(now2, zone, stableDailyWindow = true))
        // stableDailyWindow=false（及默认行为）：起点为 nowMillis
        assertEquals(now1, CalendarReader.upcomingWindowStart(now1, zone, stableDailyWindow = false))
    }

    @Test fun e13_upcomingEventsStableQueriesStartOfDay_upcomingRawEventsUnaffected() = runBlocking {
        val queriedUris = mutableListOf<Uri>()
        val resolver = mockk<ContentResolver>()
        every { resolver.query(any(), any(), any(), any(), any()) } answers {
            queriedUris.add(firstArg())
            null
        }
        val context = mockk<Context>()
        every { context.checkPermission(Manifest.permission.READ_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { context.contentResolver } returns resolver

        val reader = CalendarReader(context)
        val now = ms(2026, 11, 28, 10, 5)
        val startOfDay = ms(2026, 11, 28, 0, 0)
        val endOfWin = ms(2026, 11, 30, 0, 0)

        reader.upcomingEvents(now, zone, stableDailyWindow = true)
        reader.upcomingEvents(now, zone, stableDailyWindow = false)
        reader.upcomingRawEvents(now, zone)

        assertEquals(3, queriedUris.size)
        assertTrue("stableDailyWindow=true 查询起点=当日 0 点：${queriedUris[0]}", queriedUris[0].toString().endsWith("/$startOfDay/$endOfWin"))
        assertTrue("stableDailyWindow=false 查询起点=nowMillis：${queriedUris[1]}", queriedUris[1].toString().endsWith("/$now/$endOfWin"))
        assertTrue("upcomingRawEvents 通知排程窗口起点恒为 nowMillis：${queriedUris[2]}", queriedUris[2].toString().endsWith("/$now/$endOfWin"))
    }
}
