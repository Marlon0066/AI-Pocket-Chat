package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.diagnostics.LogToolInfo
import com.situ.aichat.ui.contextlog.model.LogFriendlyCopy
import com.situ.aichat.ui.contextlog.model.LogStructuredNode
import com.situ.aichat.ui.contextlog.model.parseStructuredJsonOrNull
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/**
 * 统一详情页「TA 顺手办的事」（工具调用）内容（卷二 §4.5·暖陶/琉璃双脸共用）：
 * 友好中文工具名 + 无损 [LogStructuredCard] 展示调用参数，彻底消灭原始 JSON 截断串。
 */
@Composable
fun LogToolCallContent(
    info: LogToolInfo,
    structuredArgs: Map<Int, LogStructuredNode?> = emptyMap(),
    onCopyRawJson: ((String) -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
        if (info.mode == LogToolInfo.MODE_MARKER) {
            Text(stringResource(R.string.logv2_tool_marker_note), style = AppTypography.caption, color = colors.text.secondary)
            return
        }
        if (info.sentTools.isNotEmpty()) {
            val friendlySent = info.sentTools.map { name -> LogFriendlyCopy.toolLabelRes(name)?.let { stringResource(it) } ?: name }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.logv2_tool_sent_count, info.sentTools.size),
                    style = AppTypography.caption.copy(fontWeight = FontWeight(560)),
                    color = colors.text.secondary,
                )
                Text(friendlySent.joinToString("、"), style = AppTypography.caption, color = colors.text.tertiary)
            }
        }
        if (info.calls.isEmpty()) {
            Text(stringResource(R.string.logv2_tool_none), style = AppTypography.caption, color = colors.text.secondary)
        } else {
            info.calls.forEachIndexed { idx, call ->
                val friendlyName = LogFriendlyCopy.toolLabelRes(call.name)?.let { stringResource(it) } ?: call.name
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = friendlyName,
                            style = AppTypography.secondary.copy(fontWeight = FontWeight(600)),
                            color = colors.text.primary,
                        )
                        if (friendlyName != call.name) {
                            Spacer(Modifier.weight(1f))
                            Text(call.name, style = AppTypography.caption, color = colors.text.tertiary)
                        }
                    }
                    val rawArgs = call.argsPreview
                    if (!rawArgs.isNullOrBlank()) {
                        val parsedNode = structuredArgs[idx] ?: remember(rawArgs) { parseStructuredJsonOrNull(rawArgs) }
                        if (parsedNode != null) {
                            LogStructuredCard(
                                node = parsedNode,
                                rawJson = rawArgs,
                                label = stringResource(R.string.logv2_tool_args_label),
                                onCopyRaw = onCopyRawJson,
                            )
                        } else {
                            LogRichContentBlock(text = rawArgs, onCopyRawJson = onCopyRawJson)
                        }
                    }
                }
            }
        }
        if (info.fellBackToPlainText) {
            Text(
                text = stringResource(R.string.logv2_tool_fallback_note),
                style = AppTypography.caption,
                color = colors.status.onWarning,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (info.usedTextFollowUp) {
            Text(
                text = stringResource(R.string.logv2_tool_followup_note),
                style = AppTypography.caption,
                color = colors.text.secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (info.agentLookupSteps > 0) {
            Text(
                text = stringResource(R.string.logv2_tool_agent_steps, info.agentLookupSteps),
                style = AppTypography.caption,
                color = colors.text.secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
