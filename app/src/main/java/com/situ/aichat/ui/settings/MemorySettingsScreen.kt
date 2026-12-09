package com.situ.aichat.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.SettingsInfoNote
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.SettingsSliderRow
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface
import kotlin.math.roundToInt

/**
 * 记忆参数段（暖陶·卷二 §4.3）：
 * 顶部三档通俗预设卡（轻快省流 / 均衡推荐 / 超长深情）+ 下方默认收起的「展开底层参数微调」抽屉
 * （内含 7 枚滑杆与 `MemoryTriggerPreview` 活例子）；已退役冷却滑杆与渐进压缩开关，后台黄金值自动守护。
 */
@Composable
fun MemorySettingsSections(viewModel: MemorySettingsViewModel = hiltViewModel()) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val chatSupportsFullTools by viewModel.chatSupportsFullTools.collectAsStateWithLifecycle()
    MemorySettingsContent(
        s = s,
        onApplyPreset = viewModel::applyPreset,
        onSetShortTermLength = viewModel::setShortTermMemoryLength,
        onSetAutoSummarizeInterval = viewModel::setAutoSummarizeInterval,
        onSetSummaryMaxLength = viewModel::setMemorySummaryMaxLength,
        onSetStructuredInterval = viewModel::setStructuredMemoryInterval,
        onSetVectorThreshold = viewModel::setVectorSearchThreshold,
        onSetMeetingMemoryInjectCount = viewModel::setMeetingMemoryInjectCount,
        onSetMeetingMemoryMaxLength = viewModel::setMeetingMemoryMaxLength,
        chatSupportsFullTools = chatSupportsFullTools,
        onSetAgentHistoryRecallEnabled = viewModel::setAgentHistoryRecallEnabled,
    )
}

@Composable
internal fun MemorySettingsContent(
    s: AppSettings,
    onApplyPreset: (MemoryPreset) -> Unit,
    onSetShortTermLength: (Int) -> Unit,
    onSetAutoSummarizeInterval: (Int) -> Unit,
    onSetSummaryMaxLength: (Int) -> Unit,
    onSetStructuredInterval: (Int) -> Unit,
    onSetVectorThreshold: (Int) -> Unit,
    onSetMeetingMemoryInjectCount: (Int) -> Unit,
    onSetMeetingMemoryMaxLength: (Int) -> Unit,
    chatSupportsFullTools: Boolean = false,
    onSetAgentHistoryRecallEnabled: (Boolean) -> Unit = {},
) {
    val activePreset = MemoryPreset.detectOrNull(s)
    var drawerExpanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val colors = AppTheme.colors

    Column {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MemoryPreset.entries.forEach { preset ->
                WarmMemoryPresetCard(
                    preset = preset,
                    selected = activePreset == preset,
                    onSelect = {
                        haptics.light()
                        onApplyPreset(preset)
                    },
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .appCardSurface(),
        ) {
            SettingsSwitchRow(
                title = stringResource(R.string.mem_agent_recall_title),
                checked = s.agentHistoryRecallEnabled,
                onCheckedChange = onSetAgentHistoryRecallEnabled,
                subtitle = stringResource(R.string.mem_agent_recall_subtitle),
            )
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (chatSupportsFullTools) {
                    Icon(
                        imageVector = AppActionIcons.Check,
                        contentDescription = null,
                        tint = colors.status.onSuccess,
                        modifier = Modifier.size(14.dp).padding(top = 2.dp),
                    )
                    Text(
                        text = stringResource(R.string.mem_agent_recall_model_ok),
                        style = AppTypography.caption,
                        color = colors.status.onSuccess,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.mem_agent_recall_model_warn),
                        style = AppTypography.caption,
                        color = colors.status.onWarning,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .appCardSurface()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button) {
                    haptics.selection()
                    drawerExpanded = !drawerExpanded
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(
                    if (activePreset == null) R.string.mem_advanced_drawer_title_custom
                    else R.string.mem_advanced_drawer_title,
                ),
                style = AppTypography.settingsRowTitle,
                color = colors.text.primary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (drawerExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown,
                contentDescription = null,
                tint = colors.accent.text,
                modifier = Modifier.size(18.dp),
            )
        }

        val drawerBody = @Composable {
            WarmMemoryFineTuneSliders(
                s = s,
                onSetShortTermLength = onSetShortTermLength,
                onSetAutoSummarizeInterval = onSetAutoSummarizeInterval,
                onSetSummaryMaxLength = onSetSummaryMaxLength,
                onSetStructuredInterval = onSetStructuredInterval,
                onSetVectorThreshold = onSetVectorThreshold,
                onSetMeetingMemoryInjectCount = onSetMeetingMemoryInjectCount,
                onSetMeetingMemoryMaxLength = onSetMeetingMemoryMaxLength,
            )
        }
        if (reduceMotion) {
            if (drawerExpanded) drawerBody()
        } else {
            AnimatedVisibility(
                visible = drawerExpanded,
                enter = expandVertically(AppMotion.calmSpring()) + fadeIn(AppMotion.effectMediumSpring()),
                exit = shrinkVertically(AppMotion.calmSpring()) + fadeOut(AppMotion.effectMediumSpring()),
            ) {
                drawerBody()
            }
        }

        Spacer(Modifier.height(8.dp))
        SettingsInfoNote(text = stringResource(R.string.mem_golden_guard_note))
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WarmMemoryPresetCard(
    preset: MemoryPreset,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = AppTheme.colors
    val shape = AppShapes.medium
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .appCardSurface()
            .then(
                if (selected) Modifier.border(2.dp, colors.accent.text, shape)
                else Modifier.border(1.dp, colors.surface.stroke, shape),
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(preset.titleRes()),
                    style = AppTypography.label,
                    color = colors.text.primary,
                )
                if (preset == MemoryPreset.BALANCED) {
                    Text(
                        text = stringResource(R.string.mem_preset_balanced_badge),
                        style = AppTypography.caption,
                        color = colors.accent.onContainer,
                        modifier = Modifier
                            .clip(AppShapes.full)
                            .background(colors.accent.container)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = stringResource(preset.descRes()),
                style = AppTypography.settingsRowSubtitle,
                color = colors.text.secondary,
            )
        }
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (selected) Modifier.background(colors.accent.text)
                    else Modifier.border(1.5.dp, colors.surface.stroke, CircleShape),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = AppActionIcons.Check,
                    contentDescription = null,
                    tint = colors.accent.onPrimary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun WarmMemoryFineTuneSliders(
    s: AppSettings,
    onSetShortTermLength: (Int) -> Unit,
    onSetAutoSummarizeInterval: (Int) -> Unit,
    onSetSummaryMaxLength: (Int) -> Unit,
    onSetStructuredInterval: (Int) -> Unit,
    onSetVectorThreshold: (Int) -> Unit,
    onSetMeetingMemoryInjectCount: (Int) -> Unit,
    onSetMeetingMemoryMaxLength: (Int) -> Unit,
) {
    val rounds = stringResource(R.string.mem_unit_rounds)
    val chars = stringResource(R.string.mem_unit_chars)
    val off = stringResource(R.string.mem_value_off)

    Column {
        SettingsSection(
            title = stringResource(R.string.mem_section_short_title),
            footer = stringResource(R.string.mem_section_short_footer),
        ) {
            SettingsSliderRow(
                label = stringResource(R.string.mem_short_rounds),
                valueLabel = "${s.shortTermMemoryLength} $rounds",
                value = s.shortTermMemoryLength.toFloat(),
                valueRange = 1f..100f,
                steps = 98,
                onManualInput = onSetShortTermLength,
                onValueChange = { onSetShortTermLength(it.roundToInt()) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.mem_section_long_title),
            footer = stringResource(R.string.mem_section_long_footer),
        ) {
            val triggerUpper = maxOf(s.shortTermMemoryLength, s.autoSummarizeInterval, 1)
            val preview = MemoryTriggerPreview.from(
                window = s.shortTermMemoryLength,
                interval = s.autoSummarizeInterval,
                cooldownMinutes = s.memorySummaryCooldownMinutes,
            )
            SettingsSliderRow(
                label = stringResource(R.string.mem_long_trigger),
                valueLabel = if (s.autoSummarizeInterval == 0) off else "${s.autoSummarizeInterval} $rounds",
                value = s.autoSummarizeInterval.toFloat(),
                valueRange = 0f..triggerUpper.toFloat(),
                steps = (triggerUpper - 1).coerceAtLeast(0),
                infoMessage = stringResource(R.string.mem_long_trigger_info),
                onManualInput = onSetAutoSummarizeInterval,
                subtitle = when (preview) {
                    MemoryTriggerPreview.Off -> stringResource(R.string.mem_long_live_off)
                    is MemoryTriggerPreview.OverWindow -> stringResource(R.string.mem_long_over_window, preview.window)
                    is MemoryTriggerPreview.Normal -> if (preview.cooldownMinutes > 0) {
                        stringResource(R.string.mem_long_live_example, preview.firstRound, preview.interval, preview.cooldownMinutes)
                    } else {
                        stringResource(R.string.mem_long_live_example_nowait, preview.firstRound, preview.interval)
                    }
                },
                subtitleIsWarning = preview is MemoryTriggerPreview.OverWindow,
                onValueChange = { onSetAutoSummarizeInterval(it.roundToInt()) },
            )
            SettingsSliderRow(
                label = stringResource(R.string.mem_long_max),
                valueLabel = "${s.memorySummaryMaxLength} $chars",
                value = s.memorySummaryMaxLength.toFloat(),
                valueRange = 200f..8000f,
                steps = 77,
                onManualInput = onSetSummaryMaxLength,
                onValueChange = { onSetSummaryMaxLength((it / 100f).roundToInt() * 100) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.mem_section_structured_title),
            footer = stringResource(R.string.mem_section_structured_footer),
        ) {
            SettingsSliderRow(
                label = stringResource(R.string.mem_structured_trigger),
                valueLabel = if (s.structuredMemoryInterval == 0) off else "${s.structuredMemoryInterval} $rounds",
                value = s.structuredMemoryInterval.toFloat(),
                valueRange = 0f..100f,
                steps = 99,
                onManualInput = onSetStructuredInterval,
                onValueChange = { onSetStructuredInterval(it.roundToInt()) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.mem_section_vector_title),
            footer = stringResource(R.string.mem_section_vector_footer),
        ) {
            SettingsSliderRow(
                label = stringResource(R.string.mem_vector_threshold),
                valueLabel = if (s.vectorSearchThreshold == 0) off else "${s.vectorSearchThreshold}%",
                value = s.vectorSearchThreshold.toFloat(),
                valueRange = 0f..100f,
                steps = 19,
                onManualInput = onSetVectorThreshold,
                onValueChange = { onSetVectorThreshold((it / 5f).roundToInt() * 5) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.mem_section_meeting_title),
            footer = stringResource(R.string.mem_section_meeting_footer),
        ) {
            SettingsSliderRow(
                label = stringResource(R.string.mem_meeting_inject_count),
                valueLabel = stringResource(R.string.mem_meeting_inject_value, s.meetingMemoryInjectCount),
                value = s.meetingMemoryInjectCount.toFloat(),
                valueRange = 1f..10f,
                steps = 8,
                onValueChange = { onSetMeetingMemoryInjectCount(it.roundToInt()) },
            )
            SettingsSliderRow(
                label = stringResource(R.string.mem_meeting_max_length),
                valueLabel = "${s.meetingMemoryMaxLength} $chars",
                value = s.meetingMemoryMaxLength.toFloat(),
                valueRange = 200f..3000f,
                steps = 27,
                infoMessage = stringResource(R.string.mem_meeting_info),
                onManualInput = onSetMeetingMemoryMaxLength,
                onValueChange = { onSetMeetingMemoryMaxLength((it / 100f).roundToInt() * 100) },
            )
        }
    }
}

internal fun MemoryPreset.titleRes(): Int = when (this) {
    MemoryPreset.LITE -> R.string.mem_preset_lite_title
    MemoryPreset.BALANCED -> R.string.mem_preset_balanced_title
    MemoryPreset.DEEP -> R.string.mem_preset_deep_title
}

internal fun MemoryPreset.descRes(): Int = when (this) {
    MemoryPreset.LITE -> R.string.mem_preset_lite_desc
    MemoryPreset.BALANCED -> R.string.mem_preset_balanced_desc
    MemoryPreset.DEEP -> R.string.mem_preset_deep_desc
}
