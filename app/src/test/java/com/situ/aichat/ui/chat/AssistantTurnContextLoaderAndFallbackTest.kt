package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.CharacterIdentity
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.*
import com.situ.aichat.data.model.*
import com.situ.aichat.data.remote.llm.*
import com.situ.aichat.data.repository.*
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.foreground.LlmGenerationForegroundController
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.moments.MomentGenerationService
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.notification.NotificationScheduler
import com.situ.aichat.pet.PetInventoryPromptService
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import com.situ.aichat.tooling.agent.AgentLifeContextService
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.tts.TtsService
import com.situ.aichat.util.ContentImageStore
import io.mockk.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * 性能卷一 · T2-1（E3, E4, E5, E6, E7）：
 * 验证 [AssistantTurnContextLoader] 与 [AssistantTurnEngine] 的并发加载、轻底座 5 项零查库、
 * 三路降级无损补齐（且同回合只补查 1 次）、日历映射主协程回写、`PromptBuilder`/`StructuredMemory` 离主线程、
 * 以及 `resolveOtherPets` 瘦投影批查与已删角色跳过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class AssistantTurnContextLoaderAndFallbackTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var characterRepo: CharacterRepository
    private lateinit var meetingRepo: OfflineMeetingMemoryRepository
    private lateinit var scheduleDao: ScheduleDao
    private lateinit var giftDao: GiftDao
    private lateinit var petRepo: PetRepository
    private lateinit var petInvSvc: PetInventoryPromptService
    private lateinit var calendarReader: CalendarReader
    private lateinit var momentSvc: MomentChatContextService
    private lateinit var econSvc: CharacterEconomicStateService
    private lateinit var llmClient: LlmClient
    private lateinit var replyDeliverer: ChatReplyDeliverer
    private lateinit var calendarHandler: ChatCalendarActionHandler
    private lateinit var rejectionMemory: ToolRejectionMemory

    private val now = System.currentTimeMillis()
    private val character = CharacterEntity(
        uuid = "c1",
        name = "林夕",
        structuredMemoryJSON = StructuredMemory(nicknameFromChar = "阿星").encode(),
        creationDate = 0L,
    )
    private val toolConfig = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://example.com/v1",
        modelName = "gpt-4o",
        toolCallingEnabled = true,
    )
    private val thinSettings = AppSettings(
        calendarIntegrationEnabled = false,
        scheduleSystemEnabled = true,
        petSystemEnabled = true,
        vectorSearchThreshold = 0,
        agentHistoryRecallEnabled = true,
    )

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        characterRepo = mockk(relaxed = true)
        meetingRepo = mockk(relaxed = true)
        scheduleDao = mockk(relaxed = true)
        giftDao = mockk(relaxed = true)
        petRepo = mockk(relaxed = true)
        petInvSvc = mockk(relaxed = true)
        calendarReader = mockk(relaxed = true)
        momentSvc = mockk(relaxed = true)
        econSvc = mockk(relaxed = true)
        llmClient = mockk(relaxed = true)
        replyDeliverer = mockk(relaxed = true)
        calendarHandler = ChatCalendarActionHandler(
            scope = CoroutineScope(Dispatchers.Unconfined),
            errorFlow = MutableStateFlow(null),
            settingsRepo = mockk(relaxed = true),
            calendarWriter = mockk(relaxed = true),
            calendarNotificationScheduler = mockk(relaxed = true),
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            conversationUuid = "conv-1",
        )
        rejectionMemory = ToolRejectionMemory()

        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        )
        coEvery { messageRepo.recentChronological(any(), any()) } returns listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "今天过得怎么样", timestamp = now - 5_000L),
        )
        coEvery { messageRepo.quotedRefs(any()) } returns emptyMap()
        coEvery { characterRepo.getMilestones(any()) } returns emptyList()

        val sched = CharacterDailyScheduleEntity(uuid = "s1", characterUuid = "c1", date = now)
        coEvery { scheduleDao.scheduleFor("c1", any()) } returns sched
        coEvery { scheduleDao.eventsForSchedule("s1") } returns listOf(
            ScheduleEventEntity(uuid = "e-today", scheduleUuid = "s1", startTime = now - 600_000L, endTime = now + 3_600_000L, activity = "看画展", location = "美术馆"),
        )
        coEvery { scheduleDao.eventsForCharacterSince("c1", any()) } returns listOf(
            ScheduleEventEntity(uuid = "e-prev", scheduleUuid = "s0", startTime = now - 86_400_000L, endTime = now - 82_800_000L, activity = "爬山", location = "北山"),
        )
        coEvery { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) } returns MomentChatContext(
            characterPostsSummary = "今天 发了动态：喝了冷萃",
            userPostsSummary = "",
        )
        coEvery { giftDao.userGiftsToCharacterDesc("c1") } returns listOf(
            GiftRecordEntity(uuid = "g1", timestamp = now - 3_600_000L, giftItemId = "gift_boba_tea", pricePaid = 20),
        )
        coEvery { giftDao.characterGiftsToUserDesc("c1") } returns emptyList()
        coEvery { petRepo.getForCharacter("c1") } returns CharacterPetEntity(
            uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 70,
        )
        coEvery { petRepo.getAll() } returns listOf(
            CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1"),
            CharacterPetEntity(uuid = "p2", name = "糯米", speciesRaw = "dog", characterUuid = "c2"),
            CharacterPetEntity(uuid = "p3", name = "幽灵宠", speciesRaw = "rabbit", characterUuid = "deleted-c"),
            CharacterPetEntity(uuid = "p4", name = "布丁", speciesRaw = "cat", characterUuid = "c3"),
        )
        coEvery { characterRepo.getIdentitiesByUuids(any()) } returns listOf(
            CharacterIdentity("c3", "苏夏", null),
            CharacterIdentity("c2", "顾言", "/avatar/c2.png"),
        )
        coEvery { petInvSvc.recentPetShopItemNames(any(), any(), any()) } returns listOf("冻干猫粮")
        coEvery { econSvc.resolveChatState("c1", any(), any(), any()) } returns CharacterEconomicChatState(
            level = ChatEconomicPressureLevel.FRUGAL,
            recentEventSummaries = listOf("今天:买了画册"),
        )
        coEvery { meetingRepo.renderedForInjection("c1", any()) } returns "【见面 · 2026-04-10 19:00 · 书店】\n安静看了很久书。"
        coEvery { replyDeliverer.deliverAssistantReply(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns DeliveredTurn(
            listOf(MessageEntity(messageUUID = "a1", conversationUuid = "conv-1", roleRaw = "assistant", content = "挺好的", timestamp = now)),
            false,
        )

        mockkObject(TtsService)
        every { TtsService.hasAvailableVoice(any(), any(), any()) } returns false
    }

    @After
    fun tearDown() {
        unmockkObject(TtsService)
    }

    private fun buildEngine(): AssistantTurnEngine {
        val networkMonitor = mockk<NetworkMonitor>(relaxed = true)
        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        val realLoop = AgentTurnLoop(
            llmClient = llmClient,
            searchService = mockk<AgentChatSearchService>(relaxed = true),
            imageViewService = mockk<AgentImageViewService>(relaxed = true),
            lifeContextService = mockk<AgentLifeContextService>(relaxed = true),
            toolRejectionMemory = rejectionMemory,
        )
        return AssistantTurnEngine(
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
            petInventoryPromptService = petInvSvc,
            calendarReader = calendarReader,
            llmClient = llmClient,
            vectorMemory = mockk<VectorMemoryService>(relaxed = true),
            worldBookPromptService = mockk {
                coEvery { activateForTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
            },
            worldChatContextProvider = mockk(relaxed = true),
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
            calendarHandler = calendarHandler,
            memoryAnalysisTrigger = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            relationshipAnalysisTrigger = mockk(relaxed = true),
            meetingDetectionTrigger = mockk(relaxed = true),
            openLoopDetectionTrigger = mockk(relaxed = true),
            openLoopRepository = mockk<OpenLoopRepository>(relaxed = true),
            promiseRepository = mockk<PromiseRepository>(relaxed = true),
            promiseToolHandler = mockk<ChatPromiseToolHandler>(relaxed = true),
            ourDayRepository = mockk<OurDayRepository>(relaxed = true) { coEvery { injectableForCharacter(any()) } returns emptyList() },
            meetingAppointmentStore = mockk(relaxed = true),
            errorFlow = MutableStateFlow(null),
            infoToastFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            toolRejectionMemory = rejectionMemory,
            agentTurnLoop = realLoop,
        )
    }

    @Test
    fun `thinBaseMode 主成功路径 5 项重型查询零调用 且核心 4 项照常加载`() = runBlocking {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("在看画展呢"))

        buildEngine().runAssistantTurn(toolConfig, character, thinSettings, userProfile = null, userMessageForEmbed = null)

        // 5 项重型查询 0 次调用
        coVerify(exactly = 0) { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { giftDao.userGiftsToCharacterDesc(any()) }
        coVerify(exactly = 0) { giftDao.characterGiftsToUserDesc(any()) }
        coVerify(exactly = 0) { petRepo.getAll() }
        coVerify(exactly = 0) { petInvSvc.recentPetShopItemNames(any(), any(), any()) }
        coVerify(exactly = 0) { scheduleDao.eventsForCharacterSince(any(), any()) }

        // 必须保留的 4 项照常加载
        coVerify(atLeast = 1) { scheduleDao.scheduleFor("c1", any()) }
        coVerify(atLeast = 1) { scheduleDao.eventsForSchedule("s1") }
        coVerify(atLeast = 1) { petRepo.getForCharacter("c1") }
        coVerify(atLeast = 1) { econSvc.resolveChatState("c1", any(), any(), any()) }
        coVerify(atLeast = 1) { meetingRepo.renderedForInjection("c1", any()) }
    }

    @Test
    fun `HTTP 400 工具拒收与坏参数降级均补齐 5 项且与非轻底座装配逐字节等价 并验证 resolveOtherPets 批查`() = runBlocking {
        // 1) HTTP 400 工具拒收降级
        val http400Sent = mutableListOf<List<ChatMessageDto>>()
        var callIdx = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            http400Sent.add(firstArg())
            if (callIdx++ == 0) flow { throw LlmError.Http(400, "tools unsupported") }
            else flowOf(StreamToken.Content("降级成功"))
        }
        buildEngine().runAssistantTurn(toolConfig, character, thinSettings, userProfile = null, userMessageForEmbed = null)
        assertEquals(2, http400Sent.size)
        val fallbackMsgs = http400Sent[1]

        // 5 项均恰补查 1 次，resolveOtherPets 走 getIdentitiesByUuids 且未逐个 characterRepo.get
        coVerify(exactly = 1) { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { giftDao.userGiftsToCharacterDesc("c1") }
        coVerify(exactly = 1) { petRepo.getAll() }
        coVerify(exactly = 1) { characterRepo.getIdentitiesByUuids(listOf("c2", "deleted-c", "c3")) }
        coVerify(exactly = 0) { characterRepo.get("c2") }
        coVerify(exactly = 1) { petInvSvc.recentPetShopItemNames(any(), any(), any()) }
        coVerify(exactly = 1) { scheduleDao.eventsForCharacterSince("c1", any()) }

        val fbText = fallbackMsgs.joinToString("\n") { it.content.orEmpty() }
        assertTrue("应按原顺序包含顾言的糯米与苏夏的布丁", fbText.indexOf("糯米") in 0 until fbText.indexOf("布丁"))
        assertFalse("已删角色宠物应跳过", fbText.contains("幽灵宠"))
        assertTrue("应包含最近购买冻干猫粮", fbText.contains("冻干猫粮"))
        assertTrue("应包含近三日日程爬山", fbText.contains("爬山"))

        // 2) 非轻底座基准对照：同配置关闭 toolCallingEnabled，逐字节对比消息内容
        val baselineSent = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            baselineSent.add(firstArg())
            flowOf(StreamToken.Content("基准成功"))
        }
        val plainConfig = toolConfig.copy(toolCallingEnabled = false)
        buildEngine().runAssistantTurn(plainConfig, character, thinSettings.copy(agentHistoryRecallEnabled = false), userProfile = null, userMessageForEmbed = null)
        assertEquals(1, baselineSent.size)
        assertEquals(
            "降级纯文本装配与初始即非轻底座装配应逐消息一致",
            baselineSent[0].map { it.role to it.content },
            fallbackMsgs.map { it.role to it.content },
        )
    }

    @Test
    fun `畸形工具参数降级触发 requireFullBaseExtras 且同回合仅补查一次`() = runBlocking {
        val sent = mutableListOf<List<ChatMessageDto>>()
        var callIdx = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            sent.add(firstArg())
            if (callIdx++ == 0) {
                flowOf(
                    StreamToken.ToolCallDelta(
                        ToolCallChunk(index = 0, id = "call-bad", functionName = "suggest_offline_meeting", argumentChunk = "{broken_json"),
                    ),
                )
            } else {
                flowOf(StreamToken.Content("正常降级回复"))
            }
        }

        buildEngine().runAssistantTurn(toolConfig, character, thinSettings, userProfile = null, userMessageForEmbed = null)
        assertEquals("坏参数应触发纯文本二次请求", 2, sent.size)
        coVerify(exactly = 1) { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { petInvSvc.recentPetShopItemNames(any(), any(), any()) }
        val fbText = sent[1].joinToString("\n") { it.content.orEmpty() }
        assertTrue(fbText.contains("喝了冷萃"))
        assertTrue(fbText.contains("冻干猫粮"))
    }

    @Test
    fun `媒体降级路径自动补齐 5 项重型上下文`() = runBlocking {
        mockkObject(ContentImageStore)
        try {
            coEvery { ContentImageStore.readDimensions(any()) } returns (1024 to 768)
            coEvery { ContentImageStore.loadAsDataUri(any()) } returns "data:image/jpeg;base64,AAAA"
            TurnMediaAttachments.clearCacheForTest()

            coEvery { messageRepo.recentChronological(any(), any()) } returns listOf(
                MessageEntity(
                    messageUUID = "u-img", conversationUuid = "conv-1", roleRaw = "user",
                    content = "看这张图", timestamp = now - 3_000L, imageRelativePath = "img.jpg",
                ),
            )
            val sent = mutableListOf<List<ChatMessageDto>>()
            var callIdx = 0
            every {
                llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            } answers {
                sent.add(firstArg())
                if (callIdx++ == 0) flow { throw LlmError.Http(400, "image_url not supported by model") }
                else flowOf(StreamToken.Content("收到"))
            }

            buildEngine().runAssistantTurn(
                toolConfig.copy(visionEnabled = true),
                character,
                thinSettings,
                userProfile = null,
                userMessageForEmbed = null,
            )

            assertEquals("媒体降级应重发一次无媒体纯文本请求", 2, sent.size)
            coVerify(exactly = 1) { momentSvc.buildMomentContext(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { giftDao.userGiftsToCharacterDesc("c1") }
            val fallbackText = sent[1].joinToString("\n") { it.content.orEmpty() }
            assertTrue("媒体降级回纯文本后应补齐朋友圈全量", fallbackText.contains("喝了冷萃"))
            assertTrue("媒体降级回纯文本后应补齐礼物历史", fallbackText.contains("<gift_history>"))
        } finally {
            unmockkObject(ContentImageStore)
        }
    }

    @Test
    fun `日历映射并发加载后安全回写且关开关清空`() = runBlocking {
        val sampleEvent = CalendarReader.CalEvent(
            title = "牙医预约", begin = now + 3_600_000L, end = now + 7_200_000L,
            location = "诊所", eventId = 42L,
        )
        coEvery { calendarReader.upcomingEvents(any(), any(), any()) } returns CalendarReader.UpcomingEvents(
            text = "[#E1] 牙医预约",
            eventRefMap = mapOf("#E1" to 42L),
            eventSnapshots = mapOf("#E1" to sampleEvent),
        )
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("记住了"))

        buildEngine().runAssistantTurn(
            toolConfig, character, thinSettings.copy(calendarIntegrationEnabled = true), userProfile = null, userMessageForEmbed = null,
        )
        assertEquals(mapOf("#E1" to 42L), calendarHandler.calendarEventRefMap)
        assertEquals(mapOf("#E1" to sampleEvent), calendarHandler.calendarEventSnapshots)

        buildEngine().runAssistantTurn(
            toolConfig, character, thinSettings.copy(calendarIntegrationEnabled = false), userProfile = null, userMessageForEmbed = null,
        )
        assertTrue(calendarHandler.calendarEventRefMap.isEmpty())
        assertTrue(calendarHandler.calendarEventSnapshots.isEmpty())
    }

    @Test
    fun `PromptBuilder 与 StructuredMemory 解码不在调用方线程执行`() = runBlocking {
        val callerThread = Thread.currentThread()
        val promptThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val decodeThreads = Collections.synchronizedList(mutableListOf<Thread>())

        mockkObject(PromptBuilder)
        mockkObject(StructuredMemory.Companion)
        try {
            every {
                PromptBuilder.buildMessages(
                    any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                    any(), any(), any(),
                )
            } answers {
                promptThreads.add(Thread.currentThread())
                callOriginal()
            }
            every { StructuredMemory.decode(any()) } answers {
                decodeThreads.add(Thread.currentThread())
                callOriginal()
            }
            every {
                llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
            } returns flowOf(StreamToken.Content("你好"))

            buildEngine().runAssistantTurn(toolConfig, character, thinSettings, userProfile = null, userMessageForEmbed = null)

            assertTrue("PromptBuilder.buildMessages 应当至少调用 1 次", promptThreads.isNotEmpty())
            assertTrue("PromptBuilder.buildMessages 不得在调用方线程执行：$promptThreads", promptThreads.none { it === callerThread })
            assertTrue("StructuredMemory.decode 应当至少调用 1 次", decodeThreads.isNotEmpty())
            assertTrue("StructuredMemory.decode 不得在调用方线程执行：$decodeThreads", decodeThreads.none { it === callerThread })
        } finally {
            unmockkObject(PromptBuilder)
            unmockkObject(StructuredMemory.Companion)
        }
    }
}
