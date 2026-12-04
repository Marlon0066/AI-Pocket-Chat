package com.situ.aichat.ui.liuli.contextlog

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.diagnostics.CacheBreakKind
import com.situ.aichat.diagnostics.LogShareFormat
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.contextlog.ContextLogEntryUiState
import com.situ.aichat.ui.contextlog.ContextLogEntryViewModel
import com.situ.aichat.ui.contextlog.LogShareActions
import com.situ.aichat.ui.contextlog.model.LogFormat
import com.situ.aichat.ui.contextlog.model.LogFriendlyCopy
import com.situ.aichat.ui.contextlog.model.hasMapEntries
import com.situ.aichat.ui.contextlog.shared.LogContextMapColumn
import com.situ.aichat.ui.contextlog.shared.LogEntryHeroPills
import com.situ.aichat.ui.contextlog.shared.LogEntryOwnerHeader
import com.situ.aichat.ui.contextlog.shared.LogEntryReplyBody
import com.situ.aichat.ui.contextlog.shared.LogToolCallContent
import com.situ.aichat.ui.contextlog.shared.kidTailText
import com.situ.aichat.ui.contextlog.shared.sentSubtitleText
import com.situ.aichat.ui.contextlog.shared.timeTokensText
import com.situ.aichat.ui.contextlog.shared.tokensExtraText
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.logMapColors
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZoneId

/** 统一详情页（卷二 §4.5·琉璃 2.0 默认脸）：与暖陶 1:1 全功能齐平，外壳用 LiuliPage + LiuliGroup。 */
@Composable
fun LiuliContextLogEntryScreen(
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenSent: (Long) -> Unit,
    onOpenApiSettings: () -> Unit = {},
    onOpenSaver: () -> Unit = {},
    viewModel: ContextLogEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copyRaw: (String) -> Unit = { raw ->
        state.entry?.let { e -> scope.launch(Dispatchers.Default) { LogShareActions.copyOrExport(context, raw, LogShareFormat.exportFileName(e.source, e.timestampMillis)) } }
    }
    LiuliContextLogEntryContent(
        state = state, onBack = onBack, onOpenEntry = onOpenEntry, onOpenSent = onOpenSent,
        onOpenApiSettings = onOpenApiSettings, onOpenSaver = onOpenSaver,
        onCopyText = copyRaw, onCopyDiag = { e -> copyRaw(LogShareFormat.entryText(e)) },
        onExportReplay = { e ->
            scope.launch(Dispatchers.Default) { viewModel.replayExport(e)?.let { (t, f) -> LogShareActions.exportWithFeedback(context, t, f) } }
        },
        onEnableDetail = viewModel::enableDetailLogging,
    )
}

@Composable
internal fun LiuliContextLogEntryContent(
    state: ContextLogEntryUiState,
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenSent: (Long) -> Unit,
    onOpenApiSettings: () -> Unit,
    onOpenSaver: () -> Unit,
    onCopyText: (String) -> Unit,
    onCopyDiag: (LogEntryEntity) -> Unit,
    onExportReplay: (LogEntryEntity) -> Unit,
    onEnableDetail: () -> Unit = {},
) {
    var proExpanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val colors = AppTheme.colors
    val g = Modifier.padding(horizontal = LiuliPageGeometry.gutter)

    LiuliLogPage(stringResource(if (state.isTurn) R.string.clog_turn_title else R.string.clog_entry_title), onBack) {
        if (!state.loaded) return@LiuliLogPage
        val e = state.entry ?: run { item(key = "missing") { LiuliLogCaption(stringResource(R.string.clog_entry_missing)) }; return@LiuliLogPage }
        item(key = "hero") { LiuliHeroConclusionCard(state, e, onOpenApiSettings, g) }
        item(key = "brain-map") {
            LiuliGroup(g, header = stringResource(R.string.slog_entry_brain_title)) {
                val map = state.map
                LiuliLogFreeRow(first = true) {
                    Column(Modifier.fillMaxWidth()) {
                        if (map != null) {
                            LogContextMapColumn(map = map, colors = logMapColors(), miniMap = state.miniMap, isTurn = state.isTurn)
                        } else {
                            Text(stringResource(R.string.clog_map_old), style = AppTypography.secondary, color = colors.text.secondary)
                        }
                    }
                }
                val sentSub = "${stringResource(R.string.clog_messages_count, e.messageCount)} · ${sentSubtitleText(state.adaptation)}"
                LiuliNavRow(stringResource(R.string.slog_entry_open_sent), onClick = { onOpenSent(e.id) }, subtitle = sentSub, divider = true)
                val cut = state.comparison?.cacheBreak?.kind
                val avoidable = cut != null && cut !in setOf(CacheBreakKind.TAIL, CacheBreakKind.SAVED_BLOCK, CacheBreakKind.NO_PREVIOUS, CacheBreakKind.NO_DATA)
                if (hasMapEntries(map) && !state.cacheSaverEnabled && avoidable) {
                    LiuliNavRow(stringResource(R.string.logv2_entry_enable_saver), onClick = onOpenSaver, divider = true)
                }
            }
        }
        if (e.isSuccess) item(key = "reply") { LiuliReplyGroup(state, e, onCopyText, onEnableDetail, g) }
        state.toolInfo?.let { info ->
            item(key = "tools") {
                LiuliGroup(g, header = stringResource(R.string.slog_entry_tools_title)) {
                    LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogToolCallContent(info, state.toolCallStructuredArgs, onCopyText) } }
                }
            }
        }
        if (state.kids.isNotEmpty()) {
            item(key = "kids") {
                LiuliGroup(g, header = stringResource(R.string.slog_entry_kids_title)) {
                    state.kids.forEachIndexed { i, kid ->
                        val label = LogFriendlyCopy.sourceLabelRes(kid.source)?.let { stringResource(it) } ?: kid.source
                        LiuliRowBase(onClick = { onOpenEntry(kid.id) }, onClickLabel = label, divider = i > 0) {
                            Text(label, style = AppTypography.secondary, color = colors.text.primary, modifier = Modifier.weight(1f))
                            Text(
                                timeTokensText(kid.timeMillis, kid.tokens, kid.tokensEstimated) + (if (kid.failed) kidTailText() else "") + " ›",
                                style = AppTypography.captionNumeric,
                                color = if (kid.failed) colors.status.onError else colors.text.secondary,
                            )
                        }
                    }
                }
            }
        }
        item(key = "pro-toggle") {
            val toggleText = stringResource(if (proExpanded) R.string.slog_pro_collapse else R.string.slog_pro_expand)
            Box(g.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = toggleText) { haptics.selection(); proExpanded = !proExpanded }, contentAlignment = Alignment.Center) {
                Text(if (proExpanded) "$toggleText ▴" else "$toggleText ▾", style = AppTypography.label, color = colors.accent.text)
            }
        }
        item(key = "pro-body") {
            AnimatedVisibility(
                visible = proExpanded,
                enter = if (reduceMotion) EnterTransition.None else expandVertically(AppMotion.gentleSpring()),
                exit = if (reduceMotion) ExitTransition.None else shrinkVertically(AppMotion.gentleSpring()),
            ) { LiuliProDetailsGroup(state, e, onCopyDiag, onExportReplay, g) }
        }
    }
}

@Composable
private fun LiuliReplyGroup(state: ContextLogEntryUiState, e: LogEntryEntity, onCopyText: (String) -> Unit, onEnableDetail: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    LiuliGroup(modifier, header = stringResource(R.string.slog_entry_reply_title)) {
        LiuliLogFreeRow(first = true) {
            Column(Modifier.fillMaxWidth()) {
                e.responseContent?.takeIf { it.isNotBlank() }?.let { replyText ->
                    val copyLabel = stringResource(R.string.logv2_entry_copy_reply)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = copyLabel) { onCopyText(replyText) }.padding(horizontal = AppSpacing.xs), contentAlignment = Alignment.Center) {
                            Text(copyLabel, style = AppTypography.caption.copy(fontWeight = FontWeight(600)), color = colors.accent.text)
                        }
                    }
                }
                LogEntryReplyBody(state, e, onCopyText) {
                    LiuliButton(onClick = onEnableDetail, style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.slog_entry_turn_on_detail)) }
                }
            }
        }
    }
}

@Composable
private fun LiuliHeroConclusionCard(state: ContextLogEntryUiState, e: LogEntryEntity, onOpenApiSettings: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val owner = e.characterName.ifBlank { stringResource(R.string.clog_system_tasks) }
    val src = state.friendlySourceRes?.let { stringResource(it) } ?: e.source
    val timeText = LogFormat.fullTime(e.timestampMillis, ZoneId.systemDefault())
    if (!e.isSuccess) {
        Column(modifier.padding(bottom = AppSpacing.m).fillMaxWidth().clip(RoundedCornerShape(LiuliPageGeometry.groupCorner)).background(colors.status.errorContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text("$owner · $src · $timeText", style = AppTypography.captionNumeric, color = colors.status.onError.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(state.friendlyFailureHeadlineRes ?: R.string.slog_fail_head_other), style = AppTypography.titleSmall, color = colors.status.onError)
            Text(stringResource(state.friendlyFailureActionRes ?: R.string.slog_fail_act_other), style = AppTypography.secondary, color = colors.status.onError)
            LiuliButton(onClick = onOpenApiSettings, style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.slog_health_ai_btn_config)) }
        }
        return
    }
    LiuliGroup(modifier) {
        LiuliLogFreeRow(first = true) {
            Column(Modifier.fillMaxWidth()) {
                LogEntryOwnerHeader(owner, src, timeText, isSystem = e.characterName.isBlank())
                Spacer(Modifier.height(AppSpacing.s))
                LogEntryHeroPills(state, e) { text, tone -> LiuliLogPill(text, tone) }
            }
        }
    }
}

@Composable
private fun LiuliProDetailsGroup(state: ContextLogEntryUiState, e: LogEntryEntity, onCopyDiag: (LogEntryEntity) -> Unit, onExportReplay: (LogEntryEntity) -> Unit, modifier: Modifier = Modifier) {
    LiuliGroup(modifier) {
        LiuliLogKvRow(stringResource(R.string.clog_kv_model), e.modelName, divider = false)
        LiuliLogKvRow(stringResource(R.string.clog_kv_provider), state.providerLabel ?: stringResource(R.string.clog_old_value))
        e.httpStatus?.let { LiuliLogKvRow(stringResource(R.string.logv2_entry_http_status), it.toString()) }
        LiuliLogKvRow(stringResource(R.string.clog_tokens_input), LogFormat.grouped(e.promptTokens.toLong()))
        LiuliLogKvRow(stringResource(R.string.clog_tokens_output), LogFormat.grouped(e.completionTokens.toLong()))
        LiuliLogFreeRow(first = false) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                Text(tokensExtraText(e), style = AppTypography.caption, color = AppTheme.colors.text.secondary)
                e.errorMessage?.takeIf { it.isNotBlank() }?.let { Text("${stringResource(R.string.logv2_entry_raw_error)}: $it", style = AppTypography.caption, color = AppTheme.colors.status.onError) }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                    LiuliButton(onClick = { onCopyDiag(e) }, style = LiuliButtonStyle.Glass, modifier = Modifier.weight(1f)) {
                        Icon(AppActionIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpacing.xs))
                        Text(stringResource(R.string.logv2_entry_copy_diag), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    LiuliButton(onClick = { onExportReplay(e) }, style = LiuliButtonStyle.Prominent, enabled = state.canExportReplay, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpacing.xs))
                        Text(stringResource(R.string.clog_export_replay), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
