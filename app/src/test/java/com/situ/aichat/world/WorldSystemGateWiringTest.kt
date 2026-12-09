package com.situ.aichat.world

import android.os.Looper
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MomentRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.prompt.memory.MeetingArchiveVectorService
import com.situ.aichat.prompt.memory.OurDayVectorService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.story.StoryChapterVectorService
import com.situ.aichat.ui.NavBadgeViewModel
import com.situ.aichat.ui.settings.SystemTogglesViewModel
import com.situ.aichat.work.EmbeddingBackfillWorker
import com.situ.aichat.world.link.WorldMemoryEmbedder
import com.situ.aichat.world.notify.WorldNotifyService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 卷四复核 R1 🟡-3：补齐 [SystemTogglesViewModel]（E9 闹钟即时清理/重烤）、[NavBadgeViewModel]（E6/E7 冷启直读真值防竞态）
 * 与 [EmbeddingBackfillWorker]（E12 关闭态跳过世界记忆嵌入）三条关键接线单测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldSystemGateWiringTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `SystemTogglesViewModel_关闭总开关立即清闹钟_开启总开关立即重烤闹钟`() {
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns flowOf(AppSettings())
        }
        val notifyService = mockk<WorldNotifyService>(relaxed = true)
        val vm = SystemTogglesViewModel(settingsRepo, notifyService)

        vm.setWorldSystemEnabled(false)
        idle()
        coVerifyOrder {
            settingsRepo.setWorldSystemEnabled(false)
            notifyService.cancelAllPendingAlarmsAndNotifications()
        }

        vm.setWorldSystemEnabled(true)
        idle()
        coVerifyOrder {
            settingsRepo.setWorldSystemEnabled(true)
            notifyService.rescheduleArrivals(any())
        }
    }

    @Test
    fun `NavBadgeViewModel_冷启深链isWorldSystemEnabledNow直读持久化值不受stateIn默认false影响`() = runBlocking {
        val convRepo = mockk<ConversationRepository> { every { observeTotalUnread() } returns flowOf(0) }
        val momentRepo = mockk<MomentRepository> { every { observeUnreadNotificationCount() } returns flowOf(0) }
        val prefs = mockk<SettingsPreferences> { every { bottomNavOpacity } returns flowOf(0.8f) }
        val persisted = MutableStateFlow(AppSettings(worldSystemEnabled = true))
        val settingsRepo = mockk<SettingsRepository> {
            every { appSettings } returns persisted
            coEvery { getAppSettings() } answers { persisted.value }
        }
        val vm = NavBadgeViewModel(convRepo, momentRepo, prefs, settingsRepo)

        // StateFlow 未被 collect 前初值仍为 false，但 isWorldSystemEnabledNow 必须返回持久化真值 true（E7）
        assertFalse(vm.worldSystemEnabled.value)
        assertTrue(vm.isWorldSystemEnabledNow())

        // 切关后直读返回 false，拦截残余世界通知深链（E6）
        persisted.value = AppSettings(worldSystemEnabled = false)
        assertFalse(vm.isWorldSystemEnabledNow())
    }

    @Test
    fun `EmbeddingBackfillWorker_关闭态跳过世界记忆嵌入且不拦其他回填_开启态正常回填`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val params = mockk<WorkerParameters>(relaxed = true)
        val vectorMemory = mockk<VectorMemoryService>(relaxed = true)
        val worldEmbedder = mockk<WorldMemoryEmbedder>(relaxed = true)
        val meetingVector = mockk<MeetingArchiveVectorService>(relaxed = true)
        val ourDayVector = mockk<OurDayVectorService>(relaxed = true)
        val storyVector = mockk<StoryChapterVectorService>(relaxed = true)
        val settingsRepo = mockk<SettingsRepository>()

        val worker = EmbeddingBackfillWorker(
            appContext = context,
            params = params,
            vectorMemory = vectorMemory,
            worldMemoryEmbedder = worldEmbedder,
            meetingArchiveVector = meetingVector,
            ourDayVector = ourDayVector,
            storyChapterVector = storyVector,
            settingsRepository = settingsRepo,
        )

        coEvery { settingsRepo.getAppSettings() } returns AppSettings(worldSystemEnabled = false)
        assertTrue(worker.doWork() is ListenableWorker.Result.Success)
        coVerify(exactly = 0) { worldEmbedder.backfillMissing() }
        coVerify(exactly = 1) { vectorMemory.backfillMissingEmbeddings() }
        coVerify(exactly = 1) { meetingVector.backfillMissing() }
        coVerify(exactly = 1) { ourDayVector.backfillMissing() }
        coVerify(exactly = 1) { storyVector.backfillMissing() }

        coEvery { settingsRepo.getAppSettings() } returns AppSettings(worldSystemEnabled = true)
        assertTrue(worker.doWork() is ListenableWorker.Result.Success)
        coVerify(exactly = 1) { worldEmbedder.backfillMissing() }
    }
}
