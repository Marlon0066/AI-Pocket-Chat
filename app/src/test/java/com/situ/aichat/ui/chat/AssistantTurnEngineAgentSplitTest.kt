package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.PromiseEntity
import com.situ.aichat.data.local.entity.PromiseSource
import com.situ.aichat.data.local.entity.PromiseStatus
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogToolInfo
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.promise.PromiseLedgerService
import com.situ.aichat.tts.TtsService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-6 & T2-7（Agent 卷二 §7 / E6 / E7 / E8 / E12 / E13 / E14）：
 * 1. 免确认静默日历写循环内执行后不再被 `replyDeliverer` 重复派发且 `LogToolInfo.parsedCalendarActions` 计数准确；
 * 2. 约定中间步暂挂 `DEFERRED_EVIDENCE` 经最终回复二次过闸成功落库并展示 `PromiseHint`；
 * 3. Step 0 仅畸形日历仍走纯文本降级自愈；
 * 4. 循环内已落库约定后在下一步流式遭 `CancellationException` 3 点打断：异常上抛、不回滚、`finally` 补发 `PromiseHint`、零 B 类审批卡。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AssistantTurnEngineAgentSplitTest {

    private lateinit var llmClient: LlmClient
    private lateinit var replyDeliverer: ChatReplyDeliverer
    private lateinit var calendarHandler: ChatCalendarActionHandler
    private lateinit var contextLog: ContextLogService
    private lateinit var infoToastFlow: MutableStateFlow<String?>
    private lateinit var conversationRepo: ConversationRepository

    private val character = CharacterEntity(uuid = "c1", name = "阿川", creationDate = 0L)
    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://api.example.com/v1",
        modelName = "gpt-4o",
        toolCallingEnabled = true,
    )
    private val settings = AppSettings(
        calendarIntegrationEnabled = true,
        calendarActionConfirmation = false,
        petSystemEnabled = false,
        vectorSearchThreshold = 0,
    )

    @Before
    fun setUp() {
        llmClient = mockk(relaxed = true)
        replyDeliverer = mockk(relaxed = true)
        calendarHandler = mockk(relaxed = true)
        contextLog = mockk(relaxed = true)
        infoToastFlow = MutableStateFlow(null)
        conversationRepo = mockk(relaxed = true)
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "t", characterUuid = "c1", creationDate = 0L,
        )
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            DeliveredTurn(listOf(MessageEntity(messageUUID = "m1", conversationUuid = "conv-1", roleRaw = "assistant", content = "好", timestamp = 1L)), false)
        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    private fun buildEngine(
        promiseToolHandler: ChatPromiseToolHandler = mockk(relaxed = true),
        history: List<MessageEntity> = emptyList(),
    ): AssistantTurnEngine {
        val messageRepo = mockk<MessageRepository>(relaxed = true) {
            coEvery { recentChronological(any(), any()) } returns history
        }
        return AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = mockk(relaxed = true) { coEvery { getMilestones(any()) } returns emptyList() },
            offlineMeetingMemoryRepository = mockk(relaxed = true),
            scheduleDao = mockk(relaxed = true),
            giftDao = mockk(relaxed = true),
            apiConfigRepo = mockk(relaxed = true),
            stickerRepo = mockk(relaxed = true),
            petRepo = mockk(relaxed = true),
            petWriteLock = mockk(relaxed = true),
            petInventoryPromptService = mockk(relaxed = true),
            calendarReader = mockk(relaxed = true),
            llmClient = llmClient,
            vectorMemory = mockk(relaxed = true),
            memoryService = mockk(relaxed = true),
            momentChatContextService = mockk(relaxed = true),
            economicStateService = mockk(relaxed = true),
            ttsConfigRepo = mockk(relaxed = true),
            llmForegroundController = mockk(relaxed = true),
            networkMonitor = mockk<NetworkMonitor> { every { isConnected } returns MutableStateFlow(true) },
            contextLog = contextLog,
            notificationScheduler = mockk(relaxed = true),
            momentGenerationService = mockk(relaxed = true),
            replyDeliverer = replyDeliverer,
            calendarHandler = calendarHandler,
            memoryAnalysisTrigger = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            relationshipAnalysisTrigger = mockk(relaxed = true),
            meetingDetectionTrigger = mockk(relaxed = true),
            openLoopDetectionTrigger = mockk(relaxed = true),
            openLoopRepository = mockk(relaxed = true),
            promiseRepository = mockk(relaxed = true),
            promiseToolHandler = promiseToolHandler,
            ourDayRepository = mockk(relaxed = true) { coEvery { injectableForCharacter(any()) } returns emptyList() },
            meetingAppointmentStore = mockk(relaxed = true),
            worldBookPromptService = mockk {
                coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = infoToastFlow,
            isDelivering = MutableStateFlow(false),
        )
    }

    @Test fun t2_6_silentCalendarInLoop_noDuplicateDispatchAndTelemetryCounted() = runBlocking {
        coEvery { calendarHandler.executeActionNow(any(), any()) } returns
            CalendarExecResult(CalendarExecStatus.CREATED, "看牙", "12月10日 14:00")

        var step = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) } answers {
            if (step++ == 0) {
                flowOf(
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(0, "c1", "calendar_action", """{"action":"create_event","title":"看牙","startDate":"2026-12-10T14:00:00"}"""),
                    ),
                )
            } else {
                flowOf(StreamToken.Content("已经把 12 月 10 日下午两点的看牙加进手机日历啦。"))
            }
        }

        val toolInfoSlot = slot<LogToolInfo>()
        every {
            contextLog.recordSuccess(any(), any(), any(), any(), any(), any(), any(), any(), capture(toolInfoSlot), any(), any())
        } returns Unit

        buildEngine().runAssistantTurn(config, character, settings, userProfile = null, userMessageForEmbed = null)

        coVerify(exactly = 1) { calendarHandler.executeActionNow(match { it.title == "看牙" }, any()) }
        coVerify(exactly = 1) {
            replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), toolCalendarActions = emptyList(), any(), any())
        }
        assertTrue(toolInfoSlot.isCaptured)
        assertEquals(1, toolInfoSlot.captured.parsedCalendarActions)
    }

    @Test fun t2_6_deferredEvidencePromise_finalizesAfterReplyAndShowsHint() = runBlocking {
        val ledger = mockk<PromiseLedgerService>(relaxed = true)
        val saved = PromiseEntity(
            uuid = "p-def", characterUuid = "c1", content = "周六一起去喝咖啡",
            statusRaw = PromiseStatus.OPEN, dueAtMillis = null, sourceRaw = PromiseSource.CHAT,
            createdAtMillis = 0L, updatedAtMillis = 0L,
        )
        coEvery { ledger.register(any(), any(), eq("周六一起去喝咖啡"), any(), any(), any(), any()) } returns saved

        val realPromiseHandler = ChatPromiseToolHandler(
            scope = CoroutineScope(Dispatchers.Unconfined),
            ledger = ledger,
            conversationRepo = conversationRepo,
            blocked = MutableStateFlow(false),
            conversationUuid = "conv-1",
        )

        var step = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) } answers {
            if (step++ == 0) {
                // 中间步空正文 + evidence 出自模型即将写的最终回复 → 走 DEFERRED_EVIDENCE
                flowOf(
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(0, "p1", "record_promise", """{"content":"周六一起去喝咖啡","evidence":"那就说定周六一起去喝咖啡呀"}"""),
                    ),
                )
            } else {
                flowOf(StreamToken.Content("好呀，那就说定周六一起去喝咖啡呀！"))
            }
        }

        buildEngine(promiseToolHandler = realPromiseHandler)
            .runAssistantTurn(config, character, settings, userProfile = null, userMessageForEmbed = null)

        coVerify(exactly = 1) { ledger.register("c1", "conv-1", "周六一起去喝咖啡", any(), PromiseSource.CHAT, "", any()) }
        val hint = realPromiseHandler.hint.value
        assertNotNull("终步二次过闸落库后必须弹出 PromiseHint", hint)
        assertEquals(PromiseHint.Kind.RECORDED, hint!!.kind)
        assertEquals("周六一起去喝咖啡", hint.content)
    }

    @Test fun t2_6_step0MalformedCalendarOnly_fallsBackToPlainText() = runBlocking {
        var callCount = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) } answers {
            if (callCount++ == 0) {
                flowOf(
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(0, "c-bad", "calendar_action", """{"action":"bogus_action","title":"x"}"""),
                    ),
                )
            } else {
                flowOf(StreamToken.Content("降级纯文本回复"))
            }
        }

        buildEngine().runAssistantTurn(config, character, settings, userProfile = null, userMessageForEmbed = null)

        assertEquals(2, callCount)
        assertNotNull("Step 0 仅畸形日历应触发降级提示", infoToastFlow.value)
        coVerify(exactly = 0) { calendarHandler.executeActionNow(any(), any()) }
    }

    @Test fun t2_7_cancellationAfterInLoopPromise_rethrowsAndShowsUndoHintWithoutCards() = runBlocking {
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)
        val saved = PromiseEntity(
            uuid = "p-undo", characterUuid = "c1", content = "周六一起去看展",
            statusRaw = PromiseStatus.OPEN, dueAtMillis = null, sourceRaw = PromiseSource.CHAT,
            createdAtMillis = 0L, updatedAtMillis = 0L,
        )
        coEvery {
            promiseHandler.executeSingleInLoop(any(), any(), any(), any(), any(), any(), any(), any())
        } returns PromiseExecResult(PromiseExecStatus.RECORDED, entity = saved)

        var step = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) } answers {
            if (step++ == 0) {
                // 空正文调 record_promise（已即刻落库）+ B 类未来见面提案 → 进入 step 1 续写正文
                flowOf(
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(0, "p1", "record_promise", """{"content":"周六一起去看展","evidence":"那就周六一起去看展吧"}"""),
                    ),
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(1, "m1", "propose_future_meeting", """{"when_text":"周六下午","activity":"看展"}"""),
                    ),
                )
            } else {
                // Step 1 流式期遭遇用户 3 点打断
                flow { throw CancellationException("3-dot interrupt") }
            }
        }

        val history = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "那就周六一起去看展吧", timestamp = 1L),
        )
        var cancelled = false
        try {
            buildEngine(promiseToolHandler = promiseHandler, history = history)
                .runAssistantTurn(config, character, settings, userProfile = null, userMessageForEmbed = null)
        } catch (_: CancellationException) {
            cancelled = true
        }

        assertTrue("CancellationException 必须原样上抛", cancelled)
        verify(exactly = 1) {
            promiseHandler.showOutcomeHint(match { it.recorded.map { p -> p.uuid } == listOf("p-undo") })
        }
        coVerify(exactly = 0) {
            replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }
}
