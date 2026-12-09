package com.situ.aichat.data.calendar

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import com.situ.aichat.prompt.CalendarItemParser
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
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

    // ── Agent 卷二 T1-1：resolveQueryDateRange & listEventsForRange ──

    @Test fun t1_1_resolveQueryDateRange_defaultsClampAndInverted() {
        val now = ms(2026, 12, 8, 10, 0)
        // 缺省：今日起 7 天（含首尾 = today .. today+6）
        assertEquals(
            LocalDate.of(2026, 12, 8) to LocalDate.of(2026, 12, 14),
            CalendarReader.resolveQueryDateRange(null, null, now, zone),
        )
        // 合法指定区间（支持 ISO 时间前缀回退）
        assertEquals(
            LocalDate.of(2026, 12, 10) to LocalDate.of(2026, 12, 15),
            CalendarReader.resolveQueryDateRange("2026-12-10T08:00:00", "2026-12-15", now, zone),
        )
        // 倒置 date_to < date_from：钳成单日
        assertEquals(
            LocalDate.of(2026, 12, 20) to LocalDate.of(2026, 12, 20),
            CalendarReader.resolveQueryDateRange("2026-12-20", "2026-12-10", now, zone),
        )
        // 超 31 天跨度：钳至含首尾 31 天（start .. start+30）
        assertEquals(
            LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31),
            CalendarReader.resolveQueryDateRange("2026-12-01", "2027-02-01", now, zone),
        )
    }

    @Test fun t1_1_listEventsForRange_noPermission_empty_andTruncatedOver30() = runBlocking {
        val now = ms(2026, 12, 8, 10, 0)
        // 1) 无权限
        val noPermCtx = mockk<Context>()
        every { noPermCtx.checkPermission(Manifest.permission.READ_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_DENIED
        val noPermRes = CalendarReader(noPermCtx).listEventsForRange("2026-12-08", "2026-12-14", now, zone)
        assertEquals(CalendarReader.ListRangeStatus.NO_PERMISSION, noPermRes.status)
        assertNull(noPermRes.upcoming)

        // 2) 空区间
        val resolver = mockk<ContentResolver>()
        every { resolver.query(any(), any(), any(), any(), any()) } returns null
        val ctx = mockk<Context>()
        every { ctx.checkPermission(Manifest.permission.READ_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { ctx.contentResolver } returns resolver
        val reader = CalendarReader(ctx)

        val emptyRes = reader.listEventsForRange("2026-12-10", "2026-12-12", now, zone)
        assertEquals(CalendarReader.ListRangeStatus.EMPTY, emptyRes.status)
        assertEquals("2026-12-10", emptyRes.startDate)
        assertEquals("2026-12-12", emptyRes.endDate)
        assertNull(emptyRes.upcoming)
        assertFalse(emptyRes.truncated)

        // 3) 超 30 条事件（35 条）→ 截断为 30 条，totalCount=35, truncated=true
        val cursor = MatrixCursor(
            arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.EVENT_ID,
            ),
        ).apply {
            for (i in 1..35) {
                addRow(
                    arrayOf<Any?>(
                        "日程$i",
                        ms(2026, 12, 10, 9, 0) + i * 3_600_000L,
                        ms(2026, 12, 10, 10, 0) + i * 3_600_000L,
                        null,
                        1000L + i,
                    ),
                )
            }
        }
        every { resolver.query(any(), any(), any(), any(), any()) } returns cursor
        val fullRes = reader.listEventsForRange("2026-12-10", "2026-12-20", now, zone)
        assertEquals(CalendarReader.ListRangeStatus.EVENTS, fullRes.status)
        assertEquals(35, fullRes.totalCount)
        assertTrue(fullRes.truncated)
        val upcoming = requireNotNull(fullRes.upcoming)
        assertEquals(30, upcoming.eventRefMap.size)
        assertEquals(30, upcoming.text.lines().size)
    }

    // ── Agent 卷二 T1-2：不撞号复用 + CalendarItemParser 解析兼容 ──

    @Test fun t1_2_formatEventsBlockWithExistingRefs_reusesExistingIdsAndMonotonicallyAllocates() {
        val now = ms(2026, 12, 8, 10, 0)
        val existing = mapOf("#E1" to 101L, "#E2" to 102L)
        val events = listOf(
            CalendarReader.CalEvent("周会", ms(2026, 12, 8, 14, 0), ms(2026, 12, 8, 15, 0), "3F", eventId = 101L),
            CalendarReader.CalEvent("看牙", ms(2026, 12, 11, 10, 0), ms(2026, 12, 11, 11, 0), "口腔医院", eventId = 205L),
            CalendarReader.CalEvent("聚餐", ms(2026, 12, 12, 19, 0), ms(2026, 12, 12, 21, 0), null, eventId = 206L),
            // 周期事件二次出现（同 eventId=205）→ 复用 #E3 不另起编号
            CalendarReader.CalEvent("看牙", ms(2026, 12, 18, 10, 0), ms(2026, 12, 18, 11, 0), "口腔医院", eventId = 205L),
        )
        val block = CalendarReader.formatEventsBlockWithExistingRefs(events, now, zone, existing)
        assertEquals(mapOf("#E1" to 101L, "#E3" to 205L, "#E4" to 206L), block.eventRefMap)
        val lines = block.text.lines()
        assertEquals(4, lines.size)
        assertTrue(lines[0].startsWith("[#E1] 周会（"))
        assertTrue(lines[1].startsWith("[#E3] 看牙（"))
        assertTrue(lines[2].startsWith("[#E4] 聚餐（"))
        assertTrue(lines[3].startsWith("[#E3] 看牙（"))

        // CalendarItemParser 精确解析所有递增编号行
        val parsed = CalendarItemParser.parse(block.text)
        val items = parsed.filterIsInstance<CalendarItemParser.Segment.Item>().map { it.item }
        assertEquals(4, items.size)
        assertEquals(listOf(1, 3, 4, 3), items.map { it.index })
        assertEquals(listOf("周会", "看牙", "聚餐", "看牙"), items.map { it.title })
    }

    @Test fun r1_hardening_listEventsForRange_degradesToEmptyWhenOemProviderThrows() = runBlocking {
        val resolver = mockk<ContentResolver>()
        every { resolver.query(any(), any(), any(), any(), any()) } throws IllegalArgumentException("OEM provider bug")
        val ctx = mockk<Context>()
        every { ctx.checkPermission(Manifest.permission.READ_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { ctx.contentResolver } returns resolver

        val res = CalendarReader(ctx).listEventsForRange("2026-12-10", "2026-12-12", ms(2026, 12, 8, 10, 0), zone)
        assertEquals(CalendarReader.ListRangeStatus.EMPTY, res.status)
        assertNull(res.upcoming)
    }
}
