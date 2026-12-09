package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.GiftRecordEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CharacterEconomicChatState
import com.situ.aichat.data.model.ChatEconomicPressureLevel
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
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
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import com.situ.aichat.tooling.agent.AgentLifeContextService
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-2（卷三 §7 / E10，独立文件守住 `AssistantTurnEngineTest` 800 行红线）：
 * 端到端验证：① 开启工具与 Agent 开关时主请求走轻底座且 `tools` 含 `get_life_context`；
 * ② Step 0 遭 HTTP 400 工具拒收触发 `buildFallback` 纯文本重试时，重发上下文 100% 自动无损恢复 6 域被动注入。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class AssistantTurnEngineThinBaseTest {

    private lateinit var llmClient: LlmClient
    private lateinit var replyDeliverer: ChatReplyDeliverer
    private lateinit var engine: AssistantTurnEngine

    private val character = CharacterEntity(uuid = "c1", name = "林夕", creationDate = 0L)
    private val config = ApiConfigValues(
        providerType = ApiProviderType.ANTHROPIC,
        apiKey = "sk-test",
        baseUrl = "https://example.com/v1",
        modelName = "gpt-4o",
        toolCallingEnabled = true,
    )
    private val settings = AppSettings(
        calendarIntegrationEnabled = false,
        scheduleSystemEnabled = true,
        petSystemEnabled = true,
        vectorSearchThreshold = 0,
        agentHistoryRecallEnabled = true,
    )

    @Before
    fun setUp() {
        val now = System.currentTimeMillis()
        val messageRepo = mockk<MessageRepository>(relaxed = true)
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val meetingRepo = mockk<OfflineMeetingMemoryRepository>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val giftDao = mockk<GiftDao>(relaxed = true)
        val petRepo = mockk<PetRepository>(relaxed = true)
        val momentSvc = mockk<MomentChatContextService>(relaxed = true)
        val econSvc = mockk<CharacterEconomicStateService>(relaxed = true)
        val networkMonitor = mockk<NetworkMonitor>(relaxed = true)
        val ourDayRepo = mockk<OurDayRepository>(relaxed = true)
        llmClient = mockk(relaxed = true)
        replyDeliverer = mockk(relaxed = true)

        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        )
        coEvery { messageRepo.recentChronological(any(), any()) } returns listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "今天忙吗", timestamp = now - 10_000L),
        )
        coEvery { characterRepo.getMilestones(any()) } returns emptyList()
        coEvery { ourDayRepo.injectableForCharacter(any()) } returns emptyList()

        // 6 域全量素材就位，用于清晰对照「主请求轻底座 vs 400 降级全量恢复」
        val sched = CharacterDailyScheduleEntity(uuid = "s1", characterUuid = "c1", date = now)
        coEvery { scheduleDao.scheduleFor("c1", any()) } returns sched
        coEvery { scheduleDao.eventsForSchedule("s1") } returns listOf(
            ScheduleEventEntity(uuid = "e1", scheduleUuid = "s1", startTime = now - 300_000L, endTime = now + 3_600_000L, activity = "画插画", location = "画室"),
        )
        coEvery { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) } returns MomentChatContext(
            characterPostsSummary = "今天 你发了动态：“喝了桂花拿铁”",
            userPostsSummary = "",
        )
        coEvery { giftDao.userGiftsToCharacterDesc("c1") } returns listOf(
            GiftRecordEntity(uuid = "g1", timestamp = now - 3_600_000L, giftItemId = "gift_boba_tea", pricePaid = 20),
        )
        coEvery { giftDao.characterGiftsToUserDesc("c1") } returns emptyList()
        coEvery { petRepo.getForCharacter("c1") } returns CharacterPetEntity(
            uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 60,
        )
        coEvery { econSvc.resolveChatState("c1", any(), any(), any()) } returns CharacterEconomicChatState(
            level = ChatEconomicPressureLevel.FRUGAL,
            recentEventSummaries = listOf("今天:买了水彩纸"),
        )
        coEvery { meetingRepo.renderedForInjection("c1", any()) } returns listOf(
            "【见面 · 2026-04-01 10:00 · 公园】\n第一篇完整见面内容。",
            "【见面 · 2026-04-10 19:00 · 书店】\n最新一篇见面内容。",
        ).joinToString("\n\n")

        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns DeliveredTurn(
            listOf(MessageEntity(messageUUID = "a1", conversationUuid = "conv-1", roleRaw = "assistant", content = "在画插画呢", timestamp = now)),
            false,
        )

        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false

        val rejectionMemory = ToolRejectionMemory()
        val realLoop = AgentTurnLoop(
            llmClient = llmClient,
            searchService = mockk<AgentChatSearchService>(relaxed = true),
            imageViewService = mockk<AgentImageViewService>(relaxed = true),
            lifeContextService = mockk<AgentLifeContextService>(relaxed = true),
            toolRejectionMemory = rejectionMemory,
        )

        engine = AssistantTurnEngine(
            scope = CoroutineScope(Dispatchers.Unconfined),
            appContext = RuntimeEnvironment.getApplication(),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            offlineMeetingMemoryRepository = meetingRepo,
            scheduleDao = scheduleDao,
            giftDao = giftDao,
            apiConfigRepo = mockk<ApiConfigRepository>(relaxed = true),
            stickerRepo = mockk<StickerRepository>(relaxed = true),
            petRepo = petRepo,
            petWriteLock = mockk<PetWriteLock>(relaxed = true),
            petInventoryPromptService = mockk<PetInventoryPromptService>(relaxed = true),
            calendarReader = mockk<CalendarReader>(relaxed = true),
            llmClient = llmClient,
            vectorMemory = mockk<VectorMemoryService>(relaxed = true),
            memoryService = mockk<MemoryService>(relaxed = true),
            momentChatContextService = momentSvc,
            economicStateService = econSvc,
            ttsConfigRepo = mockk<TtsConfigurationRepository>(relaxed = true),
            llmForegroundController = mockk<LlmGenerationForegroundController>(relaxed = true),
            networkMonitor = networkMonitor,
            contextLog = mockk<ContextLogService>(relaxed = true),
            notificationScheduler = mockk<NotificationScheduler>(relaxed = true),
            momentGenerationService = mockk<MomentGenerationService>(relaxed = true),
            replyDeliverer = replyDeliverer,
            calendarHandler = mockk<ChatCalendarActionHandler>(relaxed = true),
            memoryAnalysisTrigger = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            relationshipAnalysisTrigger = mockk(relaxed = true),
            meetingDetectionTrigger = mockk(relaxed = true),
            openLoopDetectionTrigger = mockk(relaxed = true),
            openLoopRepository = mockk<OpenLoopRepository>(relaxed = true),
            promiseRepository = mockk<PromiseRepository>(relaxed = true),
            promiseToolHandler = mockk<ChatPromiseToolHandler>(relaxed = true),
            ourDayRepository = ourDayRepo,
            meetingAppointmentStore = mockk(relaxed = true),
            worldBookPromptService = mockk {
                coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            toolRejectionMemory = rejectionMemory,
            agentTurnLoop = realLoop,
        )
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    @Test fun primary_request_uses_thin_base_with_life_context_tool_and_http400_fallback_restores_all_6_domains() = runBlocking {
        val capturedRequests = mutableListOf<Pair<List<ChatMessageDto>, List<ToolDefinitionDto>?>>()
        var callCount = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            val msgs = firstArg<List<ChatMessageDto>>()
            val tools = arg<List<ToolDefinitionDto>?>(5)
            capturedRequests.add(msgs to tools)
            if (callCount++ == 0) {
                flow { throw LlmError.Http(400, "tools parameter is not supported by this model") }
            } else {
                flowOf(StreamToken.Content("我在画插画呢"))
            }
        }

        engine.runAssistantTurn(config, character, settings, userProfile = null, userMessageForEmbed = null)

        assertEquals("应先发工具流再触发 HTTP 400 纯文本降级重试", 2, capturedRequests.size)

        // 1) 主请求：带 tools（含 get_life_context）且走轻底座
        val (primaryMsgs, primaryTools) = capturedRequests[0]
        assertNotNull(primaryTools)
        assertTrue("主请求工具列表必含 get_life_context", primaryTools!!.any { it.function.name == "get_life_context" })
        val primaryText = primaryMsgs.joinToString("\n") { it.content.orEmpty() }
        assertFalse("主请求轻底座不注入【你今天完整的日程】", primaryText.contains("【你今天完整的日程】"))
        assertFalse("主请求轻底座不注入朋友圈全量", primaryText.contains("喝了桂花拿铁"))
        assertFalse("主请求轻底座不注入礼物全量", primaryText.contains("<gift_history>"))
        assertFalse("主请求轻底座不注入宠物饥饿明细", primaryText.contains("饿了，需要喂食"))
        assertFalse("主请求轻底座不注入经济 7 天流水", primaryText.contains("买了水彩纸"))
        assertFalse("主请求轻底座折叠更早见面正文", primaryText.contains("第一篇完整见面内容"))
        assertTrue("主请求轻底座保留宠物路标", primaryText.contains("get_life_context(topic=\"pet\")"))
        assertTrue("主请求轻底座保留经济档位", primaryText.contains("压力档位:精打细算"))
        assertTrue("主请求轻底座保留最新 1 篇见面与【此刻】", primaryText.contains("最新一篇见面内容") && primaryText.contains("【此刻】"))

        // 2) HTTP 400 降级重试：无 tools，且 100% 无损恢复全部 6 域被动注入
        val (fallbackMsgs, fallbackTools) = capturedRequests[1]
        assertNull("降级纯文本请求不下发 tools", fallbackTools)
        val fallbackText = fallbackMsgs.joinToString("\n") { it.content.orEmpty() }
        assertTrue("降级恢复【你今天完整的日程】", fallbackText.contains("【你今天完整的日程】"))
        assertTrue("降级恢复朋友圈全量", fallbackText.contains("喝了桂花拿铁"))
        assertTrue("降级恢复礼物历史全量", fallbackText.contains("<gift_history>") && fallbackText.contains("珍珠奶茶"))
        assertTrue("降级恢复宠物全量明细", fallbackText.contains("饿了，需要喂食"))
        assertTrue("降级恢复经济 7 天流水", fallbackText.contains("买了水彩纸"))
        assertTrue("降级恢复全部见面完整内容", fallbackText.contains("第一篇完整见面内容") && fallbackText.contains("最新一篇见面内容"))
    }
}
