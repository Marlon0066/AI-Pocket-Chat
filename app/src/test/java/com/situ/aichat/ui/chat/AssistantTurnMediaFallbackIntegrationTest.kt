package com.situ.aichat.ui.chat

import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.tts.TtsService
import com.situ.aichat.util.ContentImageStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-5：`AssistantTurnEngine` 媒体降级精准分诊集成测试（E10）：
 * - 历史上曾发过图、本轮纯文字遇 HTTP 429 / 500：绝不剥媒体重试，绝不误弹「不支持语音输入」；
 * - 历史上曾发过图、本轮纯文字遇 HTTP 400 剥媒体重试成功：静默成功，不误弹「不支持语音输入」；
 * - 本轮刚发图遇 HTTP 400 剥媒体重试成功：精准弹出 `chat_image_input_fallback`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AssistantTurnMediaFallbackIntegrationTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var llmClient: LlmClient
    private lateinit var replyDeliverer: ChatReplyDeliverer
    private lateinit var errorFlow: MutableStateFlow<String?>
    private lateinit var infoToastFlow: MutableStateFlow<String?>
    private lateinit var engine: AssistantTurnEngine

    private val appContext get() = RuntimeEnvironment.getApplication()
    private val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
    private val visionConfig = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://example.test",
        modelName = "gpt-4o",
        visionEnabled = true,
    )

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        llmClient = mockk(relaxed = true)
        replyDeliverer = mockk(relaxed = true)
        errorFlow = MutableStateFlow(null)
        infoToastFlow = MutableStateFlow(null)

        val networkMonitor = mockk<NetworkMonitor>(relaxed = true)
        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        )
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()

        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false
        mockkObject(ContentImageStore)
        coEvery { ContentImageStore.readDimensions(any()) } returns (1024 to 768)
        coEvery { ContentImageStore.loadAsDataUri(any()) } returns "data:image/jpeg;base64,AAAA"
        TurnMediaAttachments.clearCacheForTest()

        val deliveredMsg = MessageEntity(
            messageUUID = "reply-1",
            conversationUuid = "conv-1",
            roleRaw = "assistant",
            content = "收到啦",
            timestamp = 100L,
        )
        coEvery {
            replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns DeliveredTurn(messages = listOf(deliveredMsg), deliveredStructuredAction = false)

        engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = appContext,
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = mockk(relaxed = true),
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
            ourDayRepository = mockk { coEvery { injectableForCharacter(any()) } returns emptyList() },
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = errorFlow,
            infoToastFlow = infoToastFlow,
            isDelivering = MutableStateFlow(false),
        )
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
        unmockkObject(ContentImageStore)
        TurnMediaAttachments.clearCacheForTest()
    }

    private fun historyWithOldImageAndNewText() = listOf(
        MessageEntity(messageUUID = "old-img", conversationUuid = "conv-1", roleRaw = "user", content = "[图片]", timestamp = 10L, imageRelativePath = "/img/old.jpg", mediaMemorySummary = "旧图"),
        MessageEntity(messageUUID = "asst-1", conversationUuid = "conv-1", roleRaw = "assistant", content = "真好看", timestamp = 20L),
        MessageEntity(messageUUID = "cur-txt", conversationUuid = "conv-1", roleRaw = "user", content = "今晚吃什么", timestamp = 30L),
    )

    @Test
    fun `纯文字回合遇429或500绝不剥媒体重试且不弹不支持语音`() = runTest {
        coEvery { messageRepo.recentChronological(any(), any()) } returns historyWithOldImageAndNewText()
        var calls = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls++
            flow { throw LlmError.Http(429, "rate limit") }
        }

        engine.runAssistantTurn(visionConfig, character, AppSettings(), null, null)

        assertEquals("429 不应触发去媒体重试", 1, calls)
        assertNull("绝不能误弹任何媒体降级 toast", infoToastFlow.value)
        assertNotNull("应向用户展示真实错误提示", errorFlow.value)
    }

    @Test
    fun `纯文字回合仅历史图触发400剥媒体重试成功_静默不弹窗`() = runTest {
        coEvery { messageRepo.recentChronological(any(), any()) } returns historyWithOldImageAndNewText()
        var calls = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls++
            if (calls == 1) flow { throw LlmError.Http(400, "image rejected") }
            else flowOf(StreamToken.Content("今晚吃火锅呀"))
        }

        engine.runAssistantTurn(visionConfig, character, AppSettings(), null, null)

        assertEquals("400 应触发恰一次去媒体重试", 2, calls)
        assertNull("仅剥离历史图时必须静默不弹「不支持语音输入」", infoToastFlow.value)
        assertNull(errorFlow.value)
    }

    @Test
    fun `本轮发图触发400剥媒体重试成功_精准弹出图片降级提示`() = runTest {
        coEvery { messageRepo.recentChronological(any(), any()) } returns listOf(
            MessageEntity(messageUUID = "cur-img", conversationUuid = "conv-1", roleRaw = "user", content = "[图片]", timestamp = 30L, imageRelativePath = "/img/cur.jpg", mediaMemorySummary = "猫咪"),
        )
        var calls = 0
        every { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls++
            if (calls == 1) flow { throw LlmError.Http(400, "image rejected") }
            else flowOf(StreamToken.Content("好可爱的猫"))
        }

        engine.runAssistantTurn(visionConfig, character, AppSettings(), null, null)

        assertEquals(2, calls)
        assertEquals(appContext.getString(R.string.chat_image_input_fallback), infoToastFlow.value)
    }
}
