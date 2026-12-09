package com.situ.aichat.ui.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.ConversationWithCharacter
import com.situ.aichat.data.local.dao.MeetingAppointmentDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-6（卷一 §3.2 / E7 / E10）：
 * 1. 有首帧快照时 `conversation`/`character`/`messages`/`messagesLoaded` 第 0 帧即就绪；
 * 2. 无快照时 `messagesLoaded == false`；
 * 3. `ChatViewModel` 构造期 0 次调用 `meetingAppointmentDao.observeActiveForConversation`（`promiseHintBlocked` 已去 `Eagerly`）；
 * 4. `conversation` 更新（如 markRead/心情更新）经 `observeWithCharacter` 单流原子发射，0 次触发 `characterRepo.observe(...)`。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatViewModelEntrySnapshotAndQueryTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        ChatEntrySnapshotCache.clearForTest()
    }

    @After
    fun tearDown() {
        ChatEntrySnapshotCache.clearForTest()
        Dispatchers.resetMain()
    }

    private fun buildViewModel(
        conversationUuid: String,
        conversationRepo: ConversationRepository,
        characterRepo: CharacterRepository,
        messageRepo: MessageRepository,
        meetingAppointmentDao: MeetingAppointmentDao,
        turnScope: CoroutineScope,
    ): ChatViewModel {
        val settingsRepo: SettingsRepository = mockk(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings())
        val networkMonitor: NetworkMonitor = mockk(relaxed = true)
        every { networkMonitor.isConnected } returns MutableStateFlow(true)
        every { networkMonitor.statusChanged } returns MutableStateFlow(null)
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
            characterRepo = characterRepo,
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
            meetingAppointmentDao = meetingAppointmentDao,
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
    fun warmSnapshotPopulatesFrameZeroAndSkipsEagerMeetingQueryAndCharacterRestart() = runBlocking {
        val convUuid = "conv-snap"
        val charUuid = "char-snap"
        val conv = ConversationEntity(uuid = convUuid, title = "林栀", characterUuid = charUuid, creationDate = 10L, lastMessageDate = 500L)
        val character = CharacterEntity(uuid = charUuid, name = "林栀", avatarPath = "/av/1.jpg", chatWallpaperPath = "/wp/1.jpg", creationDate = 10L)
        val msg = MessageEntity(messageUUID = "m1", conversationUuid = convUuid, roleRaw = "assistant", content = "早安", timestamp = 500L)

        ChatEntrySnapshotCache.recordObservedHeader(conv, character)
        ChatEntrySnapshotCache.recordObservedMessages(convUuid, listOf(msg), 500L)

        val pairFlow = MutableSharedFlow<ConversationWithCharacter?>(replay = 0)
        val conversationRepo: ConversationRepository = mockk(relaxed = true)
        every { conversationRepo.observeWithCharacter(convUuid) } returns pairFlow
        val characterRepo: CharacterRepository = mockk(relaxed = true)
        val messageRepo: MessageRepository = mockk(relaxed = true)
        every { messageRepo.observeVisibleWindowed(convUuid, any()) } returns emptyFlow()
        val meetingDao: MeetingAppointmentDao = mockk(relaxed = true)
        val turnScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val vm = buildViewModel(convUuid, conversationRepo, characterRepo, messageRepo, meetingDao, turnScope)
        try {
            // 第 0 帧：无需任何 DB 发射即已就绪
            assertNotNull(vm.conversation.value)
            assertEquals(character, vm.character.value)
            assertEquals("/wp/1.jpg", vm.conversationWithWallpaper.value?.chatWallpaperPath)
            assertEquals(listOf(msg), vm.messages.value)
            assertTrue(vm.messagesLoaded.value)
            assertEquals("林栀", vm.initialHeaderName)
            assertEquals("/av/1.jpg", vm.initialHeaderAvatarPath)

            // 构造期绝不急切查询 meeting_appointments
            verify(exactly = 0) { meetingDao.observeActiveForConversation(any()) }

            // 会话字段更新（模拟 markRead 改 cachedUnreadCount）：经单流原子发射，绝不触发 characterRepo.observe
            val job = launch(Dispatchers.Unconfined) { vm.character.collect {} }
            try {
                pairFlow.emit(ConversationWithCharacter(conv.copy(cachedUnreadCount = 0), character))
                val updated = withTimeout(2_000L) { vm.conversation.first { it?.cachedUnreadCount == 0 } }
                assertEquals(0, updated?.cachedUnreadCount)
                verify(exactly = 0) { characterRepo.observe(any()) }
            } finally {
                job.cancel()
            }
        } finally {
            vm.viewModelScope.cancel()
            turnScope.cancel()
        }
    }

    @Test
    fun coldEntryWithoutSnapshotStartsWithMessagesLoadedFalse() {
        val convUuid = "conv-cold"
        val conversationRepo: ConversationRepository = mockk(relaxed = true)
        every { conversationRepo.observeWithCharacter(convUuid) } returns emptyFlow()
        val messageRepo: MessageRepository = mockk(relaxed = true)
        every { messageRepo.observeVisibleWindowed(convUuid, any()) } returns emptyFlow()
        val meetingDao: MeetingAppointmentDao = mockk(relaxed = true)
        val turnScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val vm = buildViewModel(convUuid, conversationRepo, mockk(relaxed = true), messageRepo, meetingDao, turnScope)
        try {
            assertFalse("无快照冷进时 messagesLoaded 须为 false", vm.messagesLoaded.value)
            assertFalse("无快照冷进时 canStartCall 须为 false（由顶栏透明占位稳框）", vm.canStartCall.value)
            assertTrue(vm.messages.value.isEmpty())
            verify(exactly = 0) { meetingDao.observeActiveForConversation(any()) }
        } finally {
            vm.viewModelScope.cancel()
            turnScope.cancel()
        }
    }

    @Test
    fun seededFromList_hasFrameZeroCallButton_andRemovingWallpaperNeverResurrectsOldWallpaper() = runBlocking {
        val convUuid = "conv-seed-fix"
        val charUuid = "char-seed-fix"
        val conv = ConversationEntity(uuid = convUuid, title = "云野", characterUuid = charUuid, creationDate = 10L, lastMessageDate = 500L)
        val row = ChatListViewModel.Row(
            conversation = conv,
            character = com.situ.aichat.data.local.dao.CharacterListItem(
                uuid = charUuid,
                name = "云野",
                avatarPath = "/av/old.jpg",
                personalityDescription = "",
                chatWallpaperPath = "/wp/old.jpg",
            ),
        )
        ChatEntrySnapshotCache.seedFromListRow(row, scheduleStatus = "看书中")

        val pairFlow = MutableSharedFlow<ConversationWithCharacter?>(replay = 0)
        val conversationRepo: ConversationRepository = mockk(relaxed = true)
        every { conversationRepo.observeWithCharacter(convUuid) } returns pairFlow
        val messageRepo: MessageRepository = mockk(relaxed = true)
        every { messageRepo.observeVisibleWindowed(convUuid, any()) } returns emptyFlow()
        val turnScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val vm = buildViewModel(convUuid, conversationRepo, mockk(relaxed = true), messageRepo, mockk(relaxed = true), turnScope)
        try {
            // 首次从列表点进：character 尚未从 DB 返回，但 hasCharacter=true → 第 0 帧即可渲染通话钮，零 50dp 名片跳宽
            assertEquals(null, vm.character.value)
            assertTrue("首次点进列表行 Frame 0 canStartCall 须为 true", vm.canStartCall.value)
            assertEquals("/wp/old.jpg", vm.conversationWithWallpaper.value?.chatWallpaperPath)

            val j1 = launch(Dispatchers.Unconfined) { vm.conversationWithWallpaper.collect {} }
            val j2 = launch(Dispatchers.Unconfined) { vm.canStartCall.collect {} }
            try {
                // 用户编辑角色移除壁纸后返回：character != null 且 chatWallpaperPath == null，绝不能回退复活旧快照壁纸
                val noWpChar = CharacterEntity(uuid = charUuid, name = "云野", avatarPath = "/av/old.jpg", chatWallpaperPath = null, creationDate = 10L)
                pairFlow.emit(ConversationWithCharacter(conv, noWpChar))
                val updatedWp = withTimeout(2_000L) { vm.conversationWithWallpaper.first { it?.chatWallpaperPath == null } }
                assertEquals(null, updatedWp?.chatWallpaperPath)
                assertTrue(vm.canStartCall.value)

                // 若 DB 发出孤儿会话（character == null）：canStartCall 须立刻收起为 false
                pairFlow.emit(ConversationWithCharacter(conv, null))
                val orphanCanCall = withTimeout(2_000L) { vm.canStartCall.first { !it } }
                assertFalse(orphanCanCall)
            } finally {
                j1.cancel()
                j2.cancel()
            }
        } finally {
            vm.viewModelScope.cancel()
            turnScope.cancel()
        }
    }
}
