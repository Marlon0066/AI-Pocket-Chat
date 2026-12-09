package com.situ.aichat.ui.chat

import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.data.remote.llm.UsageDto
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.tts.TtsService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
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
 * T2-2（E11 + E10 集成）：
 * - 续轮 `fetchToolCallFollowUp` 必传同套 `tools` + `toolChoice = "none"` + `onUsage`，并剥离 `<think>`；
 * - 续轮抛异常时返回 `""` 且通过 `infoToastFlow` 轻提示，绝不把占位错误句写进 Room 气泡；
 * - HTTP 429/502/401 不降级纯文本且不触发 `ToolRejectionMemory`；非媒体 400 触发熔断。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ToolFollowUpResilienceTest {

    private lateinit var llmClient: LlmClient
    private lateinit var convoRepo: ConversationRepository
    private lateinit var replyDeliverer: ChatReplyDeliverer
    private lateinit var infoToastFlow: MutableStateFlow<String?>
    private lateinit var errorFlow: MutableStateFlow<String?>
    private lateinit var rejectionMemory: ToolRejectionMemory
    private lateinit var engine: AssistantTurnEngine

    private val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
    private val settings = AppSettings(calendarIntegrationEnabled = true)
    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://api.example.com/v1",
        modelName = "gpt-4o",
        toolCallingEnabled = true,
    )

    @Before
    fun setUp() {
        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false
        llmClient = mockk(relaxed = true)
        replyDeliverer = mockk(relaxed = true)
        infoToastFlow = MutableStateFlow(null)
        errorFlow = MutableStateFlow(null)
        rejectionMemory = ToolRejectionMemory()

        val networkMonitor = mockk<NetworkMonitor>(relaxed = true)
        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        convoRepo = mockk(relaxed = true)
        coEvery { convoRepo.get("conv-1") } returns ConversationEntity(uuid = "conv-1", title = "小雨", characterUuid = "c1", creationDate = 0L)
        val msgRepo = mockk<MessageRepository>(relaxed = true)
        coEvery { msgRepo.recentChronological("conv-1", any()) } returns listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "明天开会", timestamp = 1L),
        )

        engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = msgRepo,
            conversationRepo = convoRepo,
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
            worldBookPromptService = mockk {
                coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
            memoryService = mockk(relaxed = true),
            momentChatContextService = mockk(relaxed = true),
            economicStateService = mockk(relaxed = true),
            ttsConfigRepo = mockk(relaxed = true),
            llmForegroundController = mockk(relaxed = true),
            networkMonitor = networkMonitor,
            contextLog = mockk(relaxed = true),
            notificationScheduler = mockk(relaxed = true),
            momentGenerationService = mockk(relaxed = true),
            replyDeliverer = replyDeliverer,
            calendarHandler = mockk(relaxed = true),
            memoryAnalysisTrigger = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            relationshipAnalysisTrigger = mockk(relaxed = true),
            meetingDetectionTrigger = mockk(relaxed = true),
            openLoopDetectionTrigger = mockk(relaxed = true),
            openLoopRepository = mockk(relaxed = true),
            promiseRepository = mockk(relaxed = true),
            promiseToolHandler = mockk(relaxed = true),
            ourDayRepository = mockk(relaxed = true) { coEvery { injectableForCharacter(any()) } returns emptyList() },
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = errorFlow,
            infoToastFlow = infoToastFlow,
            isDelivering = MutableStateFlow(false),
            toolRejectionMemory = rejectionMemory,
        )
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    @Test
    fun `followUp passes same tools, toolChoice none, onUsage and strips think tags`() = runBlocking {
        val streamToolsSlot = slot<List<ToolDefinitionDto>?>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), captureNullable(streamToolsSlot), any(), any(), sessionKey = any())
        } returns flowOf(
            StreamToken.ToolCallDelta(
                ToolCallChunk(0, "c1", "calendar_action", """{"action":"create_event","title":"开会","startDate":"2026-07-01T10:00"}"""),
            ),
            // 纯标签空正文 → 同样触发续轮
            StreamToken.Content("[mood:😊|green|开心]"),
        )
        val followToolsSlot = slot<List<ToolDefinitionDto>?>()
        val followUsageSlot = slot<((UsageDto) -> Unit)?>()
        coEvery {
            llmClient.completion(
                messages = any(),
                config = any(),
                temperature = any(),
                maxTokens = any(),
                responseFormat = any(),
                onUsage = captureNullable(followUsageSlot),
                onFinishReason = any(),
                sessionKey = any(),
                cacheControlMode = any(),
                tools = captureNullable(followToolsSlot),
                toolChoice = "none",
            )
        } returns "<think>想好了</think>好呀，已经记好啦~"
        val rawSlot = slot<String>()
        coEvery {
            replyDeliverer.deliverAssistantReply(capture(rawSlot), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns DeliveredTurn(
            listOf(MessageEntity(messageUUID = "m1", conversationUuid = "conv-1", roleRaw = "assistant", content = "好呀，已经记好啦~", timestamp = 2L)),
            deliveredStructuredAction = true,
        )

        engine.runAssistantTurn(config, character, settings, null, null)

        assertTrue(followToolsSlot.isCaptured)
        assertEquals(streamToolsSlot.captured, followToolsSlot.captured)
        assertNotNull("续轮必须传 onUsage", followUsageSlot.captured)
        assertEquals("好呀，已经记好啦~", rawSlot.captured)
    }

    @Test
    fun `followUp error returns empty text and shows toast without polluting bubble`() = runBlocking {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any())
        } returns flowOf(
            StreamToken.ToolCallDelta(
                ToolCallChunk(0, "c1", "calendar_action", """{"action":"create_event","title":"开会","startDate":"2026-07-01T10:00"}"""),
            ),
        )
        coEvery {
            llmClient.completion(any(), any(), any(), any(), any(), any(), any(), sessionKey = any(), tools = any(), toolChoice = any())
        } throws LlmError.Timeout
        val rawSlot = slot<String>()
        coEvery {
            replyDeliverer.deliverAssistantReply(capture(rawSlot), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns DeliveredTurn(emptyList(), deliveredStructuredAction = true)

        engine.runAssistantTurn(config, character, settings, null, null)

        assertEquals("", rawSlot.captured)
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.tool_call_follow_up_failed), infoToastFlow.value)
    }

    @Test
    fun `http 429 on tool stream does not fallback to plain text or poison ToolRejectionMemory`() = runBlocking {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any())
        } returns flow { throw LlmError.Http(429, "rate limited") }

        engine.runAssistantTurn(config, character, settings, null, null)

        assertTrue(!rejectionMemory.isRejected(config))
        coVerify(exactly = 1) { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) }
    }

    @Test
    fun `offline hard-hold keeps constant end tool and does not poison ToolRejectionMemory on generic 400`() = runBlocking {
        coEvery { convoRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "小雨", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = true, currentOfflineSessionId = "sess-1", offlineEndHoldTurns = 2,
        )
        val capturedTools = mutableListOf<List<ToolDefinitionDto>?>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), captureNullable(capturedTools), any(), any(), sessionKey = any())
        } returns flow { throw LlmError.Http(400, "bad request") }

        engine.runAssistantTurn(config, character, settings, null, null)

        assertEquals(
            "硬闸期保持工具定义恒定防破缓存（卷一 §3.2）",
            listOf("end_offline_meeting"),
            capturedTools.firstOrNull()?.map { it.function.name },
        )
        assertTrue("纯文本降级同样 400 时绝不可毒化熔断表", !rejectionMemory.isRejected(config))
        coVerify(exactly = 2) { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any()) }
    }

    @Test
    fun `generic 400 only marks ToolRejectionMemory after plain-text retry succeeds`() = runBlocking {
        // 1) 工具流与纯文本降级流双双 400（如上下文超限/通用坏请求）→ 不毒化熔断表
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any())
        } returns flow { throw LlmError.Http(400, "context length exceeded") }

        engine.runAssistantTurn(config, character, settings, null, null)
        assertTrue("纯文本重试也 400 时绝不误标工具不支持", !rejectionMemory.isRejected(config))

        // 2) 工具流 400、去 tools 纯文本流 200 成功 → 坐实拒收 tools，写入会话熔断表
        var callIndex = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any())
        } answers {
            callIndex++
            if (callIndex == 1) flow { throw LlmError.Http(400, "tools not supported") }
            else flowOf(StreamToken.Content("好的呀~"))
        }
        coEvery {
            replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns DeliveredTurn(
            listOf(MessageEntity(messageUUID = "m2", conversationUuid = "conv-1", roleRaw = "assistant", content = "好的呀~", timestamp = 3L)),
            deliveredStructuredAction = false,
        )

        engine.runAssistantTurn(config, character, settings, null, null)
        assertTrue("去 tools 重试成功后应写入会话熔断表", rejectionMemory.isRejected(config))
    }

    @Test
    fun `R1 offline hard-hold empty-prose end call triggers honest continuation follow-up with zero end actions`() = runBlocking {
        coEvery { convoRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "小雨", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = true, currentOfflineSessionId = "sess-1", offlineEndHoldTurns = 2,
        )
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), sessionKey = any())
        } returns flowOf(
            StreamToken.ToolCallDelta(ToolCallChunk(0, "c_end", "end_offline_meeting", """{"final_mood":"warm"}""")),
        )
        val followUpMsgsSlot = slot<List<ChatMessageDto>>()
        coEvery {
            llmClient.completion(
                messages = capture(followUpMsgsSlot),
                config = any(),
                temperature = any(),
                maxTokens = any(),
                responseFormat = any(),
                onUsage = any(),
                onFinishReason = any(),
                sessionKey = any(),
                cacheControlMode = any(),
                tools = any(),
                toolChoice = "none",
            )
        } returns "[对话]那我们再坐一会儿，慢慢聊。[/对话]"

        val deliveredTextSlot = slot<String>()
        val deliveredOfflineActionsSlot = slot<List<com.situ.aichat.offline.OfflineMeetingAction>>()
        coEvery {
            replyDeliverer.deliverAssistantReply(
                capture(deliveredTextSlot), any(), any(), any(), any(), any(), any(),
                capture(deliveredOfflineActionsSlot), any(), any(),
            )
        } returns DeliveredTurn(
            listOf(MessageEntity(messageUUID = "m3", conversationUuid = "conv-1", roleRaw = "assistant", content = "[对话]那我们再坐一会儿，慢慢聊。[/对话]", timestamp = 4L)),
            deliveredStructuredAction = false,
        )

        engine.runAssistantTurn(config, character, settings, null, null)

        val toolMsg = followUpMsgsSlot.captured.last { it.role == "tool" }
        assertEquals(END_MEETING_HELD_FOLLOW_UP_TEXT, toolMsg.content)
        assertEquals("[对话]那我们再坐一会儿，慢慢聊。[/对话]", deliveredTextSlot.captured)
        assertTrue("硬闸期被拦截的 end_offline_meeting 绝不可传给投递层", deliveredOfflineActionsSlot.captured.isEmpty())
    }
}
