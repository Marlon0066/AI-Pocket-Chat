package com.situ.aichat.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.worldbook.WorldBookRepository
import com.situ.aichat.diagnostics.FailureRateAudit
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.ui.settings.hub.SettingsHubSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 设置主页 + 高级页只读快照 VM（卷二：补齐记忆预设、线下氛围、日常陪伴开启数、合算动态圈子通知计数与近 24h 异常回显）。
 */
@HiltViewModel
class SettingsOverviewViewModel @Inject constructor(
    apiConfigRepository: ApiConfigRepository,
    settingsPreferences: SettingsPreferences,
    settingsRepository: SettingsRepository,
    ttsRepository: TtsConfigurationRepository,
    worldBookRepository: WorldBookRepository,
    embedder: TextEmbedder,
    logDao: LogDao,
) : ViewModel() {

    /** 深层记忆（向量嵌入器）加载状态回显（被动读，不触发 23MB 模型懒加载）。 */
    val embedderLoadState: StateFlow<TextEmbedder.LoadState> = embedder.loadState

    private val recentFailures24h: Flow<Int> =
        logDao.recentFailureCountSince(System.currentTimeMillis() - FailureRateAudit.WINDOW_MILLIS)

    private val corePart = combine(
        apiConfigRepository.observeActive().map { cfg ->
            cfg?.modelName?.trim()?.ifBlank { cfg.providerName }
        },
        settingsPreferences.appSkin,
        settingsPreferences.appearanceMode,
        ttsRepository.configuration.map { it.providerType.displayName },
        worldBookRepository.observeAllBooks().map { books -> books.count { it.enabled } },
    ) { activeLabel, skin, mode, ttsName, enabledBooks ->
        CorePart(
            activeConfigLabel = activeLabel,
            appSkin = skin,
            appearanceMode = mode,
            ttsProviderName = ttsName,
            enabledWorldBookCount = enabledBooks,
        )
    }

    val snapshot: StateFlow<SettingsHubSnapshot> = combine(
        corePart,
        settingsRepository.appSettings,
        settingsRepository.autoBackupConfig,
        recentFailures24h,
    ) { core, s, backup, failures24h ->
        val activeNotifCategories = listOf(
            s.notificationsEnabled,
            s.worldSystemEnabled && s.notificationsEnabled && s.worldNotificationTier != AppSettings.WORLD_NOTIFICATION_SILENT,
            s.economyNotificationTier != EconomyNotificationTier.OFF.raw,
            s.milestoneNotificationEnabled,
            s.momentNewPostNotificationEnabled || s.notifMomentInteractionEnabled,
            s.notifStoryFinishedEnabled,
            s.notifMeetingReminderEnabled,
            s.notifRedPacketExpiringEnabled,
        ).count { it }
        val companionActiveCount = listOf(
            s.growthSystemEnabled,
            s.scheduleSystemEnabled,
            s.petSystemEnabled,
            s.currencySystemEnabled,
            s.calendarIntegrationEnabled,
            s.worldSystemEnabled,
        ).count { it }
        SettingsHubSnapshot(
            activeConfigLabel = core.activeConfigLabel,
            appSkin = core.appSkin,
            appearanceMode = core.appearanceMode,
            replySegmentRange = s.sanitizedReplySegmentRange,
            stickersEnabled = s.characterCanSendStickersEnabled,
            ttsProviderName = core.ttsProviderName,
            offlineAtmosphere = OfflineAtmospherePreset.fromSettings(s),
            memoryPreset = MemoryPreset.detectOrNull(s),
            enabledWorldBookCount = core.enabledWorldBookCount,
            companionActiveCount = companionActiveCount,
            worldSystemEnabled = s.worldSystemEnabled,
            worldVividnessTier = s.worldVividnessTier,
            diaryAutoEnabled = s.diaryAutoGenerateEnabled,
            diaryAutoTime = s.diaryAutoGenerateTime,
            momentAutoPostFrequency = s.momentAutoPostFrequency,
            storyTemperature = s.sanitizedStoryCreationTemperature,
            notificationsEnabled = s.notificationsEnabled,
            activeNotifCategoryCount = activeNotifCategories.takeIf { it > 0 },
            autoBackupEnabled = backup.enabled,
            lastBackupAt = backup.lastBackupAt,
            recentFailures24h = failures24h,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsHubSnapshot())

    private data class CorePart(
        val activeConfigLabel: String?,
        val appSkin: AppSkin,
        val appearanceMode: AppearanceMode,
        val ttsProviderName: String,
        val enabledWorldBookCount: Int,
    )
}
