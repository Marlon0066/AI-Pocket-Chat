package com.situ.aichat.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.ActivityBucketAnalyzer
import com.situ.aichat.notification.NotificationAlarmScheduler
import com.situ.aichat.notification.NotificationLearningService
import com.situ.aichat.notification.NotificationScheduler
import com.situ.aichat.notification.NotificationSchedulerStore
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.chat.LiuliChatEffects
import com.situ.aichat.ui.liuli.chat.rememberLiuliChatSession
import com.situ.aichat.ui.voicecall.VoiceCallPreflightViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * T2-12（卷一 §3.2 #6 / E11）：
 * 1. `NotificationScheduler.suppressImpending` 在 `Dispatchers.IO` 非主线程读取 `store.scheduledFor`；
 * 2. `LiuliChatEffects` 第 0 帧 `characterUuid = null` 随后异步更新为非空 uuid，触发 `ON_RESUME`/`ON_START`
 *    时能通过 `rememberUpdatedState` 拿到最新 uuid 回调刷新。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class NotificationSchedulerIoAndEffectsRefreshTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun suppressImpending_runsStoreReadOnIoDispatcherNotCallerThread() = runBlocking {
        val callerThread = Thread.currentThread().name
        var observedStoreThread: String? = null

        val settingsRepo: SettingsRepository = mockk(relaxed = true)
        coEvery { settingsRepo.isCharacterNotificationEnabled("ch-1") } returns true
        val store: NotificationSchedulerStore = mockk(relaxed = true)
        every { store.scheduledFor("ch-1") } answers {
            observedStoreThread = Thread.currentThread().name
            emptyList()
        }

        val scheduler = NotificationScheduler(
            context = RuntimeEnvironment.getApplication(),
            characterRepository = mockk<CharacterRepository>(relaxed = true),
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            conversationDao = mockk<ConversationDao>(relaxed = true),
            settingsRepository = settingsRepo,
            alarmScheduler = mockk<NotificationAlarmScheduler>(relaxed = true),
            store = store,
            learningService = mockk<NotificationLearningService>(relaxed = true),
            activityBucketAnalyzer = mockk<ActivityBucketAnalyzer>(relaxed = true),
            clock = Clock.fixed(Instant.ofEpochMilli(1_700_000_000_000L), ZoneOffset.UTC),
        )

        scheduler.suppressImpending("ch-1")
        assertTrue("store.scheduledFor 须已被调用", observedStoreThread != null)
        assertNotEquals("suppressImpending 须切到 IO 线程，不得停留在调用线程", callerThread, observedStoreThread)
    }

    @Test
    fun liuliChatEffects_lifecycleObserverReadsUpdatedCharacterUuidAfterInitialNull() {
        val fakeOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        compose.runOnUiThread { fakeOwner.registry.currentState = Lifecycle.State.CREATED }

        val charUuidState = mutableStateOf<String?>(null)
        val voiceUuidState = mutableStateOf<String?>(null)
        val hasCallsState = mutableStateOf(false)
        val refreshedWorldUuids = mutableListOf<String>()

        val vm: ChatViewModel = mockk(relaxed = true)
        every { vm.error } returns MutableStateFlow(null)
        every { vm.infoToast } returns MutableStateFlow(null)
        every { vm.hasMoreOlderMessages } returns MutableStateFlow(false)
        val imageFacade: ChatImageFacade = mockk(relaxed = true)
        every { imageFacade.hasVision } returns MutableStateFlow(false)
        every { imageFacade.viewerToast } returns MutableStateFlow(null)
        every { imageFacade.viewerSaving } returns MutableStateFlow(false)
        every { vm.image } returns imageFacade

        val preflightVm: VoiceCallPreflightViewModel = mockk(relaxed = true)

        compose.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides fakeOwner,
                LocalAppHaptics provides AppHaptics(null),
            ) {
                val session = rememberLiuliChatSession(
                    viewModel = vm,
                    preflightVm = preflightVm,
                    characterUuid = voiceUuidState.value,
                    onOpenCharacterVoiceSettings = {},
                    onOpenTtsConfig = {},
                )
                LiuliChatEffects(
                    session = session,
                    viewModel = vm,
                    onRefreshWorld = { refreshedWorldUuids.add(it) },
                    preflightVm = preflightVm,
                    characterUuid = charUuidState.value,
                    characterUuidForVoice = voiceUuidState.value,
                    hasCallRecordCards = hasCallsState.value,
                    typingSlot = null,
                    messages = emptyList(),
                    offlineChrome = false,
                    reduceMotion = true,
                )
            }
        }
        compose.waitForIdle()

        // 模拟 Room 异步返回角色 uuid 且包含通话卡，之后从详情/设置页返回聊天（ON_START + ON_RESUME）
        charUuidState.value = "char-late-42"
        voiceUuidState.value = "char-late-42"
        hasCallsState.value = true
        compose.waitForIdle()

        compose.runOnUiThread {
            fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            fakeOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        compose.waitForIdle()

        assertEquals(listOf("char-late-42"), refreshedWorldUuids)
        verify(exactly = 1) { preflightVm.refresh("char-late-42") }
    }
}
