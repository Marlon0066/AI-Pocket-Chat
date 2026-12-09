package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.calendar.CalendarCreateResult
import com.situ.aichat.data.calendar.CalendarWriter
import com.situ.aichat.data.calendar.PendingCalendarActionStore
import com.situ.aichat.data.local.dao.MeetingAppointmentDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.meeting.MeetingAppointmentStore
import com.situ.aichat.meeting.MeetingProposalCoordinator
import com.situ.aichat.meeting.MeetupNotificationService
import com.situ.aichat.notification.CalendarNotificationScheduler
import com.situ.aichat.notification.NotificationNavigator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T2-1（E5）：取消 `viewModelScope`（模拟退屏）后：
 * - `writeScope` 内日历写入与通知刷新继续完成；
 * - `writeScope` 内未来约定变更与重排通知继续完成；
 * - 重建 `ChatCalendarActionHandler` 后 `pendingCalendarActions` 保留队首待确认卡。
 */
class ChatCalendarAndMeetingScopeTest {

    @Test
    fun `calendar write finishes in writeScope after viewModelScope is cancelled`() = runBlocking {
        val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val appWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val store = PendingCalendarActionStore()
        val gate = CompletableDeferred<Unit>()
        val writer = mockk<CalendarWriter>(relaxed = true)
        coEvery { writer.createEvent(any(), any(), any(), any(), any(), any()) } coAnswers { gate.await(); CalendarCreateResult.CREATED }
        val scheduler = mockk<CalendarNotificationScheduler>(relaxed = true)
        val settingsRepo = mockk<SettingsRepository>()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()
        val convRepo = mockk<ConversationRepository>()
        coEvery { convRepo.get("conv-1") } returns ConversationEntity(uuid = "conv-1", characterUuid = "char-1", title = "小雨", creationDate = 0L)
        val charRepo = mockk<CharacterRepository>()
        coEvery { charRepo.get("char-1") } returns CharacterEntity(uuid = "char-1", name = "小雨", creationDate = 0L)

        val handler = ChatCalendarActionHandler(
            scope = vmScope,
            errorFlow = MutableStateFlow(null),
            settingsRepo = settingsRepo,
            calendarWriter = writer,
            calendarNotificationScheduler = scheduler,
            conversationRepo = convRepo,
            characterRepo = charRepo,
            conversationUuid = "conv-1",
            writeScope = appWriteScope,
            pendingStore = store,
        )

        handler.applyParsedCalendarActions(
            listOf(CalendarAction(CalendarActionType.CREATE_EVENT, title = "看电影", startDate = "2026-07-01T19:00")),
            AppSettings(calendarIntegrationEnabled = true, calendarActionConfirmation = false),
        )
        // 用户立即退出聊天屏 → viewModelScope 被取消
        vmScope.cancel()
        // 放行写入
        gate.complete(Unit)

        coVerify(exactly = 1) { writer.createEvent("看电影", any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { scheduler.refreshAllNotifications(any()) }
        appWriteScope.cancel()
    }

    @Test
    fun `recreating ChatCalendarActionHandler preserves pending confirmation cards in store`() {
        val store = PendingCalendarActionStore()
        val settingsRepo = mockk<SettingsRepository>()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()

        val firstVmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val handler1 = ChatCalendarActionHandler(
            scope = firstVmScope,
            errorFlow = MutableStateFlow(null),
            settingsRepo = settingsRepo,
            calendarWriter = mockk(relaxed = true),
            calendarNotificationScheduler = mockk(relaxed = true),
            conversationRepo = mockk(relaxed = true),
            characterRepo = mockk(relaxed = true),
            conversationUuid = "conv-reopen",
            writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            pendingStore = store,
        )
        handler1.calendarEventRefMap = mapOf("#E1" to 777L)
        handler1.applyParsedCalendarActions(
            listOf(CalendarAction(CalendarActionType.DELETE_EVENT, title = "体检", ref = "#E1")),
            AppSettings(calendarIntegrationEnabled = true, calendarActionConfirmation = true),
        )
        firstVmScope.cancel()

        // 重进聊天屏新建 handler
        val handler2 = ChatCalendarActionHandler(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            errorFlow = MutableStateFlow(null),
            settingsRepo = settingsRepo,
            calendarWriter = mockk(relaxed = true),
            calendarNotificationScheduler = mockk(relaxed = true),
            conversationRepo = mockk(relaxed = true),
            characterRepo = mockk(relaxed = true),
            conversationUuid = "conv-reopen",
            writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            pendingStore = store,
        )
        val restored = handler2.pendingCalendarActions.value.single()
        assertEquals("体检", restored.displayTitle)
        assertEquals(777L, restored.resolvedEventId)
    }

    @Test
    fun `meeting mutation finishes in writeScope after viewModelScope is cancelled`() = runBlocking {
        val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val appWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gate = CompletableDeferred<Unit>()
        val coordinator = mockk<MeetingProposalCoordinator>(relaxed = true)
        coEvery { coordinator.confirmFromCard("appt-1", any()) } coAnswers { gate.await(); mockk(relaxed = true) }
        val notifService = mockk<MeetupNotificationService>(relaxed = true)
        val dao = mockk<MeetingAppointmentDao>(relaxed = true)
        every { dao.observeActiveForConversation(any()) } returns emptyFlow()
        val navigator = mockk<NotificationNavigator>(relaxed = true)
        every { navigator.pendingMeetupArrival } returns MutableStateFlow(null)

        val controller = ChatMeetingController(
            scope = vmScope,
            conversationUuid = "conv-m",
            conversationRepo = mockk<ConversationRepository>(relaxed = true),
            messageRepo = mockk<MessageRepository>(relaxed = true),
            meetingProposalCoordinator = coordinator,
            meetingAppointmentDao = dao,
            meetingAppointmentStore = mockk<MeetingAppointmentStore>(relaxed = true),
            meetupNotificationService = notifService,
            notificationNavigator = navigator,
            contextLog = mockk<ContextLogService>(relaxed = true),
            arriveOffline = {},
            writeScope = appWriteScope,
        )

        controller.acceptAppointment("appt-1")
        vmScope.cancel()
        gate.complete(Unit)

        coVerify(exactly = 1) { coordinator.confirmFromCard("appt-1", any()) }
        coVerify(exactly = 1) { notifService.rescheduleAll(any()) }
        appWriteScope.cancel()
    }
}
