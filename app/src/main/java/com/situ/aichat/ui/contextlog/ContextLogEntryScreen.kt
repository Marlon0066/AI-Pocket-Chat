package com.situ.aichat.ui.contextlog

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextAlign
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
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.logMapColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZoneId

/** 统一详情页（卷二 §4.5·暖陶）：整合成功/失败/脑图/无损回复/工具/后台子项/专业展开为一屏。 */
@Composable
fun ContextLogEntryScreen(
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
    ContextLogEntryContent(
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
internal fun ContextLogEntryContent(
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
    val listState = rememberLazyListState()
    var proExpanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val colors = AppTheme.colors

    Scaffold(
        containerColor = colors.surface.base,
        topBar = { AppTopBar(title = stringResource(if (state.isTurn) R.string.clog_turn_title else R.string.clog_entry_title), onBack = onBack, lifted = listState.canScrollBackward) },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = AppSpacing.s),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.m),
        ) {
            if (!state.loaded) return@LazyColumn
            val e = state.entry
            if (e == null) {
                item(key = "missing") { MissingText() }
                return@LazyColumn
            }
            item(key = "hero") { HeroConclusionCard(state, e, onOpenApiSettings) }
            item(key = "brain-map") {
                LogCard(title = stringResource(R.string.slog_entry_brain_title)) {
                    val map = state.map
                    if (map != null) {
                        LogContextMapColumn(map = map, colors = logMapColors(), miniMap = state.miniMap, isTurn = state.isTurn)
                    } else {
                        Text(stringResource(R.string.clog_map_old), style = AppTheme.typography.secondary, color = colors.text.secondary)
                    }
                    Spacer(Modifier.height(AppSpacing.m))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surface.stroke))
                    Spacer(Modifier.height(AppSpacing.xs))
                    val sentSub = "${stringResource(R.string.clog_messages_count, e.messageCount)} · ${sentSubtitleText(state.adaptation)}"
                    LogNavRow(stringResource(R.string.slog_entry_open_sent), onClick = { onOpenSent(e.id) }, subtitle = sentSub)
                    val cut = state.comparison?.cacheBreak?.kind
                    val avoidable = cut != null && cut !in setOf(CacheBreakKind.TAIL, CacheBreakKind.SAVED_BLOCK, CacheBreakKind.NO_PREVIOUS, CacheBreakKind.NO_DATA)
                    if (hasMapEntries(map) && !state.cacheSaverEnabled && avoidable) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surface.stroke))
                        LogNavRow(stringResource(R.string.logv2_entry_enable_saver), onClick = onOpenSaver)
                    }
                }
            }
            if (e.isSuccess) {
                item(key = "reply") { EntryReplyCard(state, e, onCopyText, onEnableDetail) }
            }
            state.toolInfo?.let { info ->
                item(key = "tools") {
                    LogCard(title = stringResource(R.string.slog_entry_tools_title)) {
                        LogToolCallContent(info, state.toolCallStructuredArgs, onCopyText)
                    }
                }
            }
            if (state.kids.isNotEmpty()) {
                item(key = "kids") {
                    LogCard(title = stringResource(R.string.slog_entry_kids_title)) {
                        state.kids.forEach { kid ->
                            val label = LogFriendlyCopy.sourceLabelRes(kid.source)?.let { stringResource(it) } ?: kid.source
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = label) { onOpenEntry(kid.id) }, verticalAlignment = Alignment.CenterVertically) {
                                Text(label, style = AppTheme.typography.secondary, color = colors.text.primary, modifier = Modifier.weight(1f))
                                Text(
                                    timeTokensText(kid.timeMillis, kid.tokens, kid.tokensEstimated) + (if (kid.failed) kidTailText() else "") + " ›",
                                    style = AppTheme.typography.captionNumeric,
                                    color = if (kid.failed) colors.status.onError else colors.text.secondary,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "pro-toggle") {
                val toggleText = stringResource(if (proExpanded) R.string.slog_pro_collapse else R.string.slog_pro_expand)
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = toggleText) { haptics.selection(); proExpanded = !proExpanded }, contentAlignment = Alignment.Center) {
                    Text(if (proExpanded) "$toggleText ▴" else "$toggleText ▾", style = AppTheme.typography.label, color = colors.accent.text)
                }
            }
            item(key = "pro-body") {
                AnimatedVisibility(
                    visible = proExpanded,
                    enter = if (reduceMotion) EnterTransition.None else expandVertically(AppMotion.gentleSpring()),
                    exit = if (reduceMotion) ExitTransition.None else shrinkVertically(AppMotion.gentleSpring()),
                ) { ProDetailsCard(state, e, onCopyDiag, onExportReplay) }
            }
        }
    }
}

@Composable
private fun EntryReplyCard(state: ContextLogEntryUiState, e: LogEntryEntity, onCopyText: (String) -> Unit, onEnableDetail: () -> Unit) {
    val colors = AppTheme.colors
    LogCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.slog_entry_reply_title), style = AppTheme.typography.label.copy(fontWeight = FontWeight(600)), color = colors.text.primary, modifier = Modifier.weight(1f))
            e.responseContent?.takeIf { it.isNotBlank() }?.let { replyText ->
                val copyLabel = stringResource(R.string.logv2_entry_copy_reply)
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = copyLabel) { onCopyText(replyText) }.padding(horizontal = AppSpacing.s), contentAlignment = Alignment.Center) {
                    Text(copyLabel, style = AppTheme.typography.caption.copy(fontWeight = FontWeight(600)), color = colors.accent.text)
                }
            }
        }
        LogEntryReplyBody(state, e, onCopyText) {
            AppButton(onClick = onEnableDetail, style = AppButtonStyle.Primary) { Text(stringResource(R.string.slog_entry_turn_on_detail)) }
        }
    }
}

@Composable
private fun HeroConclusionCard(state: ContextLogEntryUiState, e: LogEntryEntity, onOpenApiSettings: () -> Unit) {
    val colors = AppTheme.colors
    val owner = e.characterName.ifBlank { stringResource(R.string.clog_system_tasks) }
    val src = state.friendlySourceRes?.let { stringResource(it) } ?: e.source
    val timeText = LogFormat.fullTime(e.timestampMillis, ZoneId.systemDefault())
    if (!e.isSuccess) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.status.errorContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text("$owner · $src · $timeText", style = AppTheme.typography.captionNumeric, color = colors.status.onError.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(state.friendlyFailureHeadlineRes ?: R.string.slog_fail_head_other), style = AppTheme.typography.titleSmall, color = colors.status.onError)
            Text(stringResource(state.friendlyFailureActionRes ?: R.string.slog_fail_act_other), style = AppTheme.typography.secondary, color = colors.status.onError)
            AppButton(onClick = onOpenApiSettings, style = AppButtonStyle.Primary) { Text(stringResource(R.string.slog_health_ai_btn_config)) }
        }
        return
    }
    LogCard {
        LogEntryOwnerHeader(owner, src, timeText, isSystem = e.characterName.isBlank())
        Spacer(Modifier.height(AppSpacing.s))
        LogEntryHeroPills(state, e) { text, tone -> LogPill(text, tone) }
    }
}

@Composable
private fun ProDetailsCard(state: ContextLogEntryUiState, e: LogEntryEntity, onCopyDiag: (LogEntryEntity) -> Unit, onExportReplay: (LogEntryEntity) -> Unit) {
    LogCard {
        LogKvRow(stringResource(R.string.clog_kv_model), e.modelName)
        LogKvRow(stringResource(R.string.clog_kv_provider), state.providerLabel ?: stringResource(R.string.clog_old_value))
        e.httpStatus?.let { LogKvRow(stringResource(R.string.logv2_entry_http_status), it.toString()) }
        LogKvRow(stringResource(R.string.clog_tokens_input), LogFormat.grouped(e.promptTokens.toLong()))
        LogKvRow(stringResource(R.string.clog_tokens_output), LogFormat.grouped(e.completionTokens.toLong()))
        Text(tokensExtraText(e), style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary)
        e.errorMessage?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(AppSpacing.xs))
            Text("${stringResource(R.string.logv2_entry_raw_error)}: $it", style = AppTheme.typography.caption, color = AppTheme.colors.status.onError)
        }
        Spacer(Modifier.height(AppSpacing.m))
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            AppButton(onClick = { onCopyDiag(e) }, style = AppButtonStyle.Tonal, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(AppSpacing.xs))
                Text(stringResource(R.string.logv2_entry_copy_diag), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            AppButton(onClick = { onExportReplay(e) }, style = AppButtonStyle.Primary, enabled = state.canExportReplay, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(AppSpacing.xs))
                Text(stringResource(R.string.clog_export_replay), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun MissingText() {
    Text(stringResource(R.string.clog_entry_missing), style = AppTheme.typography.secondary, color = AppTheme.colors.text.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.hero))
}
