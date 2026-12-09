package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.offline.OfflineMeetingActionType
import com.situ.aichat.offline.OfflineMeetingService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-2（E3）：`ChatTurnActionDispatcher` 场景与散场硬闸守卫：
 * - 线下拦截 `SUGGEST_MEETING` 与日历动作；
 * - 在线拦截 `END_MEETING`；
 * - 硬闸（`offlineEndHoldTurns > 0`）拦截 `END_MEETING`；
 * 以上被守卫丢弃时 `outcome.anyExecuted == false`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatTurnActionDispatcherTest {

    private fun convo(offline: Boolean, holdTurns: Int = 0) = ConversationEntity(
        uuid = "conv-1",
        title = "小雨",
        characterUuid = "c1",
        creationDate = 0L,
        isInOfflineMode = offline,
        currentOfflineSessionId = if (offline) "sess-1" else null,
        offlineEndHoldTurns = holdTurns,
    )

    private val suggest = OfflineMeetingAction(OfflineMeetingActionType.SUGGEST_MEETING, location = "咖啡店", activity = "喝咖啡")
    private val end = OfflineMeetingAction(OfflineMeetingActionType.END_MEETING, finalMood = "warm")
    private val cal = CalendarAction(CalendarActionType.CREATE_EVENT, title = "开会", startDate = "2026-07-01T10:00")

    @Test
    fun `offline mode blocks suggest_meeting and calendar actions`() = runBlocking {
        val convRepo = mockk<ConversationRepository>()
        coEvery { convRepo.get("conv-1") } returns convo(offline = true)
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val offlineService = mockk<OfflineMeetingService>(relaxed = true)

        val dispatcher = ChatTurnActionDispatcher("conv-1", convRepo, calHandler, offlineService)
        val outcome = dispatcher.dispatch(
            calendarActions = listOf(cal),
            offlineActions = listOf(suggest),
            settings = AppSettings(calendarIntegrationEnabled = true),
            isOffline = true,
        )

        assertFalse(outcome.anyExecuted)
        assertEquals(0, outcome.executedCalendarCount)
        assertEquals(0, outcome.executedSuggestCount)
        verify(exactly = 0) { calHandler.applyParsedCalendarActions(any(), any()) }
        coVerify(exactly = 0) { offlineService.handleSuggestMeeting(any(), any(), any()) }
    }

    @Test
    fun `online mode blocks end_meeting`() = runBlocking {
        val convRepo = mockk<ConversationRepository>()
        coEvery { convRepo.get("conv-1") } returns convo(offline = false)
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val offlineService = mockk<OfflineMeetingService>(relaxed = true)

        val dispatcher = ChatTurnActionDispatcher("conv-1", convRepo, calHandler, offlineService)
        val outcome = dispatcher.dispatch(
            calendarActions = emptyList(),
            offlineActions = listOf(end),
            settings = AppSettings(),
            isOffline = false,
        )

        assertFalse(outcome.anyExecuted)
        assertEquals(0, outcome.executedEndCount)
        coVerify(exactly = 0) { offlineService.handleEndMeeting(any(), any(), any(), any()) }
    }

    @Test
    fun `hold turns gate blocks end_meeting in offline mode`() = runBlocking {
        val convRepo = mockk<ConversationRepository>()
        coEvery { convRepo.get("conv-1") } returns convo(offline = true, holdTurns = 2)
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val offlineService = mockk<OfflineMeetingService>(relaxed = true)

        val dispatcher = ChatTurnActionDispatcher("conv-1", convRepo, calHandler, offlineService)
        val outcome = dispatcher.dispatch(
            calendarActions = emptyList(),
            offlineActions = listOf(end),
            settings = AppSettings(),
            isOffline = true,
            minEndCardTs = 5000L,
        )

        assertFalse(outcome.anyExecuted)
        coVerify(exactly = 0) { offlineService.handleEndMeeting(any(), any(), any(), any()) }
    }

    @Test
    fun `offline mode with zero hold executes end_meeting with minEndCardTs`() = runBlocking {
        val convRepo = mockk<ConversationRepository>()
        coEvery { convRepo.get("conv-1") } returns convo(offline = true, holdTurns = 0)
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val offlineService = mockk<OfflineMeetingService>(relaxed = true)

        val dispatcher = ChatTurnActionDispatcher("conv-1", convRepo, calHandler, offlineService)
        val outcome = dispatcher.dispatch(
            calendarActions = emptyList(),
            offlineActions = listOf(end),
            settings = AppSettings(),
            isOffline = true,
            minEndCardTs = 9001L,
        )

        assertTrue(outcome.anyExecuted)
        assertEquals(1, outcome.executedEndCount)
        coVerify(exactly = 1) { offlineService.handleEndMeeting("conv-1", end, null, 9001L) }
    }
}
