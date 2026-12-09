package com.situ.aichat.ui.chat

import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.CharacterIdentity
import com.situ.aichat.data.local.dao.CharacterListItem
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.shortcut.ConversationShortcutPublisher
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 性能卷一 · T2-9（E15）：
 * 验证 [ChatListViewModel] 走 5 列瘦投影 `observeListItems()`（零调 `observeAll()`），保留人设副标题与壁纸路径；
 * [ConversationShortcutPublisher] 走 3 列瘦投影 `observeIdentities()`（零调 `observeAll()`）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatListAndShortcutProjectionTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `ChatListViewModel 走 observeListItems 零调 observeAll 并保留副标题与壁纸路径`() = runBlocking {
        val convRepo = mockk<ConversationRepository>(relaxed = true)
        every { convRepo.observeActive() } returns flowOf(
            listOf(
                ConversationEntity(uuid = "conv-1", title = "会话1", characterUuid = "c1", creationDate = 0L, lastMessageDate = 5000L),
            ),
        )
        val charRepo = mockk<CharacterRepository>(relaxed = true)
        val items = listOf(
            CharacterListItem("c1", "林夕", "/av/1.png", "温柔爱看书", "/wp/1.jpg"),
            CharacterListItem("c2", "顾言", null, "慢热摄影师", "/wp/2.jpg"),
        )
        every { charRepo.observeListItems() } returns flowOf(items)

        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings(scheduleSystemEnabled = false))
        val settingsPrefs = mockk<SettingsPreferences>(relaxed = true)
        every { settingsPrefs.appSkin } returns MutableStateFlow(AppSkin.LIULI)

        val vm = ChatListViewModel(
            conversationRepo = convRepo,
            characterRepo = charRepo,
            deletionService = mockk(relaxed = true),
            messageRepo = mockk(relaxed = true),
            quickReplyService = mockk(relaxed = true),
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            settingsRepository = settingsRepo,
            settingsPreferences = settingsPrefs,
        )

        try {
            org.junit.Assert.assertFalse("首发射前 loaded 须为 false", vm.loaded.value)
            val rows = withTimeout(5_000L) { vm.visibleRows.first { it.isNotEmpty() } }
            org.junit.Assert.assertTrue("首次发射后 loaded 须翻 true", vm.loaded.value)
            assertEquals(1, rows.size)
            assertEquals("林夕", rows[0].displayName)
            assertEquals("/wp/1.jpg", rows[0].character?.chatWallpaperPath)

            val picker = withTimeout(5_000L) { vm.pickerCharacters.first { it.size == 2 } }
            assertEquals(listOf("c1", "c2"), picker.map { it.uuid })
            assertEquals("温柔爱看书", picker[0].personalityDescription)
            assertEquals("慢热摄影师", picker[1].personalityDescription)

            verify(exactly = 1) { charRepo.observeListItems() }
            verify(exactly = 0) { charRepo.observeAll() }
        } finally {
            vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `Room 未首发射前已订阅 visibleRows 时 loaded 必须保持 false_首发射后才翻 true`() = runBlocking {
        val convFlow = MutableSharedFlow<List<ConversationEntity>>(replay = 0)
        val convRepo = mockk<ConversationRepository>(relaxed = true)
        every { convRepo.observeActive() } returns convFlow
        val charRepo = mockk<CharacterRepository>(relaxed = true)
        every { charRepo.observeListItems() } returns flowOf(emptyList())
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings(scheduleSystemEnabled = false))
        val settingsPrefs = mockk<SettingsPreferences>(relaxed = true)
        every { settingsPrefs.appSkin } returns MutableStateFlow(AppSkin.LIULI)

        val vm = ChatListViewModel(
            conversationRepo = convRepo,
            characterRepo = charRepo,
            deletionService = mockk(relaxed = true),
            messageRepo = mockk(relaxed = true),
            quickReplyService = mockk(relaxed = true),
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            settingsRepository = settingsRepo,
            settingsPreferences = settingsPrefs,
        )

        val collectJob = launch { vm.visibleRows.collect {} }
        try {
            repeat(5) { yield() }
            org.junit.Assert.assertFalse(
                "已订阅 visibleRows 但 Room observeActive 尚未首发射时，loaded 绝不可被 activeRows 假初值提前翻 true",
                vm.loaded.value,
            )

            convFlow.emit(emptyList())
            repeat(5) { yield() }
            org.junit.Assert.assertTrue("Room 首发射（即便空表）后 loaded 须翻 true", vm.loaded.value)
        } finally {
            collectJob.cancel()
            vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `ConversationShortcutPublisher 走 observeIdentities 零调 observeAll`() {
        val convRepo = mockk<ConversationRepository>(relaxed = true)
        every { convRepo.observeActive() } returns flowOf(
            listOf(
                ConversationEntity(uuid = "conv-1", title = "会话1", characterUuid = "c1", creationDate = 0L, lastMessageDate = 5000L),
            ),
        )
        val charRepo = mockk<CharacterRepository>(relaxed = true)
        every { charRepo.observeIdentities() } returns flowOf(listOf(CharacterIdentity("c1", "林夕", null)))

        val publisher = ConversationShortcutPublisher(
            context = RuntimeEnvironment.getApplication(),
            conversationRepo = convRepo,
            characterRepo = charRepo,
        )
        publisher.start()

        verify(timeout = 3_000L, atLeast = 1) { charRepo.observeIdentities() }
        coVerify(exactly = 0) { charRepo.observeAll() }
    }
}
