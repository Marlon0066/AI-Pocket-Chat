package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.CharacterAvatar
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.contextlog.formatLogTime
import com.situ.aichat.ui.contextlog.model.LogAttentionKind
import com.situ.aichat.ui.contextlog.model.LogDayKind
import com.situ.aichat.ui.contextlog.model.LogFeedCharacterChip
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogFeedItem
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.contextlog.model.LogFriendlyCopy
import com.situ.aichat.ui.contextlog.model.LogSearchMatchArea
import com.situ.aichat.ui.contextlog.model.LogSearchResultItem
import com.situ.aichat.ui.contextlog.model.SYSTEM_KEY
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.logReaderColors

private val PillShape = RoundedCornerShape(999.dp)

/** 动态流角色筛选条（≥2 个角色时显示，外高 ≥48dp 保证触达，内含 34dp 视觉胶囊）。 */
@Composable
fun LogFeedCharacterBar(
    chips: List<LogFeedCharacterChip>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (chips.size < 2) return
    val haptics = LocalAppHaptics.current
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CharFilterPill(stringResource(R.string.slog_filter_char_all), null, null, isSystem = false, selected = selectedKey == null) {
            haptics.selection(); onSelect(null)
        }
        chips.forEach { chip ->
            val isSys = chip.key == SYSTEM_KEY
            val label = "${chip.name.ifBlank { stringResource(R.string.clog_system_tasks) }} ${chip.count}"
            CharFilterPill(label, chip.avatarPath, chip.name, isSystem = isSys, selected = selectedKey == chip.key) {
                haptics.selection(); onSelect(chip.key)
            }
        }
    }
}

@Composable
private fun CharFilterPill(label: String, avatarPath: String?, avatarName: String?, isSystem: Boolean, selected: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val bg = if (selected) colors.accent.primary else colors.surface.sunken
    val fg = if (selected) colors.accent.onPrimary else colors.text.secondary
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(34.dp).clip(PillShape).background(bg).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isSystem) {
                Icon(AppSettingsIcons.StatusPulse, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            } else if (avatarName != null) {
                CharacterAvatar(name = avatarName, avatarPath = avatarPath, size = 20.dp)
            }
            Text(label, style = AppTypography.caption.copy(fontWeight = FontWeight(560)), color = fg, maxLines = 1)
        }
    }
}

/** 5 枚状态筛选芯片标签文案。 */
@Composable
fun feedFilterLabel(filter: LogFeedFilter, attentionCount: Int): String = when (filter) {
    LogFeedFilter.ALL -> stringResource(R.string.slog_filter_all)
    LogFeedFilter.ATTENTION -> {
        val base = stringResource(R.string.slog_filter_attention)
        if (attentionCount > 0) "$base $attentionCount" else base
    }
    LogFeedFilter.CHAT -> stringResource(R.string.slog_filter_chat)
    LogFeedFilter.BACKGROUND -> stringResource(R.string.slog_filter_background)
    LogFeedFilter.CACHE_LOW -> stringResource(R.string.slog_filter_cache_low)
}

/** 日期分节标题（今天 / 昨天 / M月d日），带无障碍 heading 语义。 */
@Composable
fun LogFeedDayHeader(dayKind: LogDayKind, sampleTimestamp: Long, modifier: Modifier = Modifier) {
    val text = when (dayKind) {
        LogDayKind.TODAY -> stringResource(R.string.clog_day_today_inline)
        LogDayKind.YESTERDAY -> stringResource(R.string.clog_day_yesterday_inline)
        LogDayKind.EARLIER -> formatDate(sampleTimestamp, R.string.clog_date_short_pattern)
    }
    Text(text, style = AppTypography.label, color = AppTheme.colors.text.secondary, modifier = modifier.semantics { heading() })
}

/** 动态流单卡内芯（暖陶 LogStripCard 与琉璃 LiuliLogCard 共用）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogFeedCardBody(item: LogFeedItem, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val row = item.primaryRow
    val ownerTitle = if (item.ownerKey == SYSTEM_KEY) stringResource(R.string.clog_system_tasks)
    else item.ownerName.ifBlank { stringResource(R.string.clog_system_tasks) }
    val sourceLabel = LogFriendlyCopy.sourceLabelRes(row.source)?.let { stringResource(it) } ?: row.source

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (item.ownerKey == SYSTEM_KEY) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(colors.accent.container), contentAlignment = Alignment.Center) {
                    Icon(AppSettingsIcons.StatusPulse, contentDescription = null, tint = colors.accent.onContainer, modifier = Modifier.size(18.dp))
                }
            } else {
                CharacterAvatar(name = ownerTitle, avatarPath = item.avatarPath, size = 32.dp)
            }
            Spacer(Modifier.width(AppSpacing.s))
            Text(
                "$ownerTitle · $sourceLabel",
                style = AppTypography.secondary.copy(fontWeight = FontWeight(600)),
                color = colors.text.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(AppSpacing.s))
            Text(formatLogTime(row.timestampMillis), style = AppTypography.captionNumeric, color = colors.text.tertiary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (LogAttentionKind.FAILED in item.attentionKinds) {
                FeedBadge(stringResource(R.string.slog_badge_failed), colors.status.errorContainer, colors.status.onError)
            }
            if (LogAttentionKind.SLOW in item.attentionKinds) {
                val sec = row.durationMillis?.let { "${LogFormat.seconds(it)}s" }.orEmpty()
                FeedBadge("${stringResource(R.string.slog_badge_slow)} · $sec", colors.status.warningContainer, colors.status.onWarning)
            }
            if (LogAttentionKind.LOW_CACHE in item.attentionKinds && item.cacheRatePercent != null) {
                FeedBadge("${stringResource(R.string.slog_badge_low_cache)} · ${item.cacheRatePercent}%", colors.status.warningContainer, colors.status.onWarning)
            } else if (row.isSuccess && item.cacheRatePercent != null && item.cacheRatePercent >= 40) {
                FeedBadge(stringResource(R.string.logv2_feed_saved_pct, item.cacheRatePercent), colors.status.successContainer, colors.status.onSuccess)
            }
            if (item.hasDeepThinking) FeedBadge(stringResource(R.string.slog_badge_thinking), colors.accent.container, colors.accent.onContainer)
            if (item.retryCount > 0) FeedBadge(stringResource(R.string.slog_badge_retry, item.retryCount), colors.surface.sunken, colors.text.secondary)
            if (item.attachedBackgrounds.isNotEmpty()) FeedBadge(stringResource(R.string.slog_badge_kids, item.attachedBackgrounds.size), colors.status.infoContainer, colors.status.onInfo)
            if (!row.hasDetailText) FeedBadge(stringResource(R.string.slog_badge_no_text), colors.surface.sunken, colors.text.tertiary)
        }
        val summaryLine = when {
            !row.isSuccess -> item.failureKind?.let { stringResource(LogFriendlyCopy.failureHeadRes(it)) } ?: stringResource(R.string.slog_fail_head_other)
            item.toolNames.isNotEmpty() -> {
                val tools = item.toolNames.map { n -> LogFriendlyCopy.toolLabelRes(n)?.let { stringResource(it) } ?: n }
                stringResource(R.string.logv2_feed_tools_prefix, tools.joinToString("、"))
            }
            else -> buildList {
                if (row.modelName.isNotBlank()) add(row.modelName)
                row.durationMillis?.let { add("${LogFormat.seconds(it)}s") }
                add(LogFormat.callTokens(row.promptTokens + row.completionTokens, row.isTokenEstimated))
            }.joinToString(" · ")
        }
        Text(
            summaryLine,
            style = AppTypography.caption,
            color = if (!row.isSuccess) colors.status.onError else colors.text.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 搜索命中摘录卡片内芯（命中词套用 `logReaderColors().hit` 高亮）。 */
@Composable
fun LogSearchResultCardBody(item: LogSearchResultItem, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val hitBg = logReaderColors().hit
    val row = item.row
    val owner = item.ownerName.ifBlank { stringResource(R.string.clog_system_tasks) }
    val sourceLabel = LogFriendlyCopy.sourceLabelRes(row.source)?.let { stringResource(it) } ?: row.source
    val areaLabel = stringResource(
        when (item.matchArea) {
            LogSearchMatchArea.PROMPT -> R.string.slog_search_loc_prompt
            LogSearchMatchArea.RESPONSE -> R.string.slog_search_loc_reply
            LogSearchMatchArea.TOOL -> R.string.slog_search_loc_tool
            LogSearchMatchArea.ERROR -> R.string.slog_search_loc_error
            LogSearchMatchArea.META -> R.string.slog_search_loc_meta
        },
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$owner · $sourceLabel",
                style = AppTypography.secondary.copy(fontWeight = FontWeight(600)),
                color = colors.text.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(AppSpacing.s))
            Text(formatLogTime(row.timestampMillis), style = AppTypography.captionNumeric, color = colors.text.tertiary)
        }
        FeedBadge(areaLabel, colors.accent.container, colors.accent.onContainer)
        val annotated = buildAnnotatedString {
            append(item.snippet)
            if (item.matchEnd > item.matchStart && item.matchStart >= 0 && item.matchEnd <= item.snippet.length) {
                addStyle(SpanStyle(background = hitBg, fontWeight = FontWeight(640)), item.matchStart, item.matchEnd)
            }
        }
        Text(annotated, style = AppTypography.caption, color = colors.text.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FeedBadge(text: String, bg: Color, fg: Color) {
    Box(Modifier.clip(PillShape).background(bg).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = AppTypography.caption.copy(fontWeight = FontWeight(540)), color = fg, maxLines = 1)
    }
}
