package com.situ.aichat.ui.liuli.settings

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
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliInfoNote
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliSliderRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.settings.MemoryPreset
import com.situ.aichat.ui.settings.MemoryTriggerPreview
import com.situ.aichat.ui.settings.descRes
import com.situ.aichat.ui.settings.titleRes
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlin.math.roundToInt

/** 记忆参数段的写口（与暖陶 `MemorySettingsViewModel` 一一对应）。 */
@Immutable
data class LiuliMemoryCallbacks(
    val onApplyPreset: (MemoryPreset) -> Unit = {},
    val onSetShortTermLength: (Int) -> Unit,
    val onSetAutoSummarizeInterval: (Int) -> Unit,
    val onSetCooldownMinutes: (Int) -> Unit = {},
    val onSetSummaryMaxLength: (Int) -> Unit,
    val onSetProgressive: (Boolean) -> Unit = {},
    val onSetStructuredInterval: (Int) -> Unit,
    val onSetVectorThreshold: (Int) -> Unit,
    val onSetMeetingMemoryInjectCount: (Int) -> Unit = {},
    val onSetMeetingMemoryMaxLength: (Int) -> Unit = {},
    val onSetAgentHistoryRecallEnabled: (Boolean) -> Unit = {},
)

@Composable
internal fun ColumnScope.liuliMemoryParamGroups(
    s: AppSettings,
    callbacks: LiuliMemoryCallbacks,
    chatSupportsFullTools: Boolean = false,
) {
    val activePreset = MemoryPreset.detectOrNull(s)
    var drawerExpanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MemoryPreset.entries.forEach { preset ->
            LiuliMemoryPresetCard(
                preset = preset,
                selected = activePreset == preset,
                onSelect = {
                    haptics.light()
                    callbacks.onApplyPreset(preset)
                },
            )
        }
    }

    LiuliGroup(modifier = Modifier.padding(bottom = LiuliPageGeometry.groupGap)) {
        LiuliToggleRow(
            title = stringResource(R.string.mem_agent_recall_title),
            subtitle = stringResource(R.string.mem_agent_recall_subtitle),
            checked = s.agentHistoryRecallEnabled,
            onCheckedChange = callbacks.onSetAgentHistoryRecallEnabled,
            divider = false,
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
            .padding(bottom = LiuliPageGeometry.groupGap)
            .liuliCardMaterial(LiuliShapes.group, dark)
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
            style = AppTypography.body.copy(fontSize = 15.sp, fontWeight = FontWeight.W500),
            color = colors.text.primary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (drawerExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown,
            contentDescription = null,
            tint = colors.accent.text,
            modifier = Modifier.size(16.dp),
        )
    }

    val drawerBody = @Composable {
        LiuliMemoryFineTuneSliders(s = s, callbacks = callbacks)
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

    Spacer(Modifier.height(4.dp))
    LiuliInfoNote(text = stringResource(R.string.mem_golden_guard_note))
}

@Composable
private fun LiuliMemoryPresetCard(
    preset: MemoryPreset,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    val shape = LiuliShapes.group
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .liuliCardMaterial(shape, dark)
            .then(
                if (selected) Modifier.border(1.5.dp, colors.accent.primary, shape)
                else Modifier.border(1.dp, LiuliMaterials.cardRim(dark), shape),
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
                    style = AppTypography.body.copy(fontSize = 15.sp, fontWeight = FontWeight.W600),
                    color = colors.text.primary,
                )
                if (preset == MemoryPreset.BALANCED) {
                    Text(
                        text = stringResource(R.string.mem_preset_balanced_badge),
                        style = AppTypography.caption,
                        color = colors.accent.onContainer,
                        modifier = Modifier
                            .clip(LiuliShapes.pill)
                            .background(colors.accent.container)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = stringResource(preset.descRes()),
                style = AppTypography.secondary.copy(fontSize = 13.sp),
                color = colors.text.secondary,
            )
        }
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.background(
                            Brush.linearGradient(listOf(colors.bubble.userStart, colors.bubble.userEnd)),
                        )
                    } else {
                        Modifier.border(1.5.dp, LiuliMaterials.cardRim(dark), CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = AppActionIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun LiuliMemoryFineTuneSliders(s: AppSettings, callbacks: LiuliMemoryCallbacks) {
    val rounds = stringResource(R.string.mem_unit_rounds)
    val chars = stringResource(R.string.mem_unit_chars)
    val off = stringResource(R.string.mem_value_off)

    Column(Modifier.fillMaxWidth()) {
        LiuliGroup(
            header = stringResource(R.string.mem_section_short_title),
            footer = stringResource(R.string.mem_section_short_footer),
        ) {
            LiuliSliderRow(
                title = stringResource(R.string.mem_short_rounds),
                valueLabel = "${s.shortTermMemoryLength} $rounds",
                value = s.shortTermMemoryLength.toFloat(),
                valueRange = 1f..100f,
                steps = 98,
                divider = false,
                onManualInput = callbacks.onSetShortTermLength,
                onValueChange = { callbacks.onSetShortTermLength(it.roundToInt()) },
            )
        }

        LiuliGroup(
            header = stringResource(R.string.mem_section_long_title),
            footer = stringResource(R.string.mem_section_long_footer),
        ) {
            val triggerUpper = maxOf(s.shortTermMemoryLength, s.autoSummarizeInterval, 1)
            val preview = MemoryTriggerPreview.from(
                window = s.shortTermMemoryLength,
                interval = s.autoSummarizeInterval,
                cooldownMinutes = s.memorySummaryCooldownMinutes,
            )
            LiuliSliderRow(
                title = stringResource(R.string.mem_long_trigger),
                valueLabel = if (s.autoSummarizeInterval == 0) off else "${s.autoSummarizeInterval} $rounds",
                value = s.autoSummarizeInterval.toFloat(),
                valueRange = 0f..triggerUpper.toFloat(),
                steps = (triggerUpper - 1).coerceAtLeast(0),
                divider = false,
                info = stringResource(R.string.mem_long_trigger_info),
                onManualInput = callbacks.onSetAutoSummarizeInterval,
                example = when (preview) {
                    MemoryTriggerPreview.Off -> stringResource(R.string.mem_long_live_off)
                    is MemoryTriggerPreview.OverWindow -> stringResource(R.string.mem_long_over_window, preview.window)
                    is MemoryTriggerPreview.Normal -> if (preview.cooldownMinutes > 0) {
                        stringResource(R.string.mem_long_live_example, preview.firstRound, preview.interval, preview.cooldownMinutes)
                    } else {
                        stringResource(R.string.mem_long_live_example_nowait, preview.firstRound, preview.interval)
                    }
                },
                exampleIsWarning = preview is MemoryTriggerPreview.OverWindow,
                onValueChange = { callbacks.onSetAutoSummarizeInterval(it.roundToInt()) },
            )
            LiuliSliderRow(
                title = stringResource(R.string.mem_long_max),
                valueLabel = "${s.memorySummaryMaxLength} $chars",
                value = s.memorySummaryMaxLength.toFloat(),
                valueRange = 200f..8000f,
                steps = 77,
                onManualInput = callbacks.onSetSummaryMaxLength,
                onValueChange = { callbacks.onSetSummaryMaxLength((it / 100f).roundToInt() * 100) },
            )
        }

        LiuliGroup(
            header = stringResource(R.string.mem_section_structured_title),
            footer = stringResource(R.string.mem_section_structured_footer),
        ) {
            LiuliSliderRow(
                title = stringResource(R.string.mem_structured_trigger),
                valueLabel = if (s.structuredMemoryInterval == 0) off else "${s.structuredMemoryInterval} $rounds",
                value = s.structuredMemoryInterval.toFloat(),
                valueRange = 0f..100f,
                steps = 99,
                divider = false,
                onManualInput = callbacks.onSetStructuredInterval,
                onValueChange = { callbacks.onSetStructuredInterval(it.roundToInt()) },
            )
        }

        LiuliGroup(
            header = stringResource(R.string.mem_section_vector_title),
            footer = stringResource(R.string.mem_section_vector_footer),
        ) {
            LiuliSliderRow(
                title = stringResource(R.string.mem_vector_threshold),
                valueLabel = if (s.vectorSearchThreshold == 0) off else "${s.vectorSearchThreshold}%",
                value = s.vectorSearchThreshold.toFloat(),
                valueRange = 0f..100f,
                steps = 19,
                divider = false,
                onManualInput = callbacks.onSetVectorThreshold,
                onValueChange = { callbacks.onSetVectorThreshold((it / 5f).roundToInt() * 5) },
            )
        }

        LiuliGroup(
            header = stringResource(R.string.mem_section_meeting_title),
            footer = stringResource(R.string.mem_section_meeting_footer),
        ) {
            LiuliSliderRow(
                title = stringResource(R.string.mem_meeting_inject_count),
                valueLabel = stringResource(R.string.mem_meeting_inject_value, s.meetingMemoryInjectCount),
                value = s.meetingMemoryInjectCount.toFloat(),
                valueRange = 1f..10f,
                steps = 8,
                divider = false,
                onValueChange = { callbacks.onSetMeetingMemoryInjectCount(it.roundToInt()) },
            )
            LiuliSliderRow(
                title = stringResource(R.string.mem_meeting_max_length),
                valueLabel = "${s.meetingMemoryMaxLength} $chars",
                value = s.meetingMemoryMaxLength.toFloat(),
                valueRange = 200f..3000f,
                steps = 27,
                info = stringResource(R.string.mem_meeting_info),
                onManualInput = callbacks.onSetMeetingMemoryMaxLength,
                onValueChange = { callbacks.onSetMeetingMemoryMaxLength((it / 100f).roundToInt() * 100) },
            )
        }
    }
}
