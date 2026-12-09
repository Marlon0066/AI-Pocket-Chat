package com.situ.aichat.world.link

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.WorldDao
import com.situ.aichat.data.local.entity.WorldStateEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.meeting.MeetupNotificationService
import com.situ.aichat.notification.CalendarNotificationScheduler
import com.situ.aichat.notification.StreakNotificationBridgeService
import com.situ.aichat.redpacket.RedPacketExpirationScanService
import com.situ.aichat.ui.AppViewModel
import com.situ.aichat.work.BackgroundScheduler
import com.situ.aichat.world.SettlementDay
import com.situ.aichat.world.SettlementWindow
import com.situ.aichat.world.WorldSettlementCoordinator
import com.situ.aichat.world.bulletin.WorldBulletinService
import com.situ.aichat.world.cast.WorldAffinityService
import com.situ.aichat.world.notify.WorldNotifyService
import com.situ.aichat.world.travel.WorldTravelService
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 性能卷一 · T2-5（E11）：
 * ① [WorldLinkRunner.runForegroundPass] 在 `Dispatchers.IO` 线程执行且编排顺序不变；
 * ② [AppViewModel.onAppForeground] 的 `NOTIFY_MATERIALIZE` 五步（含 `redPacketExpirationScanService.scan`）
 *    在 `Dispatchers.IO` 线程严格按原顺序执行，不阻塞主线程。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldLinkAndForegroundIoTest {

    @Test
    fun `WorldLinkRunner runForegroundPass 切至后台 IO 线程且保持原有编排顺序`() = runBlocking {
        val callerThread = Thread.currentThread()
        val observedThreads = Collections.synchronizedList(mutableListOf<Thread>())

        val worldDao = mockk<WorldDao>()
        val coordinator = mockk<WorldSettlementCoordinator>()
        val scribe = mockk<WorldMemoryScribe>()
        val moodSettler = mockk<WorldMoodSettler>()
        val bulletin = mockk<WorldBulletinService>()
        val scheduler = mockk<BackgroundScheduler>(relaxed = true)
        val affinity = mockk<WorldAffinityService>(relaxed = true)
        val travel = mockk<WorldTravelService>(relaxed = true)
        val notify = mockk<WorldNotifyService>(relaxed = true)
        val settingsRepo = mockk<SettingsRepository> {
            coEvery { getAppSettings() } returns AppSettings(worldSystemEnabled = true)
        }

        coEvery { worldDao.getState() } coAnswers {
            observedThreads += Thread.currentThread()
            WorldStateEntity(seed = 1L, userTimezoneId = "UTC", createdAt = 0L)
        }
        coEvery { coordinator.ensureSettled(any()) } coAnswers {
            observedThreads += Thread.currentThread()
            SettlementWindow(
                days = listOf(SettlementDay(LocalDate.ofEpochDay(20_000L), 20_000L, 0L)),
                truncatedDays = 0, absenceMs = 0L, firstRun = false,
            )
        }
        coEvery { scribe.scribeSince(any()) } coAnswers {
            observedThreads += Thread.currentThread()
            1
        }
        coEvery { moodSettler.settle(any(), any(), any()) } coAnswers {
            observedThreads += Thread.currentThread()
        }
        coEvery { bulletin.refresh(any(), any(), any(), any()) } coAnswers {
            observedThreads += Thread.currentThread()
            true
        }

        val runner = WorldLinkRunner(worldDao, coordinator, scribe, moodSettler, bulletin, scheduler, affinity, travel, notify, settingsRepo)
        runner.runForegroundPass(10_000L)

        assertTrue("应记录到 5 步执行线程", observedThreads.size >= 5)
        assertTrue("WorldLinkRunner 不得在调用方线程执行：$observedThreads", observedThreads.none { it === callerThread })
        coVerifyOrder {
            worldDao.getState()
            coordinator.ensureSettled(10_000L)
            scribe.scribeSince(any())
            moodSettler.settle(any(), any(), any())
            bulletin.refresh(any(), any(), any(), any())
        }
    }

    @Test
    fun `AppViewModel NOTIFY_MATERIALIZE 五步在 IO 线程严格按原顺序执行`() {
        val callerThread = Thread.currentThread()
        val stepsOrder = Collections.synchronizedList(mutableListOf<String>())
        val stepThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val allFiveDone = CountDownLatch(5)

        val bridge = mockk<StreakNotificationBridgeService>(relaxed = true)
        val msgRepo = mockk<MessageRepository>(relaxed = true)
        val calSched = mockk<CalendarNotificationScheduler>(relaxed = true)
        val meetupSvc = mockk<MeetupNotificationService>(relaxed = true)
        val redPacketScan = mockk<RedPacketExpirationScanService>(relaxed = true)

        coEvery { bridge.materializeDeliveredNotifications() } coAnswers {
            stepsOrder += "1_materialize"
            stepThreads += Thread.currentThread()
            allFiveDone.countDown()
        }
        coEvery { msgRepo.releaseAllHeldMessages() } coAnswers {
            stepsOrder += "2_release_held"
            stepThreads += Thread.currentThread()
            allFiveDone.countDown()
        }
        coEvery { calSched.refreshForForeground() } coAnswers {
            stepsOrder += "3_calendar_refresh"
            stepThreads += Thread.currentThread()
            allFiveDone.countDown()
        }
        coEvery { meetupSvc.rescheduleAll(any()) } coAnswers {
            stepsOrder += "4_meetup_reschedule"
            stepThreads += Thread.currentThread()
            allFiveDone.countDown()
        }
        coEvery { redPacketScan.scan(any()) } coAnswers {
            stepsOrder += "5_redpacket_scan"
            stepThreads += Thread.currentThread()
            allFiveDone.countDown()
        }
        val perfCollector = mockk<com.situ.aichat.diagnostics.perf.PerfCollector>(relaxed = true)
        every { perfCollector.beginForegroundTrace() } returns null

        val vm = AppViewModel(
            settings = mockk(relaxed = true),
            backgroundScheduler = mockk(relaxed = true),
            notificationBridge = bridge,
            notificationNavigator = mockk(relaxed = true),
            calendarNotificationScheduler = calSched,
            momentInteractionService = mockk(relaxed = true),
            momentRecoveryService = mockk(relaxed = true),
            petMaintenanceService = mockk(relaxed = true),
            growthAnalysisCoordinator = mockk(relaxed = true),
            archetypeCalibrator = mockk(relaxed = true),
            kernelPullback = mockk(relaxed = true),
            economyMaintenanceService = mockk(relaxed = true),
            proactiveGiftMaintenanceService = mockk(relaxed = true),
            redPacketExpirationScanService = redPacketScan,
            storyGenerationTaskManager = mockk(relaxed = true),
            petWidgetSync = mockk(relaxed = true),
            characterStatusWidgetSync = mockk(relaxed = true),
            momentWidgetSync = mockk(relaxed = true),
            petReminderSync = mockk(relaxed = true),
            conversationShortcutPublisher = mockk(relaxed = true),
            reliabilityPromptController = mockk(relaxed = true),
            appNightModeSync = mockk(relaxed = true),
            wallpaperMaintenanceService = mockk(relaxed = true),
            firstMessageDateBackfill = mockk(relaxed = true),
            meetupNotificationService = meetupSvc,
            meetingMissedReactionService = mockk(relaxed = true),
            backgroundWorkDiagnostics = mockk(relaxed = true),
            perfCollector = perfCollector,
            settingsRepository = mockk(relaxed = true),
            messageRepository = msgRepo,
            worldLinkRunner = mockk(relaxed = true),
            hotSessionCompactionCoordinator = mockk(relaxed = true),
            worldNativePortraitBackfill = mockk(relaxed = true),
        )
        val store = ViewModelStore()
        try {
            vm.onAppForeground()
            assertTrue("五步应在 5 秒内于后台 IO 线程全部执行完成", allFiveDone.await(5, TimeUnit.SECONDS))
            assertEquals(
                listOf("1_materialize", "2_release_held", "3_calendar_refresh", "4_meetup_reschedule", "5_redpacket_scan"),
                stepsOrder.take(5),
            )
            assertTrue("NOTIFY_MATERIALIZE 五步均不得在调用方主线程执行：$stepThreads", stepThreads.none { it === callerThread })
        } finally {
            vm.onAppBackground()
            vm.viewModelScope.cancel()
            store.clear()
            AppViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(vm)
        }
    }
}
