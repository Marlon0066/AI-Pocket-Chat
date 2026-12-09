package com.situ.aichat.ui.chat

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.CharacterListItem
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationDeletionService
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.quickreply.ListQuickReplyService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Collections

/**
 * T2-1（卷一 §3.1 / E2）：断言 [ChatListViewModel] 倒序预热前 3 张可见壁纸，
 * 使列表首位（置顶/最近聊天）最后写入、居于 `WallpaperStore` LRU MRU 头部。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatWallpaperPreheatOrderTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
    }

    @After
    fun tearDown() {
        unmockkStatic("com.situ.aichat.ui.chat.ChatWallpaperStateKt")
        Dispatchers.resetMain()
    }

    @Test
    fun preheatLoadsWallpapersInReverseOrderSoFirstChatEndsUpMru() = runBlocking {
        val loadedOrder = Collections.synchronizedList(mutableListOf<String>())
        val allThreeLoaded = CompletableDeferred<Unit>()

        mockkStatic("com.situ.aichat.ui.chat.ChatWallpaperStateKt")
        coEvery { loadChatWallpaper(any(), any()) } coAnswers {
            val path = firstArg<String>()
            loadedOrder.add(path)
            if (loadedOrder.size == 3) allThreeLoaded.complete(Unit)
            null
        }

        val convs = listOf(
            ConversationEntity(uuid = "c1", characterUuid = "ch1", title = "一号", creationDate = 1L, lastMessageDate = 300L, isPinned = true),
            ConversationEntity(uuid = "c2", characterUuid = "ch2", title = "二号", creationDate = 2L, lastMessageDate = 200L),
            ConversationEntity(uuid = "c3", characterUuid = "ch3", title = "三号", creationDate = 3L, lastMessageDate = 100L),
        )
        val chars = listOf(
            CharacterListItem(uuid = "ch1", name = "一号", avatarPath = null, personalityDescription = "", chatWallpaperPath = "/wp/first.jpg"),
            CharacterListItem(uuid = "ch2", name = "二号", avatarPath = null, personalityDescription = "", chatWallpaperPath = "/wp/second.jpg"),
            CharacterListItem(uuid = "ch3", name = "三号", avatarPath = null, personalityDescription = "", chatWallpaperPath = "/wp/third.jpg"),
        )

        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        every { conversationRepo.observeActive() } returns flowOf(convs)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        every { characterRepo.observeListItems() } returns flowOf(chars)
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings(scheduleSystemEnabled = false))
        val settingsPrefs = mockk<SettingsPreferences>(relaxed = true)
        every { settingsPrefs.appSkin } returns flowOf(AppSkin.LIULI)

        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    ChatListViewModel(
                        conversationRepo = conversationRepo,
                        characterRepo = characterRepo,
                        deletionService = mockk<ConversationDeletionService>(relaxed = true),
                        messageRepo = mockk<MessageRepository>(relaxed = true),
                        quickReplyService = mockk<ListQuickReplyService>(relaxed = true),
                        scheduleDao = mockk<ScheduleDao>(relaxed = true),
                        settingsRepository = settingsRepo,
                        settingsPreferences = settingsPrefs,
                    ) as T
            },
        )[ChatListViewModel::class.java]

        val collectJob = launch(Dispatchers.Default) { vm.visibleRows.collect {} }
        try {
            withTimeout(5_000L) { allThreeLoaded.await() }
            assertEquals(
                "应按倒序预热，确保首位聊天壁纸最后写入处于 MRU",
                listOf("/wp/third.jpg", "/wp/second.jpg", "/wp/first.jpg"),
                loadedOrder.toList(),
            )
        } finally {
            collectJob.cancel()
            store.clear()
        }
    }
}
