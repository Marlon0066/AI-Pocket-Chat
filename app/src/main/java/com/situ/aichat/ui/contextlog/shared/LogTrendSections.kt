package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.diagnostics.LogTokenFormat
import com.situ.aichat.ui.components.CharacterAvatar
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.contextlog.model.LogActiveCharacterStat
import com.situ.aichat.ui.contextlog.model.LogCacheGrade
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.contextlog.model.LogRichTrendDay
import com.situ.aichat.ui.contextlog.model.LogRichTrendModelStat
import com.situ.aichat.ui.contextlog.model.LogRichTrendState
import com.situ.aichat.ui.contextlog.model.LogSceneShare
import com.situ.aichat.ui.contextlog.model.TrendRange
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.logMapColors

private val PillShape = RoundedCornerShape(999.dp)
private val CardInnerShape = RoundedCornerShape(12.dp)

/** 趋势 1：7 天 / 30 天切换胶囊 + 自动一句话摘要卡。 */
@Composable
fun LogTrendRangeAndHeadline(range: TrendRange, trend: LogRichTrendState, onSelectRange: (TrendRange) -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            TrendRangePill(stringResource(R.string.slog_trend_range_7d), range == TrendRange.WEEK) { haptics.selection(); onSelectRange(TrendRange.WEEK) }
            TrendRangePill(stringResource(R.string.slog_trend_range_30d), range == TrendRange.MONTH) { haptics.selection(); onSelectRange(TrendRange.MONTH) }
        }
        if (!trend.empty) {
            val headline = if (trend.chatCacheRatePercent != null) {
                stringResource(R.string.slog_trend_headline_cache, range.days, trend.totalCalls, trend.chatCacheRatePercent)
            } else {
                stringResource(R.string.slog_trend_headline, range.days, trend.totalCalls, trend.smoothnessPercent ?: 100)
            }
            Box(Modifier.fillMaxWidth().clip(CardInnerShape).background(colors.accent.container).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(headline, style = AppTypography.secondary.copy(fontWeight = FontWeight(560)), color = colors.accent.onContainer)
            }
        }
    }
}

@Composable
private fun TrendRangePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val bg = if (selected) colors.accent.primary else colors.surface.sunken
    val fg = if (selected) colors.accent.onPrimary else colors.text.secondary
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.clip(PillShape).background(bg).padding(horizontal = 14.dp, vertical = 7.dp)) {
            Text(label, style = AppTypography.caption.copy(fontWeight = FontWeight(600)), color = fg)
        }
    }
}

/** 趋势 2：2×2 KPI 指标网格（零金额换算）。 */
@Composable
fun LogTrendKpiGrid(trend: LogRichTrendState, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val dash = stringResource(R.string.clog_rate_none)
    val callsDelta = trend.callsDeltaPercent?.let { if (it >= 0) "+$it%" else "$it%" }
    val cacheDelta = trend.cacheRateDeltaPoints?.let { if (it >= 0) "+${it}pt" else "${it}pt" }
    val cacheGradeRes = when (trend.cacheGrade) {
        LogCacheGrade.EXCELLENT -> R.string.slog_trend_cache_excellent
        LogCacheGrade.GOOD -> R.string.slog_trend_cache_good
        LogCacheGrade.LOW -> R.string.slog_trend_cache_low
        LogCacheGrade.UNREPORTED -> R.string.slog_trend_cache_none
    }
    val cacheSub = buildString { append(stringResource(cacheGradeRes)); if (cacheDelta != null) append(" · ").append(cacheDelta) }
    val smoothSub = trend.avgLatencyMillis?.let { stringResource(R.string.logv2_health_ai_latency, LogFormat.seconds(it)) } ?: dash
    val volumeSub = stringResource(R.string.logv2_trend_saved_sub, LogTokenFormat.compact(trend.savedTokens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
    val callsColor = when {
        trend.callsDeltaPercent == null -> colors.text.tertiary
        trend.callsDeltaPercent >= 0 -> colors.status.onSuccess
        else -> colors.text.secondary
    }
    val cacheColor = when (trend.cacheGrade) {
        LogCacheGrade.EXCELLENT, LogCacheGrade.GOOD -> colors.status.onSuccess
        LogCacheGrade.LOW -> colors.status.onWarning
        LogCacheGrade.UNREPORTED -> colors.text.tertiary
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiCell(stringResource(R.string.slog_trend_kpi_calls), LogFormat.grouped(trend.totalCalls.toLong()), callsDelta ?: dash, callsColor, Modifier.weight(1f))
            KpiCell(stringResource(R.string.slog_trend_kpi_cache), trend.chatCacheRatePercent?.let { "$it%" } ?: dash, cacheSub, cacheColor, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiCell(stringResource(R.string.slog_trend_kpi_smooth), trend.smoothnessPercent?.let { "$it%" } ?: dash, smoothSub, colors.text.secondary, Modifier.weight(1f))
            KpiCell(stringResource(R.string.slog_trend_kpi_volume), LogFormat.bigTokens(trend.totalTokens, chineseUnits()), volumeSub, colors.text.secondary, Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiCell(title: String, value: String, sub: String, subColor: Color, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Column(modifier.clip(CardInnerShape).background(colors.surface.sunken).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = AppTypography.caption, color = colors.text.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = AppTypography.titleSmall.copy(fontFeatureSettings = "tnum"), color = colors.text.primary, maxLines = 1)
        Text(sub, style = AppTypography.captionNumeric, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 趋势 3：每日用量交互柱图 + 图例 + 选中日三格明细条。 */
@Composable
fun LogTrendUsageChartSection(days: List<LogRichTrendDay>, selectedIndex: Int, onSelectDay: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val selected = days.getOrNull(selectedIndex)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.slog_trend_chart_usage_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(colors.status.onSuccess, stringResource(R.string.clog_legend_hit))
                LegendDot(colors.accent.primary.copy(alpha = 0.5f), stringResource(R.string.clog_legend_full))
                LegendDot(colors.status.onError, stringResource(R.string.logv2_trend_legend_fail))
            }
        }
        LogInteractiveUsageBarChart(days = days, selectedIndex = selectedIndex, chineseUnits = chineseUnits(), onSelectDay = onSelectDay)
        if (selected != null) {
            val cacheStr = selected.chatHitRatePercent?.let { "$it%" } ?: stringResource(R.string.clog_rate_none)
            Row(Modifier.fillMaxWidth().clip(CardInnerShape).background(colors.surface.sunken).padding(horizontal = 10.dp, vertical = 8.dp)) {
                DayStatCell(stringResource(R.string.logv2_trend_day_calls), "${selected.calls}", colors.text.primary, Modifier.weight(1f))
                DayStatCell(stringResource(R.string.logv2_trend_day_cache), cacheStr, colors.status.onSuccess, Modifier.weight(1f))
                DayStatCell(stringResource(R.string.logv2_trend_day_fail), "${selected.failures}", if (selected.failures > 0) colors.status.onError else colors.text.primary, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, style = AppTypography.caption, color = AppTheme.colors.text.secondary)
    }
}

@Composable
private fun DayStatCell(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = AppTypography.secondary.copy(fontWeight = FontWeight(640), fontFeatureSettings = "tnum"), color = valueColor)
        Text(label, style = AppTypography.caption, color = AppTheme.colors.text.secondary)
    }
}

/** 趋势 4：对话缓存命中平滑曲线卡内芯。 */
@Composable
fun LogTrendCacheChartSection(days: List<LogRichTrendDay>, selectedIndex: Int, onSelectDay: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_trend_chart_cache_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = AppTheme.colors.text.primary)
        LogSmoothHitRateChart(days = days, selectedIndex = selectedIndex, onSelectDay = onSelectDay)
    }
}

/** 趋势 5：4 大场景占比条卡内芯。 */
@Composable
fun LogTrendSceneBreakdownSection(scenes: List<LogSceneShare>, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val mapColors = logMapColors()
    val palette = listOf(mapColors.history, mapColors.prefix, mapColors.tail, mapColors.variable)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_trend_scene_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        scenes.forEachIndexed { idx, share ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(share.group.labelRes), style = AppTypography.secondary, color = colors.text.primary, modifier = Modifier.weight(1f))
                    Text("${share.sharePercent}% · ${share.calls}", style = AppTypography.captionNumeric, color = colors.text.secondary)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(PillShape).background(colors.surface.sunken)) {
                    if (share.sharePercent > 0) Box(Modifier.fillMaxWidth(share.sharePercent / 100f).height(8.dp).clip(PillShape).background(palette[idx % palette.size]))
                }
            }
        }
    }
}

/** 趋势 6：活跃角色 Top5 卡内芯。 */
@Composable
fun LogTrendTopCharactersSection(characters: List<LogActiveCharacterStat>, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val dash = stringResource(R.string.clog_rate_none)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_trend_chars_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        characters.forEach { ch ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CharacterAvatar(name = ch.name, avatarPath = ch.avatarPath, size = 28.dp)
                Spacer(Modifier.width(AppSpacing.s))
                Column(Modifier.weight(1f)) {
                    Text(ch.name, style = AppTypography.secondary.copy(fontWeight = FontWeight(560)), color = colors.text.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.logv2_trend_char_sub, ch.chatCalls, ch.backgroundCalls), style = AppTypography.caption, color = colors.text.secondary)
                }
                Text(ch.cacheRatePercent?.let { "$it%" } ?: dash, style = AppTypography.captionNumeric, color = colors.status.onSuccess)
            }
        }
    }
}

/** 趋势 7：各模型表现卡内芯。 */
@Composable
fun LogTrendModelsSection(models: List<LogRichTrendModelStat>, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val dash = stringResource(R.string.clog_rate_none)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        Text(stringResource(R.string.slog_trend_models_title), style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary)
        models.forEach { m ->
            val smooth = m.smoothnessPercent?.let { "$it%" } ?: dash
            val cache = m.cacheRatePercent?.let { "$it%" } ?: dash
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(m.modelName, style = AppTypography.secondary.copy(fontWeight = FontWeight(560)), color = colors.text.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.logv2_trend_model_sub, m.calls, smooth, cache), style = AppTypography.captionNumeric, color = colors.text.secondary)
            }
        }
        Text(stringResource(R.string.clog_no_money), style = AppTypography.caption, color = colors.text.tertiary)
    }
}
