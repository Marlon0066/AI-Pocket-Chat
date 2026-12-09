package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.OfflineMeetingMemoryEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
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
import com.situ.aichat.offline.OfflineMarkerStartPayload
import com.situ.aichat.offline.PostMeetingBridgeMemory
import com.situ.aichat.pet.PetInventoryPromptService
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.worldbook.WorldInfoActivationResult
import com.situ.aichat.worldbook.WorldInfoDiagnostics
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
        coEvery { hotLoader.loadForTurn(initialConvo, settings, config, HISTORY_FETCH_LIMIT, 65_536, any()) } returns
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

    @Test
    fun `T2_3_散场摘要未熟时注入过渡卡并跳过instant骨架行_摘要熟后停止注入过渡卡`() = runBlocking {
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val offlineMemoryRepo = mockk<OfflineMeetingMemoryRepository>(relaxed = true)
        val llmClient = mockk<LlmClient>()
        val networkMonitor = mockk<NetworkMonitor>()
        val replyDeliverer = mockk<ChatReplyDeliverer>(relaxed = true)

        val char = CharacterEntity(uuid = "c1", name = "林晚", creationDate = 0L)
        val convo = ConversationEntity(
            uuid = "conv-1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = false,
            pendingOfflineSummarySessionId = "sess-pending",
            inSceneRecapSessionKey = "sess-pending",
            inSceneRecapText = "两人在书店躲雨时聊起旧电影。",
        )
        val onlineHistory = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "刚刚那家店好舒服", timestamp = 10_000L),
        )
        val sessionMsgs = listOf(
            MessageEntity(
                messageUUID = "ms", conversationUuid = "conv-1", roleRaw = "system",
                content = OfflineMarkerStartPayload("老街书店", "躲雨聊天", "18:00").makeContent(),
                timestamp = 1_000L, isOfflineMode = true, offlineSessionId = "sess-pending",
                messageKindRaw = MessageKind.OFFLINE_MARKER_START.raw,
            ),
            MessageEntity(
                messageUUID = "m1", conversationUuid = "conv-1", roleRaw = "assistant",
                content = "[对话]下次再一起来看那部老电影吧。[/对话]",
                timestamp = 2_000L, isOfflineMode = true, offlineSessionId = "sess-pending",
            ),
        )
        val config = ApiConfigValues(ApiProviderType.DEEPSEEK, "https://api.deepseek.com/v1", "k", "deepseek-chat")
        val settings = AppSettings(cacheSaverEnabled = true)

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns convo
        coEvery { messageRepo.recentChronological("conv-1", any()) } returns onlineHistory
        coEvery { messageRepo.offlineSessionMessages("conv-1", "sess-pending") } returns sessionMsgs
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()
        coEvery { offlineMemoryRepo.renderedForInjection(any(), any()) } returns ""
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            DeliveredTurn(emptyList(), false, emptyList())

        val captured = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(captured), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns emptyFlow()

        val engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            offlineMeetingMemoryRepository = offlineMemoryRepo,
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
            worldBookPromptService = mockk { coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null },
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
            ourDayRepository = mockk(relaxed = true),
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
        )

        // 1) 摘要仍在 instant 骨架态 → 注入过渡卡且传 skipPendingInstantSessionId = "sess-pending"
        coEvery { offlineMemoryRepo.bySessionId("sess-pending") } returns OfflineMeetingMemoryEntity(
            uuid = "row1", characterUuid = "c1", sessionId = "sess-pending", kindRaw = "meeting",
            startedAtMillis = 1_000L, location = "老街书店", summary = "骨架", sourceRaw = "instant",
            createdAtMillis = 1_000L, updatedAtMillis = 1_000L,
        )
        engine.runAssistantTurn(config, char, settings, null, null)
        val firstAll = captured.first().joinToString("\n") { it.content.orEmpty() }
        assertTrue("未熟时必须注入散场过渡卡", firstAll.contains(PostMeetingBridgeMemory.BRIDGE_HEADER) && firstAll.contains("老街书店"))
        coVerify(exactly = 1) { offlineMemoryRepo.renderedForInjection("c1", "sess-pending") }

        // 2) 摘要已成熟（sourceRaw = "llm"）→ 不再注入过渡卡，skipPendingInstantSessionId = null
        captured.clear()
        coEvery { offlineMemoryRepo.bySessionId("sess-pending") } returns OfflineMeetingMemoryEntity(
            uuid = "row1", characterUuid = "c1", sessionId = "sess-pending", kindRaw = "meeting",
            startedAtMillis = 1_000L, location = "老街书店", summary = "完整 LLM 日记", sourceRaw = "llm",
            createdAtMillis = 1_000L, updatedAtMillis = 2_000L,
        )
        engine.runAssistantTurn(config, char, settings, null, null)
        val secondAll = captured.first().joinToString("\n") { it.content.orEmpty() }
        assertFalse("摘要成熟后不得再注入过渡卡", secondAll.contains(PostMeetingBridgeMemory.BRIDGE_HEADER))
        coVerify(exactly = 1) { offlineMemoryRepo.renderedForInjection("c1", null) }
    }

    @Test
    fun `T2_4_小窗重世界书装配后实测超85pct安全阀自动回退基准窗`() = runBlocking {
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val llmClient = mockk<LlmClient>()
        val networkMonitor = mockk<NetworkMonitor>()
        val hotLoader = mockk<HotSessionTurnLoader>()
        val replyDeliverer = mockk<ChatReplyDeliverer>(relaxed = true)

        val char = CharacterEntity(uuid = "c1", name = "林晚", creationDate = 0L)
        val convo = ConversationEntity(uuid = "conv-1", title = "林晚", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 1_000L)
        // 构造 8 轮历史，shortTermMemoryLength = 2：锚定态会全带 8 轮（含旧哨兵 u1），安全阀回退基准窗后应裁掉早先轮 u1
        val longHistory = (1..8).flatMap { i ->
            listOf(
                MessageEntity(messageUUID = "u$i", conversationUuid = "conv-1", roleRaw = "user", content = "早期哨兵U$i-" + "字".repeat(400), timestamp = i * 1_000L),
                MessageEntity(messageUUID = "a$i", conversationUuid = "conv-1", roleRaw = "assistant", content = "回$i", timestamp = i * 1_000L + 500L),
            )
        }
        // 16K 模型（16_384 * 0.85 = 13_926）；叠加 11,500 字重世界书 + 8 轮历史（~3,200+）触发 85% 安全阀
        val config = ApiConfigValues(ApiProviderType.OPENAI_COMPATIBLE, "https://api.example.com/v1", "k", "custom-16k")
        val settings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 2)
        val heavyWorldInfo = WorldInfoActivationResult(
            before = "世".repeat(11_500), after = "", suffix = "", atDepth = emptyList(),
            newTimedStates = emptyList(), expiredTimedStates = emptyList(),
            diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
            constantBefore = "世".repeat(11_500), constantAfter = "", dynamicBefore = "", dynamicAfter = "",
        )

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns convo
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()
        coEvery { hotLoader.loadForTurn(convo, settings, config, HISTORY_FETCH_LIMIT, 16_384, any()) } returns
            HotSessionTurnLoader.LoadedTurnHistory(longHistory, pinnedWindowStartTs = 1_000L, hotSessionActive = true, refreshedConversation = convo)
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            DeliveredTurn(emptyList(), false, emptyList())

        val sent = slot<List<ChatMessageDto>>()
        every { llmClient.streamChat(capture(sent), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns emptyFlow()

        val engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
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
            worldBookPromptService = mockk { coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns heavyWorldInfo },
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
            ourDayRepository = mockk(relaxed = true),
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            hotSessionTurnLoader = hotLoader,
            hotSessionCoordinator = mockk(relaxed = true),
        )

        engine.runAssistantTurn(config, char, settings, null, null)

        val userContents = sent.captured.filter { it.role == "user" }.joinToString("\n") { it.content.orEmpty() }
        assertFalse("85% 安全阀降级为基准窗后应裁掉早期哨兵 U1", userContents.contains("早期哨兵U1-"))
        assertTrue("最新轮 U8 必须保留", userContents.contains("早期哨兵U8-"))
    }

    @Test
    fun `R1_85pct安全阀降级后同步收缩activeWindowUuids防searchPastChat漏查`() = runBlocking {
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val llmClient = mockk<LlmClient>(relaxed = true)
        val networkMonitor = mockk<NetworkMonitor>()
        val hotLoader = mockk<HotSessionTurnLoader>()
        val replyDeliverer = mockk<ChatReplyDeliverer>(relaxed = true)
        val agentLoop = mockk<AgentTurnLoop>()

        val char = CharacterEntity(uuid = "c1", name = "林晚", creationDate = 0L)
        val convo = ConversationEntity(uuid = "conv-1", title = "林晚", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 1_000L)
        val longHistory = (1..8).flatMap { i ->
            listOf(
                MessageEntity(messageUUID = "u$i", conversationUuid = "conv-1", roleRaw = "user", content = "早期哨兵U$i-" + "字".repeat(400), timestamp = i * 1_000L),
                MessageEntity(messageUUID = "a$i", conversationUuid = "conv-1", roleRaw = "assistant", content = "回$i", timestamp = i * 1_000L + 500L),
            )
        }
        val config = ApiConfigValues(ApiProviderType.OPENAI_COMPATIBLE, "https://api.example.com/v1", "k", "custom-16k", toolCallingEnabled = true)
        val settings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 2, agentHistoryRecallEnabled = true)
        val heavyWorldInfo = WorldInfoActivationResult(
            before = "世".repeat(11_500), after = "", suffix = "", atDepth = emptyList(),
            newTimedStates = emptyList(), expiredTimedStates = emptyList(),
            diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
            constantBefore = "世".repeat(11_500), constantAfter = "", dynamicBefore = "", dynamicAfter = "",
        )

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns convo
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()
        coEvery { hotLoader.loadForTurn(convo, settings, config, HISTORY_FETCH_LIMIT, 16_384, any()) } returns
            HotSessionTurnLoader.LoadedTurnHistory(longHistory, pinnedWindowStartTs = 1_000L, hotSessionActive = true, refreshedConversation = convo)
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            DeliveredTurn(emptyList(), false, emptyList())

        val reqSlot = slot<AgentTurnLoop.Request>()
        coEvery { agentLoop.run(capture(reqSlot), any(), any(), any()) } answers {
            AgentTurnLoop.Outcome(
                text = "好的", writeCalls = emptyList(), allObservedCalls = emptyList(),
                agentLookupSteps = 0, lastStepMessages = reqSlot.captured.initialMessages,
            )
        }

        val engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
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
            worldBookPromptService = mockk { coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns heavyWorldInfo },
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
            ourDayRepository = mockk(relaxed = true),
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            hotSessionTurnLoader = hotLoader,
            hotSessionCoordinator = mockk(relaxed = true),
            agentTurnLoop = agentLoop,
        )

        engine.runAssistantTurn(config, char, settings, null, null)

        assertFalse("被 85% 安全阀裁出窗口的早期 u1 绝不可留在 activeWindowUuids 里阻挡 search_past_chat", "u1" in reqSlot.captured.activeWindowUuids)
        assertTrue("留在当前窗口内的最新 u8 必须在 activeWindowUuids 中", "u8" in reqSlot.captured.activeWindowUuids)
    }
}
