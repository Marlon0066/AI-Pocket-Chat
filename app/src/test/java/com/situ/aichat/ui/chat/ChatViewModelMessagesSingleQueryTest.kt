package com.situ.aichat.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.network.NetworkMonitor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-6（图纸 §7 / E10）：[ChatViewModel.messages] 与 [ChatViewModel.messagesLoaded] 共享单流查询。
 * 同时订阅两条流时 `messageRepo.observeVisibleWindowed` 仅调用 1 次，且空列表首次发射后 `messagesLoaded` 立即翻 `true`。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelMessagesSingleQueryTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun buildViewModel(
        conversationUuid: String,
        messageRepo: MessageRepository,
        turnScope: CoroutineScope,
    ): ChatViewModel {
        val settingsRepo: SettingsRepository = mockk(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings())
        val networkMonitor: NetworkMonitor = mockk(relaxed = true)
        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        every { networkMonitor.statusChanged } returns MutableStateFlow(null)
        val conversationRepo: com.situ.aichat.data.repository.ConversationRepository = mockk(relaxed = true)
        every { conversationRepo.observeWithWallpaper(conversationUuid) } returns emptyFlow()
        every { conversationRepo.observeWithCharacter(conversationUuid) } returns emptyFlow()
        val stickerRepo: com.situ.aichat.data.repository.StickerRepository = mockk(relaxed = true)
        every { stickerRepo.observeAll() } returns emptyFlow()
        val notificationNavigator: com.situ.aichat.notification.NotificationNavigator = mockk(relaxed = true)
        every { notificationNavigator.pendingMeetupArrival } returns MutableStateFlow(null)
        val voiceRecorder: com.situ.aichat.stt.VoiceMessageRecorder = mockk(relaxed = true)
        every { voiceRecorder.isRecording } returns MutableStateFlow(false)

        return ChatViewModel(
            appContext = mockk(relaxed = true),
            db = mockk(relaxed = true),
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = mockk(relaxed = true),
            openLoopRepository = mockk(relaxed = true),
            promiseRepository = mockk(relaxed = true),
            promiseLedgerService = mockk(relaxed = true),
            ourDayRepository = mockk(relaxed = true),
            offlineMeetingMemoryRepository = mockk(relaxed = true),
            characterWriteLock = mockk(relaxed = true),
            apiConfigRepo = mockk(relaxed = true),
            apiFunctionRouter = mockk(relaxed = true),
            settingsRepo = settingsRepo,
            stickerRepo = stickerRepo,
            petRepo = mockk(relaxed = true),
            petWriteLock = mockk(relaxed = true),
            petInventoryPromptService = mockk(relaxed = true),
            userProfileDao = mockk(relaxed = true),
            scheduleDao = mockk(relaxed = true),
            calendarReader = mockk(relaxed = true),
            calendarWriter = mockk(relaxed = true),
            pendingCalendarActionStore = com.situ.aichat.data.calendar.PendingCalendarActionStore(),
            llmClient = mockk(relaxed = true),
            toolRejectionMemory = com.situ.aichat.data.remote.llm.ToolRejectionMemory(),
            agentTurnLoop = mockk(relaxed = true),
            vectorMemory = mockk(relaxed = true),
            imageMemorySummaryService = mockk(relaxed = true),
            turnVisionBridge = mockk(relaxed = true),
            worldBookPromptService = mockk(relaxed = true),
            worldChatContextProvider = mockk(relaxed = true),
            memoryService = mockk(relaxed = true),
            digestCoordinator = mockk(relaxed = true),
            inSceneRecapCoordinator = mockk(relaxed = true),
            structuredCoordinator = mockk(relaxed = true),
            growthCoordinator = mockk(relaxed = true),
            relationshipCoordinator = mockk(relaxed = true),
            affectKernel = mockk(relaxed = true),
            intentKernel = mockk(relaxed = true),
            notificationScheduler = mockk(relaxed = true),
            calendarNotificationScheduler = mockk(relaxed = true),
            notificationLearningService = mockk(relaxed = true),
            activeConversationStore = mockk(relaxed = true),
            momentGenerationService = mockk(relaxed = true),
            momentChatContextService = mockk(relaxed = true),
            offlineMeetingService = mockk(relaxed = true),
            offlineSummaryRetryCoordinator = mockk(relaxed = true),
            backgroundScheduler = mockk(relaxed = true),
            recoveryClaimTracker = mockk(relaxed = true),
            economicStateService = mockk(relaxed = true),
            giftDao = mockk(relaxed = true),
            giftSendService = mockk(relaxed = true),
            currencyService = mockk(relaxed = true),
            redPacketService = mockk(relaxed = true),
            redPacketDecisionService = mockk(relaxed = true),
            redPacketExpirationScanService = mockk(relaxed = true),
            redPacketDao = mockk(relaxed = true),
            meetingProposalCoordinator = mockk(relaxed = true),
            meetingAppointmentDao = mockk(relaxed = true),
            meetingAppointmentStore = mockk(relaxed = true),
            meetingFulfillmentService = mockk(relaxed = true),
            meetupNotificationService = mockk(relaxed = true),
            proactiveGiftMaintenanceService = mockk(relaxed = true),
            notificationNavigator = notificationNavigator,
            ttsService = mockk(relaxed = true),
            ttsConfigRepo = mockk(relaxed = true),
            ttsAudioPlayer = mockk(relaxed = true),
            sttEngine = mockk(relaxed = true),
            voiceRecorder = voiceRecorder,
            llmForegroundController = mockk(relaxed = true),
            networkMonitor = networkMonitor,
            contextLog = mockk(relaxed = true),
            chatTurnScope = turnScope,
            hotSessionTurnLoader = mockk(relaxed = true),
            hotSessionCoordinator = mockk(relaxed = true),
            savedStateHandle = SavedStateHandle(mapOf("conversationUuid" to conversationUuid)),
        )
    }

    @Test
    fun messagesAndMessagesLoadedShareSingleObserveVisibleWindowedQuery() = runBlocking {
        val convUuid = "conv-single-query"
        val messagesFlow = MutableSharedFlow<List<MessageEntity>>(replay = 0)
        val messageRepo: MessageRepository = mockk(relaxed = true)
        every { messageRepo.observeVisibleWindowed(convUuid, any()) } returns messagesFlow
        val turnScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val vm = buildViewModel(convUuid, messageRepo, turnScope)

        val msgJob = launch(Dispatchers.Unconfined) { vm.messages.collect { } }
        val loadedJob = launch(Dispatchers.Unconfined) { vm.messagesLoaded.collect { } }
        try {
            assertFalse("首次 DB 发射前 messagesLoaded 须为 false", vm.messagesLoaded.value)

            messagesFlow.emit(emptyList())
            val loadedAfterEmpty = withTimeout(3_000L) { vm.messagesLoaded.first { it } }
            assertTrue("空列表首次发射后 messagesLoaded 须立即翻 true", loadedAfterEmpty)
            assertEquals(emptyList<MessageEntity>(), vm.messages.value)

            val sample = MessageEntity(
                messageUUID = "m1",
                conversationUuid = convUuid,
                roleRaw = "user",
                content = "hi",
                timestamp = 1_000L,
            )
            messagesFlow.emit(listOf(sample))
            val nonEmpty = withTimeout(3_000L) { vm.messages.first { it.isNotEmpty() } }
            assertEquals(listOf(sample), nonEmpty)
            assertTrue(vm.messagesLoaded.value)

            verify(exactly = 1) { messageRepo.observeVisibleWindowed(convUuid, any()) }
        } finally {
            msgJob.cancel()
            loadedJob.cancel()
            vm.viewModelScope.cancel()
            turnScope.cancel()
        }
    }

    @Test
    fun onClearedBeforeAnyTurn_doesNotInitializeLazyAssistantTurnController() {
        val convUuid = "conv-quick-exit"
        val messageRepo: MessageRepository = mockk(relaxed = true)
        every { messageRepo.observeVisibleWindowed(convUuid, any()) } returns emptyFlow()
        val turnScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val vm = buildViewModel(convUuid, messageRepo, turnScope)
        try {
            val lazyField = ChatViewModel::class.java.getDeclaredField("assistantTurnControllerLazy").apply {
                isAccessible = true
            }
            val lazyHolder = lazyField.get(vm) as Lazy<*>
            assertFalse("构造后未发生发送/恢复，assistantTurnController 不得急切初始化", lazyHolder.isInitialized())

            // 模拟 300ms 内快速返回触发 onCleared：不崩且仍不触发惰性协作者构造
            val onClearedMethod = ChatViewModel::class.java.getDeclaredMethod("onCleared").apply {
                isAccessible = true
            }
            onClearedMethod.invoke(vm)
            assertFalse("onCleared 不得误初始化 assistantTurnController", lazyHolder.isInitialized())
        } finally {
            vm.viewModelScope.cancel()
            turnScope.cancel()
        }
    }
}
