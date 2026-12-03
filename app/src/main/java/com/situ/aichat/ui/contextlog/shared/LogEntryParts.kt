package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.diagnostics.LogTokenFormat
import com.situ.aichat.ui.components.CharacterAvatar
import com.situ.aichat.ui.contextlog.ContextLogEntryUiState
import com.situ.aichat.ui.contextlog.LogPillTone
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 统一详情页头部角色/系统任务标识行（暖陶/琉璃双脸共用）。 */
@Composable
fun LogEntryOwnerHeader(owner: String, src: String, timeText: String, isSystem: Boolean) {
    val colors = AppTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (isSystem) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(colors.accent.container), contentAlignment = Alignment.Center) {
                Icon(AppSettingsIcons.StatusPulse, contentDescription = null, tint = colors.accent.onContainer, modifier = Modifier.size(18.dp))
            }
        } else {
            CharacterAvatar(name = owner, avatarPath = null, size = 34.dp)
        }
        Spacer(Modifier.width(AppSpacing.s))
        Column(Modifier.weight(1f)) {
            Text("$owner · $src", style = AppTypography.bodyEmphasis, color = colors.text.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(timeText, style = AppTypography.captionNumeric, color = colors.text.secondary)
        }
    }
}

/** 统一详情页成功态指标药丸行（慢响应 / 低省流走琥珀警示色，双脸共用）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogEntryHeroPills(
    state: ContextLogEntryUiState,
    e: LogEntryEntity,
    pill: @Composable (text: String, tone: LogPillTone) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        e.durationMillis?.let { ms ->
            val txt = if (state.isSlowTurn) "${stringResource(R.string.slog_badge_slow)} · ${LogFormat.seconds(ms)}s" else "${LogFormat.seconds(ms)}s"
            pill(txt, if (state.isSlowTurn) LogPillTone.WARNING else LogPillTone.NEUTRAL)
        }
        state.cacheRatePercent?.let { rate ->
            val txt = if (state.isLowCache) "${stringResource(R.string.slog_badge_low_cache)} · $rate%" else stringResource(R.string.logv2_feed_saved_pct, rate)
            pill(txt, if (state.isLowCache) LogPillTone.WARNING else LogPillTone.SUCCESS)
        }
        if (e.reasoningTokens > 0) pill(stringResource(R.string.slog_badge_thinking), LogPillTone.USER)
        if (e.modelName.isNotBlank()) pill(e.modelName, LogPillTone.NEUTRAL)
    }
}

/** 统一详情页 TA 的回复内芯（优先使用后台预算好的 `replySegments` 零主线程 JSON 解析；详录关闭时给出温和开启引导）。 */
@Composable
fun LogEntryReplyBody(
    state: ContextLogEntryUiState,
    e: LogEntryEntity,
    onCopyText: (String) -> Unit,
    enableDetailButton: @Composable () -> Unit,
) {
    val colors = AppTheme.colors
    if (e.reasoningTokens > 0) {
        Text(stringResource(R.string.clog_reply_reasoning, LogTokenFormat.compact(e.reasoningTokens)), style = AppTypography.caption, color = colors.text.secondary)
        Spacer(Modifier.height(AppSpacing.xs))
    }
    val reply = e.responseContent
    when {
        !reply.isNullOrBlank() && state.replySegments.isNotEmpty() -> LogRichSegmentsBlock(state.replySegments, onCopyRawJson = onCopyText)
        !reply.isNullOrBlank() -> LogRichContentBlock(text = reply, onCopyRawJson = onCopyText)
        !state.detailEnabled -> {
            Text(stringResource(R.string.slog_detail_banner_desc), style = AppTypography.secondary, color = colors.text.secondary)
            Spacer(Modifier.height(AppSpacing.s))
            enableDetailButton()
        }
        else -> Text(stringResource(R.string.clog_reply_empty), style = AppTypography.secondary, color = colors.text.tertiary)
    }
}
