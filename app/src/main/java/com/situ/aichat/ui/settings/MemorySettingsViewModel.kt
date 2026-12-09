package com.situ.aichat.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.entity.effectiveToolCallingEnabled
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.data.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 记忆设置（P12.1 + 卷三轻量 Agent 开关）：短期记忆 / 长期记忆 / 结构化记忆 / 向量检索阈值 / 主动翻看历史与照片。
 */
@HiltViewModel
class MemorySettingsViewModel private constructor(
    apiConfigRepo: ApiConfigRepository?,
    functionRouter: ApiFunctionRouter?,
    private val settings: SettingsRepository,
) : ViewModel() {

    @Inject
    constructor(settings: SettingsRepository, apiConfigRepo: ApiConfigRepository, functionRouter: ApiFunctionRouter) :
        this(apiConfigRepo, functionRouter, settings)

    internal constructor(settings: SettingsRepository) : this(null, null, settings)

    val state: StateFlow<AppSettings> = settings.appSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    /** 当前 CHAT 生效模型是否支持完整工具调用（与 `ChatImageFacade` 同源监听）。 */
    val chatSupportsFullTools: StateFlow<Boolean> = if (apiConfigRepo != null && functionRouter != null) {
        combine(
            functionRouter.assignments,
            apiConfigRepo.observeAll(),
            apiConfigRepo.observeActive(),
        ) { assignments, all, active ->
            val assignedUuid = assignments[ApiFunction.CHAT]
            val entity = assignedUuid?.let { id -> all.firstOrNull { it.uuid == id } } ?: active
            entity?.effectiveToolCallingEnabled() == true
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    } else {
        MutableStateFlow(false)
    }

    fun applyPreset(preset: MemoryPreset) = launch {
        settings.applyMemoryPreset(
            preset.shortTermLength, preset.autoSummarizeInterval, preset.summaryMaxLength,
            preset.structuredInterval, preset.meetingInjectCount, preset.meetingMaxLength, preset.vectorThreshold,
        )
    }

    fun setShortTermMemoryLength(rounds: Int) = launch { settings.setShortTermMemoryLength(rounds) }
    fun setAutoSummarizeInterval(rounds: Int) = launch { settings.setAutoSummarizeInterval(rounds) }
    fun setMemorySummaryMaxLength(chars: Int) = launch { settings.setMemorySummaryMaxLength(chars) }
    fun setMemorySummaryCooldownMinutes(minutes: Int) = launch { settings.setMemorySummaryCooldownMinutes(minutes) }
    fun setProgressiveCompressionEnabled(enabled: Boolean) = launch { settings.setProgressiveCompressionEnabled(enabled) }
    fun setStructuredMemoryInterval(rounds: Int) = launch { settings.setStructuredMemoryInterval(rounds) }
    fun setVectorSearchThreshold(percent: Int) = launch { settings.setVectorSearchThreshold(percent) }
    fun setMeetingMemoryInjectCount(count: Int) = launch { settings.setMeetingMemoryInjectCount(count) }
    fun setMeetingMemoryMaxLength(chars: Int) = launch { settings.setMeetingMemoryMaxLength(chars) }
    fun setAgentHistoryRecallEnabled(enabled: Boolean) = launch { settings.setAgentHistoryRecallEnabled(enabled) }

    private inline fun launch(crossinline block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
