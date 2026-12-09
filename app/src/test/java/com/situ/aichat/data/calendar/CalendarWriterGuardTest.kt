package com.situ.aichat.data.calendar

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.provider.CalendarContract
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-4（E6）：`CalendarWriter` 安全护栏测试：
 * - `end < start` 钳制 `>= start + 60_000L`；
 * - 同日历 ±60s 内同标题事件幂等跳过不重复插入；
 * - `updateEvent` 仅传新 `startMillis` 不传 `endMillis` 时自动读取原时长保合法区间。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarWriterGuardTest {

    private lateinit var context: Context
    private lateinit var resolver: ContentResolver
    private lateinit var writer: CalendarWriter

    @Before
    fun setUp() {
        context = mockk(relaxed = true)
        resolver = mockk(relaxed = true)
        every { context.contentResolver } returns resolver
        every { context.checkPermission(Manifest.permission.WRITE_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { context.checkPermission(Manifest.permission.READ_CALENDAR, any(), any()) } returns PackageManager.PERMISSION_GRANTED
        writer = CalendarWriter(context)
    }

    private fun stubDefaultCalendar(calendarId: Long = 1L) {
        val cursor = MatrixCursor(
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            ),
        ).apply {
            addRow(arrayOf<Any?>(calendarId, 1, CalendarContract.Calendars.CAL_ACCESS_OWNER))
        }
        every {
            resolver.query(CalendarContract.Calendars.CONTENT_URI, any(), any(), any(), any())
        } returns cursor
    }

    @Test
    fun `clampEndMillis enforces minimum 60s and default 1h`() {
        val start = 1_700_000_000_000L
        assertEquals(start + CalendarWriter.DEFAULT_EVENT_DURATION_MS, CalendarWriter.clampEndMillis(start, null))
        assertEquals(start + CalendarWriter.MIN_EVENT_DURATION_MS, CalendarWriter.clampEndMillis(start, start - 5_000L))
        assertEquals(start + CalendarWriter.MIN_EVENT_DURATION_MS, CalendarWriter.clampEndMillis(start, start + 10_000L))
        assertEquals(start + 120_000L, CalendarWriter.clampEndMillis(start, start + 120_000L))
    }

    @Test
    fun `createEvent clamps invalid endMillis and skips duplicate within 60s window`() = runBlocking {
        stubDefaultCalendar(7L)
        val start = 1_700_000_000_000L
        // 首次查无重复
        val emptyEvents = MatrixCursor(arrayOf(CalendarContract.Events._ID, CalendarContract.Events.TITLE))
        every {
            resolver.query(CalendarContract.Events.CONTENT_URI, any(), any(), any(), any())
        } returns emptyEvents
        val valuesSlot = slot<ContentValues>()
        every {
            resolver.insert(CalendarContract.Events.CONTENT_URI, capture(valuesSlot))
        } returns ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, 55L)

        val firstRes = writer.createEvent(
            title = "开会",
            startMillis = start,
            endMillis = start - 30_000L,
            notes = null,
            location = null,
            addSystemReminder = false,
        )

        assertEquals(CalendarCreateResult.CREATED, firstRes)
        assertEquals(start + CalendarWriter.MIN_EVENT_DURATION_MS, valuesSlot.captured.getAsLong(CalendarContract.Events.DTEND))
        verify(exactly = 1) { resolver.insert(CalendarContract.Events.CONTENT_URI, any()) }

        // 第二次同标题在 ±60s 内已存在 → 幂等跳过，不再调用 insert，且返回 SKIPPED_DUPLICATE
        stubDefaultCalendar(7L)
        val dupEvents = MatrixCursor(arrayOf(CalendarContract.Events._ID, CalendarContract.Events.TITLE)).apply {
            addRow(arrayOf<Any?>(55L, " 开会 "))
        }
        every {
            resolver.query(CalendarContract.Events.CONTENT_URI, any(), any(), any(), any())
        } returns dupEvents

        val dupRes = writer.createEvent(
            title = "开会",
            startMillis = start + 30_000L,
            endMillis = null,
            notes = null,
            location = null,
            addSystemReminder = false,
        )
        assertEquals(CalendarCreateResult.SKIPPED_DUPLICATE, dupRes)
        verify(exactly = 1) { resolver.insert(CalendarContract.Events.CONTENT_URI, any()) }
    }

    @Test
    fun `updateEvent preserves original duration when only startMillis is updated`() = runBlocking {
        val eventId = 88L
        val eventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val oldStart = 1_700_000_000_000L
        val oldEnd = oldStart + 7_200_000L // 原时长 2 小时
        val existingCursor = MatrixCursor(arrayOf(CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND)).apply {
            addRow(arrayOf(oldStart, oldEnd))
        }
        every { resolver.query(eventUri, any(), any(), any(), any()) } returns existingCursor
        val valuesSlot = slot<ContentValues>()
        every { resolver.update(eventUri, capture(valuesSlot), null, null) } returns 1

        val newStart = oldStart + 10_000_000L
        writer.updateEvent(eventId = eventId, title = null, startMillis = newStart, endMillis = null, notes = null, location = null)

        assertEquals(newStart, valuesSlot.captured.getAsLong(CalendarContract.Events.DTSTART))
        assertEquals(newStart + 7_200_000L, valuesSlot.captured.getAsLong(CalendarContract.Events.DTEND))
    }

    @Test
    fun `updateEvent clamps endMillis when both start and invalid end are supplied`() = runBlocking {
        val eventId = 89L
        val eventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val valuesSlot = slot<ContentValues>()
        every { resolver.update(eventUri, capture(valuesSlot), null, null) } returns 1

        val newStart = 1_700_000_000_000L
        writer.updateEvent(eventId = eventId, title = null, startMillis = newStart, endMillis = newStart - 10_000L, notes = null, location = null)

        assertEquals(newStart + CalendarWriter.MIN_EVENT_DURATION_MS, valuesSlot.captured.getAsLong(CalendarContract.Events.DTEND))
    }
}
