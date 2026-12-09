package com.situ.aichat.data.calendar

import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationMediaCleaner
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.CalendarNotificationScheduler
import com.situ.aichat.ui.chat.ChatCalendarActionHandler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-3（E4）：日历确认卡入队锁定 `resolvedEventId` + 原日程标题/时间快照；
 * 刷新 `refMap` 后确认仍精准操作原 `eventId`；连续多条排队追加不覆盖；删无图会话同步清队列。
 */
class PendingCalendarActionStoreTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `enqueue appends without overwriting and popHead pops FIFO`() {
        val store = PendingCalendarActionStore()
        val item1 = PendingCalendarItem(action = CalendarAction(CalendarActionType.CREATE_EVENT, title = "A"))
        val item2 = PendingCalendarItem(action = CalendarAction(CalendarActionType.CREATE_EVENT, title = "B"))

        store.enqueue("c1", listOf(item1))
        store.enqueue("c1", listOf(item2))
        assertEquals(listOf("A", "B"), store.observe("c1").value.map { it.displayTitle })

        assertEquals(item1, store.popHead("c1"))
        assertEquals(listOf("B"), store.observe("c1").value.map { it.displayTitle })
        assertEquals(item2, store.popHead("c1"))
        assertNull(store.popHead("c1"))
    }

    @Test
    fun `locked eventId and snapshot survive refMap refresh before user confirms`() {
        val store = PendingCalendarActionStore()
        val writer = mockk<CalendarWriter>(relaxed = true)
        val settingsRepo = mockk<SettingsRepository>()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()
        val handler = ChatCalendarActionHandler(
            scope = CoroutineScope(Dispatchers.Unconfined),
            errorFlow = MutableStateFlow(null),
            settingsRepo = settingsRepo,
            calendarWriter = writer,
            calendarNotificationScheduler = mockk(relaxed = true),
            conversationRepo = mockk(relaxed = true),
            characterRepo = mockk(relaxed = true),
            conversationUuid = "conv-lock",
            writeScope = CoroutineScope(Dispatchers.Unconfined),
            pendingStore = store,
        )

        val begin = LocalDateTime.of(2026, 6, 10, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 6, 10, 15, 0).atZone(zone).toInstant().toEpochMilli()
        val originalEvent = CalendarReader.CalEvent(title = "牙医复诊", begin = begin, end = end, location = "口腔医院", eventId = 101L)
        val block = CalendarReader.formatEventsBlock(listOf(originalEvent), begin, zone)

        handler.calendarEventRefMap = block.eventRefMap
        handler.calendarEventSnapshots = block.eventSnapshots

        // AI 只传了 ref = "#E1"，漏传 title 且删除动作无日期
        val delAction = CalendarAction(action = CalendarActionType.DELETE_EVENT, title = "", ref = "#E1")
        val confirmOn = AppSettings(calendarIntegrationEnabled = true, calendarActionConfirmation = true)
        handler.applyParsedCalendarActions(listOf(delAction), confirmOn)

        val queued = handler.pendingCalendarActions.value.single()
        assertEquals(101L, queued.resolvedEventId)
        assertEquals("牙医复诊", queued.displayTitle)
        assertTrue(queued.displayDateDescription(zone).contains("14:00~15:00"))

        // 1 小时后新轮对话刷新了 refMap，#E1 变成了别的事件 999L
        handler.calendarEventRefMap = mapOf("#E1" to 999L)
        handler.calendarEventSnapshots = mapOf("#E1" to originalEvent.copy(title = "新日程", eventId = 999L))

        // 再排队一条新建，不应覆盖队首删除卡
        handler.applyParsedCalendarActions(
            listOf(CalendarAction(CalendarActionType.CREATE_EVENT, title = "买花", startDate = "2026-06-11T10:00")),
            confirmOn,
        )
        assertEquals(2, handler.pendingCalendarActions.value.size)

        // 用户确认队首 → 必须精准删 101L，绝不误删 999L
        handler.confirmPendingCalendarAction()
        coVerify(exactly = 1) { writer.deleteEvent(101L) }
        coVerify(exactly = 0) { writer.deleteEvent(999L) }
        assertEquals(1, handler.pendingCalendarActions.value.size)
        assertEquals("买花", handler.pendingCalendarActions.value.single().displayTitle)
    }

    @Test
    fun `ConversationMediaCleaner clears pending calendar queue even for text-only conversation`() = runBlocking {
        val store = PendingCalendarActionStore()
        store.enqueue("text-only-conv", listOf(PendingCalendarItem(action = CalendarAction(CalendarActionType.CREATE_EVENT, title = "开会"))))
        val messageDao = mockk<MessageDao>()
        coEvery { messageDao.mediaPathsForConversation("text-only-conv") } returns emptyList()

        val cleaner = ConversationMediaCleaner(messageDao, mockk(relaxed = true), store)
        cleaner.cleanup("text-only-conv")

        assertTrue("纯文字会话删除也必须清空待确认日历队列", store.observe("text-only-conv").value.isEmpty())
    }
}
