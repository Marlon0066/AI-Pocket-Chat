package com.situ.aichat.ui.settings

import android.os.Looper
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.local.entity.WorldBookEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.data.model.AutoBackupConfig
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.worldbook.WorldBookRepository
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.tts.TtsConfiguration
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.tts.TtsProviderType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** T2-5：设置主页聚合快照 VM（卷二：验证记忆预设、氛围卡、陪伴开启数与合算动态通知计数）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsOverviewViewModelTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun buildVm(
        activeConfig: ApiConfigEntity? = null,
        skin: AppSkin = AppSkin.CLAY,
        mode: AppearanceMode = AppearanceMode.SYSTEM,
        provider: TtsProviderType = TtsProviderType.SYSTEM,
        appSettings: AppSettings = AppSettings(),
        backupConfig: AutoBackupConfig = AutoBackupConfig(),
        worldBooks: List<WorldBookEntity> = emptyList(),
        embedderState: TextEmbedder.LoadState = TextEmbedder.LoadState.LOADED,
        recentFailures24h: Int = 0,
    ): SettingsOverviewViewModel {
        val apiRepo = mockk<ApiConfigRepository> { every { observeActive() } returns flowOf(activeConfig) }
        val prefs = mockk<SettingsPreferences> {
            every { appSkin } returns flowOf(skin)
            every { appearanceMode } returns flowOf(mode)
            every { currentAppSkin } returns skin
            every { currentAppearanceMode } returns mode
        }
        val settingsRepo = mockk<SettingsRepository> {
            every { this@mockk.appSettings } returns flowOf(appSettings)
            every { autoBackupConfig } returns flowOf(backupConfig)
            every { currentSettings } returns appSettings
            every { currentAutoBackupConfig } returns backupConfig
        }
        val ttsRepo = mockk<TtsConfigurationRepository> {
            every { configuration } returns flowOf(TtsConfiguration(providerType = provider))
        }
        val wbRepo = mockk<WorldBookRepository> { every { observeAllBooks() } returns flowOf(worldBooks) }
        val embedder = mockk<TextEmbedder> { every { loadState } returns MutableStateFlow(embedderState) }
        val logDao = mockk<LogDao> { every { recentFailureCountSince(any()) } returns flowOf(recentFailures24h) }
        return SettingsOverviewViewModel(apiRepo, prefs, settingsRepo, ttsRepo, wbRepo, embedder, logDao)
    }

    private fun <T> withSubscription(vm: SettingsOverviewViewModel, block: () -> T): T {
        val scope = CoroutineScope(Dispatchers.Main + Job())
        scope.launch { vm.snapshot.collect {} }
        idle()
        return try {
            block()
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    @Test
    fun `聚合快照按规格映射_自定义记忆预设_纯夜氛围_陪伴开启数`() {
        val cfg = mockk<ApiConfigEntity> {
            every { providerName } returns "DeepSeek"
            every { modelName } returns "deepseek-chat"
        }
        val b1 = mockk<WorldBookEntity> { every { enabled } returns true }
        val b2 = mockk<WorldBookEntity> { every { enabled } returns false }
        val b3 = mockk<WorldBookEntity> { every { enabled } returns true }
        val vm = buildVm(
            activeConfig = cfg,
            skin = AppSkin.LIULI,
            mode = AppearanceMode.DARK,
            provider = TtsProviderType.MINIMAX,
            appSettings = AppSettings(
                replySegmentMin = 3,
                replySegmentMax = 7,
                offlineBackgroundStyleRaw = "solidColor",
                characterCanSendStickersEnabled = true,
                shortTermMemoryLength = 40,
                scheduleSystemEnabled = true,
                growthSystemEnabled = false,
                petSystemEnabled = true,
                currencySystemEnabled = false,
                calendarIntegrationEnabled = false,
                worldVividnessTier = AppSettings.WORLD_VIVIDNESS_RICH,
                diaryAutoGenerateEnabled = true,
                diaryAutoGenerateTime = "22:30",
                momentAutoPostFrequency = 3,
                storyCreationTemperature = 1.2,
                notificationsEnabled = false,
            ),
            backupConfig = AutoBackupConfig(enabled = true, lastBackupAt = 1_700_000_000_000L),
            worldBooks = listOf(b1, b2, b3),
            embedderState = TextEmbedder.LoadState.LOADED,
            recentFailures24h = 4,
        )
        withSubscription(vm) {
            val s = vm.snapshot.value
            assertEquals("deepseek-chat", s.activeConfigLabel)
            assertEquals(AppSkin.LIULI, s.appSkin)
            assertEquals(AppearanceMode.DARK, s.appearanceMode)
            assertEquals(3..7, s.replySegmentRange)
            assertTrue(s.stickersEnabled)
            assertEquals(TtsProviderType.MINIMAX.displayName, s.ttsProviderName)
            assertEquals(OfflineAtmospherePreset.PURE_NIGHT, s.offlineAtmosphere)
            assertNull(s.memoryPreset)
            assertEquals(2, s.enabledWorldBookCount)
            assertEquals(2, s.companionActiveCount)
            assertEquals(AppSettings.WORLD_VIVIDNESS_RICH, s.worldVividnessTier)
            assertTrue(s.diaryAutoEnabled)
            assertEquals("22:30", s.diaryAutoTime)
            assertEquals(3, s.momentAutoPostFrequency)
            assertEquals(1.2, s.storyTemperature, 0.001)
            assertFalse(s.notificationsEnabled)
            assertTrue(s.autoBackupEnabled)
            assertEquals(1_700_000_000_000L, s.lastBackupAt)
            assertEquals(4, s.recentFailures24h)
            assertEquals(TextEmbedder.LoadState.LOADED, vm.embedderLoadState.value)
        }
    }

    @Test
    fun `聚合快照默认黄金值命中均衡推荐且默认世界关时合算7类活跃通知`() {
        val vm = buildVm(
            activeConfig = null,
            skin = AppSkin.CLAY,
            mode = AppearanceMode.LIGHT,
            provider = TtsProviderType.VOLINK,
            embedderState = TextEmbedder.LoadState.FAILED,
        )
        withSubscription(vm) {
            val s = vm.snapshot.value
            assertNull(s.activeConfigLabel)
            assertEquals(MemoryPreset.BALANCED, s.memoryPreset)
            assertEquals(OfflineAtmospherePreset.STARS, s.offlineAtmosphere)
            assertFalse(s.worldSystemEnabled)
            assertEquals(5, s.companionActiveCount)
            assertTrue(s.notificationsEnabled)
            assertEquals(7, s.activeNotifCategoryCount)
            assertEquals(TextEmbedder.LoadState.FAILED, vm.embedderLoadState.value)
        }
    }

    @Test
    fun `卷四 世界系统开启时陪伴活跃数升至6且活跃通知升至8类`() {
        val vm = buildVm(appSettings = AppSettings(worldSystemEnabled = true))
        withSubscription(vm) {
            val s = vm.snapshot.value
            assertTrue(s.worldSystemEnabled)
            assertEquals(6, s.companionActiveCount)
            assertEquals(8, s.activeNotifCategoryCount)
        }
    }

    @Test
    fun `全部通知类别关闭时活跃计数为空以回显已关闭`() {
        val vm = buildVm(
            appSettings = AppSettings(
                notificationsEnabled = false,
                worldNotificationTier = AppSettings.WORLD_NOTIFICATION_SILENT,
                economyNotificationTier = EconomyNotificationTier.OFF.raw,
                milestoneNotificationEnabled = false,
                momentNewPostNotificationEnabled = false,
                notifMomentInteractionEnabled = false,
                notifStoryFinishedEnabled = false,
                notifMeetingReminderEnabled = false,
                notifRedPacketExpiringEnabled = false,
            ),
        )
        withSubscription(vm) {
            val s = vm.snapshot.value
            assertFalse(s.notificationsEnabled)
            assertNull(s.activeNotifCategoryCount)
        }
    }

    @Test
    fun `主力配置模型名空白时回落服务商名称`() {
        val blankModelCfg = mockk<ApiConfigEntity> {
            every { providerName } returns "OpenRouter"
            every { modelName } returns "   "
        }
        val vm = buildVm(activeConfig = blankModelCfg)
        withSubscription(vm) {
            assertEquals("OpenRouter", vm.snapshot.value.activeConfigLabel)
        }
    }

    @Test
    fun `首帧未发射前 loaded 为 false 且预填同步快照，首发射后翻 true（E5）`() {
        val vm = buildVm(
            skin = AppSkin.LIULI,
            mode = AppearanceMode.DARK,
            appSettings = AppSettings(worldSystemEnabled = true),
            backupConfig = AutoBackupConfig(enabled = true, lastBackupAt = 123_456L),
        )
        val initial = vm.snapshot.value
        assertFalse("未订阅发射前 loaded 须为 false（防闪琥珀未配置）", initial.loaded)
        assertNull(initial.activeConfigLabel)
        assertEquals(AppSkin.LIULI, initial.appSkin)
        assertEquals(AppearanceMode.DARK, initial.appearanceMode)
        assertTrue(initial.worldSystemEnabled)
        assertTrue(initial.autoBackupEnabled)
        assertEquals(123_456L, initial.lastBackupAt)

        withSubscription(vm) {
            assertTrue("Room/DataStore 首次发射后 loaded 须翻 true", vm.snapshot.value.loaded)
        }
    }
}
