package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.foreground.LlmGenerationForegroundController
import com.situ.aichat.meeting.MeetingAppointmentStore
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.moments.MomentGenerationService
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.notification.NotificationScheduler
import com.situ.aichat.pet.PetInventoryPromptService
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.tts.TtsConfigurationRepository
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
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * R1 回归锁（E11 / E12）：当 `HotSessionTurnLoader` 在本轮等待 `COMMITTING` 完成或执行硬护栏收口并收缩窗口时，
 * `AssistantTurnEngine` 必须按 `stateRefreshed = true` 重读最新 `CharacterEntity`，
 * 确保发往 LLM 的提示词带上收口后的新 `memorySummary`，绝不用收口前的陈旧记忆搭配收缩后的 30 轮窗口造成失忆。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HotSessionEngineRefreshTest {

    @Before
    fun setUp() {
        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    @Test
    fun `收口在加载期刚完成_引擎重读最新角色记忆注入提示词`() = runBlocking {
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val llmClient = mockk<LlmClient>()
        val networkMonitor = mockk<NetworkMonitor>()
        val hotLoader = mockk<HotSessionTurnLoader>()
        val replyDeliverer = mockk<ChatReplyDeliverer>(relaxed = true)

        val staleCharacter = CharacterEntity(
            uuid = "c1", name = "林晚", creationDate = 0L,
            memorySummary = "【长期事实】\n- 旧记忆哨兵_STALE",
        )
        val freshCharacter = staleCharacter.copy(
            memorySummary = "【长期事实】\n- 新收口记忆哨兵_FRESH_COMPACTED",
        )
        val initialConvo = ConversationEntity(
            uuid = "conv-1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L,
        )
        val refreshedConvo = initialConvo.copy(pinnedWindowStartTs = 5_000L, lastSummarizedMessageDate = 4_999L)
        val slimHistory = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "我回来啦", timestamp = 5_000L),
        )
        val config = ApiConfigValues(
            providerType = ApiProviderType.DEEPSEEK,
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "k",
            modelName = "deepseek-chat",
        )
        val settings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 30)

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns initialConvo
        coEvery { characterRepo.get("c1") } returns freshCharacter
        coEvery { characterRepo.getMilestones("c1") } returns emptyList()
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()
        coEvery { hotLoader.loadForTurn(initialConvo, settings, config, HISTORY_FETCH_LIMIT) } returns
            HotSessionTurnLoader.LoadedTurnHistory(
                history = slimHistory,
                pinnedWindowStartTs = 5_000L,
                hotSessionActive = true,
                stateRefreshed = true,
                refreshedConversation = refreshedConvo,
            )

        val capturedMessages = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(
                messages = capture(capturedMessages),
                config = any(),
                temperature = any(),
                tools = any(),
                onUsage = any(),
                sessionKey = any(),
            )
        } returns emptyFlow()
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            DeliveredTurn(emptyList(), false, emptyList())

        val engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            offlineMeetingMemoryRepository = mockk(relaxed = true),
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            giftDao = mockk<GiftDao>(relaxed = true),
            apiConfigRepo = mockk<ApiConfigRepository>(relaxed = true),
            stickerRepo = mockk<StickerRepository>(relaxed = true),
            petRepo = mockk<PetRepository>(relaxed = true),
            petWriteLock = mockk<PetWriteLock>(relaxed = true),
            petInventoryPromptService = mockk<PetInventoryPromptService>(relaxed = true),
            calendarReader = mockk<CalendarReader>(relaxed = true),
            llmClient = llmClient,
            vectorMemory = mockk<VectorMemoryService>(relaxed = true),
            worldBookPromptService = mockk {
                coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
            memoryService = mockk<MemoryService>(relaxed = true),
            momentChatContextService = mockk<MomentChatContextService>(relaxed = true),
            economicStateService = mockk<CharacterEconomicStateService>(relaxed = true),
            ttsConfigRepo = mockk<TtsConfigurationRepository>(relaxed = true),
            llmForegroundController = mockk<LlmGenerationForegroundController>(relaxed = true),
            networkMonitor = networkMonitor,
            contextLog = mockk<ContextLogService>(relaxed = true),
            notificationScheduler = mockk<NotificationScheduler>(relaxed = true),
            momentGenerationService = mockk<MomentGenerationService>(relaxed = true),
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
            ourDayRepository = mockk(relaxed = true),
            meetingAppointmentStore = mockk<MeetingAppointmentStore>(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            hotSessionTurnLoader = hotLoader,
            hotSessionCoordinator = mockk(relaxed = true),
        )

        engine.runAssistantTurn(config, staleCharacter, settings, userProfile = null, userMessageForEmbed = null)

        coVerify(exactly = 1) { characterRepo.get("c1") }
        val systemPrompt = capturedMessages.captured.first().content.orEmpty()
        assertTrue("提示词必须包含收口后的最新记忆", systemPrompt.contains("新收口记忆哨兵_FRESH_COMPACTED"))
        assertFalse("提示词不得残留收口前的陈旧记忆", systemPrompt.contains("旧记忆哨兵_STALE"))
    }
}
