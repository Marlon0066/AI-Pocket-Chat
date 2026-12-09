package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.offline.OfflineMeetingActionType
import com.situ.aichat.offline.OfflineMeetingService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-3（E12）：`ChatReplyDeliverer` 投递顺序与 3 点打断一致性：
 * - 线下告别回合先落告别戏正文（`T1`），后插 `OFFLINE_END_CARD`（`minTimestampMillis = T1 + 1`，故 `T2 > T1`）；
 * - 正文打字期被取消时，不插散场卡也不执行日历动作。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatReplyDelivererOrderTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var offlineMeetingService: OfflineMeetingService
    private lateinit var calendarHandler: ChatCalendarActionHandler
    private lateinit var isViewVisible: MutableStateFlow<Boolean>
    private lateinit var deliverer: ChatReplyDeliverer

    private val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        offlineMeetingService = mockk(relaxed = true)
        calendarHandler = mockk(relaxed = true)
        val stickerRepo = mockk<StickerRepository>(relaxed = true)
        coEvery { stickerRepo.getAllForPrompt() } returns emptyList()
        isViewVisible = MutableStateFlow(false)
        deliverer = ChatReplyDeliverer(
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = mockk(relaxed = true),
            stickerRepo = stickerRepo,
            ttsService = mockk(relaxed = true),
            offlineMeetingService = offlineMeetingService,
            calendarHandler = calendarHandler,
            errorFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            pendingAssistantSlot = MutableStateFlow(null),
            isViewVisible = isViewVisible,
        )
    }

    @Test
    fun `offline farewell text lands strictly before OFFLINE_END_CARD with T2 greater than T1`() = runBlocking {
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "小雨", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = true, currentOfflineSessionId = "sess-1", offlineEndHoldTurns = 0,
        )
        val events = mutableListOf<String>()
        val textSlot = slot<MessageEntity>()
        coEvery { messageRepo.upsert(capture(textSlot)) } coAnswers { events += "TEXT" }
        val minTsSlot = slot<Long>()
        coEvery {
            offlineMeetingService.handleEndMeeting("conv-1", any(), null, capture(minTsSlot))
        } coAnswers { events += "END_CARD" }

        val endAction = OfflineMeetingAction(OfflineMeetingActionType.END_MEETING, finalMood = "warm")
        val farewell = "[场景：地铁口 · 傍晚]\n[动作]她朝你挥了挥手[/动作]\n[对话]回去路上小心呀[/对话]"
        val turn = deliverer.deliverAssistantReply(
            raw = farewell,
            character = character,
            settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1),
            dotsAppearMillis = 0L,
            immediate = false,
            voicePlan = null,
            toolOfflineActions = listOf(endAction),
            hasOfflineMeetingToolCall = true,
        )

        assertEquals(listOf("TEXT", "END_CARD"), events)
        assertTrue(turn.deliveredStructuredAction)
        assertEquals(1, turn.messages.size)
        val t1 = textSlot.captured.timestamp
        assertTrue("散场卡 minTimestampMillis($minTsSlot) 必须严格大于告别戏时间戳($t1)", minTsSlot.captured > t1)
    }

    @Test
    fun `cancellation during typing prevents orphaned end card and calendar execution`() = runBlocking {
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "小雨", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = false,
        )
        isViewVisible.value = true // 触发首段打字等待窗，确保取消发生在落库前

        val calAction = CalendarAction(CalendarActionType.CREATE_EVENT, title = "开会", startDate = "2026-07-01T10:00")
        val scope = CoroutineScope(Dispatchers.Default)
        var cancelled = false
        val job = scope.launch {
            try {
                deliverer.deliverAssistantReply(
                    raw = "好的，我帮你记下来",
                    character = character,
                    settings = AppSettings(calendarIntegrationEnabled = true, replySegmentMin = 1, replySegmentMax = 1),
                    dotsAppearMillis = System.currentTimeMillis(),
                    immediate = false,
                    voicePlan = null,
                    toolCalendarActions = listOf(calAction),
                )
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        delay(100)
        job.cancelAndJoin()

        assertTrue("打字等待期间应被取消", cancelled)
        coVerify(exactly = 0) { messageRepo.upsert(any()) }
        verify(exactly = 0) { calendarHandler.applyParsedCalendarActions(any(), any()) }
        coVerify(exactly = 0) { offlineMeetingService.handleEndMeeting(any(), any(), any(), any()) }
    }
}
