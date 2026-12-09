package com.situ.aichat.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.worldbook.WorldBookRepository
import com.situ.aichat.diagnostics.FailureRateAudit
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
        SettingsHubSnapshot.fromSettings(
            settings = s,
            backup = backup,
            activeConfigLabel = core.activeConfigLabel,
            appSkin = core.appSkin,
            appearanceMode = core.appearanceMode,
            ttsProviderName = core.ttsProviderName,
            enabledWorldBookCount = core.enabledWorldBookCount,
            recentFailures24h = failures24h,
            loaded = true,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SettingsHubSnapshot.initialFrom(
            settings = settingsRepository.currentSettings,
            appSkin = settingsPreferences.currentAppSkin,
            appearanceMode = settingsPreferences.currentAppearanceMode,
            backup = settingsRepository.currentAutoBackupConfig,
        ),
    )

    private data class CorePart(
        val activeConfigLabel: String?,
        val appSkin: AppSkin,
        val appearanceMode: AppearanceMode,
        val ttsProviderName: String,
        val enabledWorldBookCount: Int,
    )
}
