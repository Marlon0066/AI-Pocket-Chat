package com.situ.aichat.ui.chat

import com.situ.aichat.R
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.LocalNetworkPermissionDeniedException
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.OpenLoopRepository
import com.situ.aichat.data.repository.OurDayRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.data.repository.PromiseRepository
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.foreground.LlmGenerationForegroundController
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
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T1-3：验证 Android 17+ 聊天回合遇到 [LocalNetworkPermissionDeniedException] 时，
 * [AssistantTurnEngine] 输出锁定双语资源 `R.string.local_net_perm_chat_error` 友好提示（覆盖 E3）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class AssistantTurnEngineLocalNetworkErrorTest {

    private lateinit var llmClient: LlmClient
    private lateinit var errorFlow: MutableStateFlow<String?>
    private lateinit var engine: AssistantTurnEngine

    private val character = CharacterEntity(uuid = "c-lan", name = "小雨", creationDate = 0L)
    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-local",
        baseUrl = "http://192.168.1.10:11434/v1",
        modelName = "qwen3",
    )
    private val settings = AppSettings(
        calendarIntegrationEnabled = false,
        petSystemEnabled = false,
        vectorSearchThreshold = 0,
    )

    @Before
    fun setUp() {
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val ourDayRepo = mockk<OurDayRepository>(relaxed = true)
        val networkMonitor = mockk<NetworkMonitor>(relaxed = true)
        llmClient = mockk(relaxed = true)
        errorFlow = MutableStateFlow(null)

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-lan") } returns ConversationEntity(
            uuid = "conv-lan",
            title = "局域网测试",
            characterUuid = "c-lan",
            creationDate = 0L,
        )
        coEvery { messageRepo.recentChronological(any(), any()) } returns emptyList()
        coEvery { characterRepo.getMilestones(any()) } returns emptyList()
        coEvery { ourDayRepo.injectableForCharacter(any()) } returns emptyList()

        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false

        engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-lan",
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
            memoryService = mockk<MemoryService>(relaxed = true),
            momentChatContextService = mockk<MomentChatContextService>(relaxed = true),
            economicStateService = mockk<CharacterEconomicStateService>(relaxed = true),
            ttsConfigRepo = mockk<TtsConfigurationRepository>(relaxed = true),
            llmForegroundController = mockk<LlmGenerationForegroundController>(relaxed = true),
            networkMonitor = networkMonitor,
            contextLog = mockk<ContextLogService>(relaxed = true),
            notificationScheduler = mockk<NotificationScheduler>(relaxed = true),
            momentGenerationService = mockk<MomentGenerationService>(relaxed = true),
            replyDeliverer = mockk(relaxed = true),
            calendarHandler = mockk(relaxed = true),
            memoryAnalysisTrigger = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            relationshipAnalysisTrigger = mockk(relaxed = true),
            meetingDetectionTrigger = mockk(relaxed = true),
            openLoopDetectionTrigger = mockk(relaxed = true),
            openLoopRepository = mockk<OpenLoopRepository>(relaxed = true),
            promiseRepository = mockk<PromiseRepository>(relaxed = true),
            promiseToolHandler = mockk(relaxed = true),
            ourDayRepository = ourDayRepo,
            meetingAppointmentStore = mockk(relaxed = true),
            worldBookPromptService = mockk {
                coEvery {
                    activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
                } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
            errorFlow = errorFlow,
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
        )
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    @Test
    fun localNetworkPermissionDenied_mapsToLockedFriendlyErrorString() = runBlocking {
        every {
            llmClient.streamChat(
                messages = any(),
                config = any(),
                temperature = any(),
                maxTokens = any(),
                responseFormat = any(),
                tools = any(),
                idleTimeoutSec = any(),
                onUsage = any(),
                onFinishReason = any(),
                onSseLine = any(),
                sessionKey = any(),
                cacheControlMode = any(),
                toolChoice = any(),
            )
        } returns flow {
            throw LocalNetworkPermissionDeniedException("192.168.1.10")
        }

        engine.runAssistantTurn(
            config = config,
            character = character,
            settings = settings,
            userProfile = null,
            userMessageForEmbed = null,
        )

        val expectedZh = "缺少局域网访问权限，请在系统设置中开启“本地网络”权限后重试"
        val app = RuntimeEnvironment.getApplication()
        assertEquals(expectedZh, app.getString(R.string.local_net_perm_chat_error))
        assertEquals(expectedZh, errorFlow.value)
    }
}
