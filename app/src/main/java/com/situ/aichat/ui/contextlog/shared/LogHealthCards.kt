package com.situ.aichat.ui.contextlog.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.contextlog.model.AiServiceHealth
import com.situ.aichat.ui.contextlog.model.DeepMemoryHealth
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.contextlog.model.LogHealthGrade
import com.situ.aichat.ui.contextlog.model.LogHealthState
import com.situ.aichat.ui.contextlog.model.LogStorageHealth
import com.situ.aichat.ui.contextlog.model.PhoneSurvivalHealth
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.settings.dotColorFor
import com.situ.aichat.work.BackgroundReliability

private val PillShape = RoundedCornerShape(999.dp)
private val BannerShape = RoundedCornerShape(16.dp)

/** 体检 1：总体健康横幅卡。 */
@Composable
fun LogHealthOverallBanner(health: LogHealthState, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val (bg, fg, titleRes) = when (health.overallGrade) {
        LogHealthGrade.GOOD -> Triple(colors.status.successContainer, colors.status.onSuccess, R.string.slog_health_overall_good)
        LogHealthGrade.ATTENTION -> Triple(colors.status.warningContainer, colors.status.onWarning, R.string.slog_health_overall_attention)
        LogHealthGrade.ACTION_NEEDED -> Triple(colors.status.errorContainer, colors.status.onError, R.string.slog_health_overall_action)
    }
    Row(
        modifier = modifier.fillMaxWidth().clip(BannerShape).background(bg).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(fg))
        Spacer(Modifier.width(AppSpacing.m))
        Text(stringResource(titleRes), style = AppTypography.bodyEmphasis, color = fg, modifier = Modifier.weight(1f))
        health.aiService.successRatePercent24h?.let { rate ->
            Spacer(Modifier.width(AppSpacing.s))
            Text(stringResource(R.string.logv2_health_smooth_24h, rate), style = AppTypography.captionNumeric.copy(fontWeight = FontWeight(600)), color = fg)
        }
    }
}

/** 体检 2：手机后台保活卡内芯（三项行检 + 一键修复钮 + 可展开专业排班明细）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogHealthPhoneSurvivalContent(phone: PhoneSurvivalHealth, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    var proExpanded by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_health_bg_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        HealthCheckRow(
            if (phone.isBatteryExempt) colors.status.onSuccess else colors.status.onWarning,
            stringResource(if (phone.isBatteryExempt) R.string.slog_health_bg_battery_ok else R.string.slog_health_bg_battery_warn),
        )
        if (!phone.isBatteryExempt) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                HealthInlineButton(stringResource(R.string.slog_health_bg_btn_battery)) { haptics.light(); BackgroundReliability.requestIgnoreBatteryOptimizations(context) }
                HealthInlineButton(stringResource(R.string.slog_health_bg_btn_autostart)) { haptics.selection(); BackgroundReliability.openAutoStartSettings(context) }
            }
        }
        HealthCheckRow(
            if (phone.notificationsGranted) colors.status.onSuccess else colors.status.onWarning,
            stringResource(if (phone.notificationsGranted) R.string.slog_health_bg_notif_ok else R.string.slog_health_bg_notif_warn),
        )
        if (!phone.notificationsGranted) {
            HealthInlineButton(stringResource(R.string.slog_health_bg_btn_notif)) { haptics.light(); BackgroundReliability.openAppDetailsSettings(context) }
        }
        val schedWarn = phone.stoppedWorkerCount > 0 || phone.bgSnapshot.failedToInspect
        val schedText = when {
            phone.bgSnapshot.failedToInspect && phone.stoppedWorkerCount == 0 && phone.pendingJobCount == 0 ->
                stringResource(R.string.logv2_health_bg_sched_inspect_failed)
            phone.stoppedWorkerCount == 0 && phone.pendingJobCount == 0 ->
                stringResource(R.string.slog_health_bg_sched_ok)
            else -> stringResource(R.string.slog_health_bg_sched_warn, phone.pendingJobCount, phone.stoppedWorkerCount)
        }
        HealthCheckRow(if (schedWarn) colors.status.onWarning else colors.status.onSuccess, schedText)
        val expandLabel = stringResource(if (proExpanded) R.string.slog_health_bg_pro_collapse else R.string.slog_health_bg_pro_expand)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = expandLabel) { haptics.selection(); proExpanded = !proExpanded },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(if (proExpanded) "$expandLabel ▴" else "$expandLabel ▾", style = AppTypography.caption.copy(fontWeight = FontWeight(600)), color = colors.accent.text)
        }
        AnimatedVisibility(
            visible = proExpanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically(AppMotion.gentleSpring()),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically(AppMotion.gentleSpring()),
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.surface.sunken).padding(AppSpacing.m),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            ) {
                val snap = phone.bgSnapshot
                if (snap.pendingJobs.isEmpty() && snap.stoppedWorkers.isEmpty()) {
                    Text(stringResource(R.string.logv2_health_bg_pro_empty), style = AppTypography.caption, color = colors.text.secondary)
                } else {
                    snap.pendingJobs.forEach { Text(stringResource(R.string.logv2_health_bg_job_item, it.jobId, it.reasonLabel), style = AppTypography.caption, color = colors.text.secondary) }
                    snap.stoppedWorkers.forEach { Text(stringResource(R.string.logv2_health_bg_worker_item, it.workerName, it.stateName, it.stopReasonLabel, it.runAttemptCount), style = AppTypography.caption, color = colors.status.onWarning) }
                }
            }
        }
    }
}

/** 体检 3：深层记忆引擎卡内芯（严格被动只读 `LoadState`，复用 `dotColorFor`）。 */
@Composable
fun LogHealthDeepMemoryContent(memory: DeepMemoryHealth, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val descRes = when (memory.loadState) {
        TextEmbedder.LoadState.LOADED -> R.string.slog_health_mem_loaded
        TextEmbedder.LoadState.NOT_ATTEMPTED -> R.string.slog_health_mem_idle
        TextEmbedder.LoadState.FAILED -> R.string.slog_health_mem_failed
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_health_mem_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColorFor(memory.loadState, colors)))
            Text(stringResource(descRes), style = AppTypography.secondary, color = colors.text.secondary)
        }
    }
}

/** 体检 4：AI 服务与省流卡内芯 + 双 48dp 快捷入口。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogHealthAiServiceContent(ai: AiServiceHealth, onOpenApiSettings: () -> Unit, onOpenSaver: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_health_ai_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        Text(
            ai.activeConfigLabel ?: stringResource(R.string.slog_health_ai_no_config),
            style = AppTypography.secondary.copy(fontWeight = FontWeight(560)),
            color = if (ai.activeConfigLabel == null) colors.status.onWarning else colors.text.primary,
        )
        if (ai.calls24h > 0 && ai.successRatePercent24h != null) {
            Text(stringResource(R.string.logv2_health_ai_calls_24h, ai.calls24h, ai.successRatePercent24h), style = AppTypography.caption, color = colors.text.secondary)
        }
        ai.avgLatencyMillis24h?.let { Text(stringResource(R.string.logv2_health_ai_latency, LogFormat.seconds(it)), style = AppTypography.caption, color = colors.text.secondary) }
        val cacheText = if (ai.cacheSaverEnabled) {
            stringResource(R.string.logv2_health_ai_cache_on, ai.chatCacheRatePercent24h?.let { "$it%" } ?: stringResource(R.string.clog_rate_none))
        } else {
            stringResource(R.string.logv2_health_ai_cache_off)
        }
        Text(cacheText, style = AppTypography.caption, color = colors.text.secondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            HealthInlineButton(stringResource(R.string.slog_health_ai_btn_config), onOpenApiSettings)
            HealthInlineButton(stringResource(R.string.slog_health_ai_btn_saver), onOpenSaver)
        }
    }
}

/** 体检 5：日志存储卡内芯 + 底部性能自采低调单行入口。 */
@Composable
fun LogHealthStorageContent(
    storage: LogStorageHealth,
    onSetDetailEnabled: (Boolean) -> Unit,
    onOpenManageSheet: () -> Unit,
    modifier: Modifier = Modifier,
    switchSlot: @Composable (checked: Boolean, onCheckedChange: (Boolean) -> Unit) -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.logv2_health_storage_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.slog_manage_detail_title), style = AppTypography.secondary, color = colors.text.primary)
                Text(stringResource(R.string.slog_manage_stored_info, storage.currentStoredCount), style = AppTypography.caption, color = colors.text.secondary)
            }
            Spacer(Modifier.width(AppSpacing.s))
            switchSlot(storage.detailEnabled, onSetDetailEnabled)
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.surface.stroke)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onOpenManageSheet), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.logv2_health_storage_manage), style = AppTypography.label, color = colors.accent.text, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = colors.accent.text, modifier = Modifier.size(18.dp))
        }
    }
}

/** 体检页底部低调二级入口：直达性能自采诊断 `perfCollect`。 */
@Composable
fun LogHealthPerfEntryRow(onOpenPerfCollect: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val label = stringResource(R.string.slog_health_perf_entry)
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onOpenPerfCollect).padding(horizontal = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppSettingsIcons.SpeedGauge, contentDescription = null, tint = colors.text.secondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(AppSpacing.s))
        Text(label, style = AppTypography.secondary, color = colors.text.secondary, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = colors.text.tertiary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun HealthCheckRow(dotColor: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Text(text, style = AppTypography.secondary, color = AppTheme.colors.text.primary)
    }
}

@Composable
private fun HealthInlineButton(label: String, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.clip(PillShape).background(colors.accent.container).padding(horizontal = 12.dp, vertical = 7.dp)) {
            Text(label, style = AppTypography.caption.copy(fontWeight = FontWeight(600)), color = colors.accent.onContainer)
        }
    }
}
