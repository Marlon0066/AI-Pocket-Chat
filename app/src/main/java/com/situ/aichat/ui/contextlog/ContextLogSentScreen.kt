package com.situ.aichat.ui.contextlog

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.diagnostics.LogShareFormat
import com.situ.aichat.diagnostics.LogTokenFormat
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.contextlog.model.LogCardPos
import com.situ.aichat.ui.contextlog.model.LogReaderHit
import com.situ.aichat.ui.contextlog.model.LogReaderSearch
import com.situ.aichat.ui.contextlog.model.LogSentMessage
import com.situ.aichat.ui.contextlog.model.LogSentRole
import com.situ.aichat.ui.contextlog.model.countsBy
import com.situ.aichat.ui.contextlog.model.readerChipOptions
import com.situ.aichat.ui.contextlog.model.readerCopyAllText
import com.situ.aichat.ui.contextlog.model.readerNav
import com.situ.aichat.ui.contextlog.model.readerRows
import com.situ.aichat.ui.contextlog.shared.LogAdaptationNoticeBody
import com.situ.aichat.ui.contextlog.shared.LogReaderControls
import com.situ.aichat.ui.contextlog.shared.LogReaderEffects
import com.situ.aichat.ui.contextlog.shared.LogReaderFixed
import com.situ.aichat.ui.contextlog.shared.LogReaderOverview
import com.situ.aichat.ui.contextlog.shared.LogReaderRowContent
import com.situ.aichat.ui.contextlog.shared.readerFilterLabel
import com.situ.aichat.ui.contextlog.shared.readerFixedItems
import com.situ.aichat.ui.contextlog.shared.readerFooterText
import com.situ.aichat.ui.contextlog.shared.readerHitCountText
import com.situ.aichat.ui.contextlog.shared.readerScrollTo
import com.situ.aichat.ui.contextlog.shared.readerTocShape
import com.situ.aichat.ui.contextlog.shared.rememberLogReaderControls
import com.situ.aichat.ui.contextlog.shared.sentCaptionText
import com.situ.aichat.ui.contextlog.shared.sentRoleLabel
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppChoiceChip
import com.situ.aichat.ui.designsystem.AppListDivider
import com.situ.aichat.ui.designsystem.AppSearchField
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTopBarAction
import com.situ.aichat.ui.designsystem.CardSegment
import com.situ.aichat.ui.designsystem.appCardSegmentSurface
import com.situ.aichat.ui.designsystem.appCardSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val JumpClearanceWarm = 128.dp

/** 美化正文阅读器（卷二 §4.6·暖陶）：概览条 + 7 芯片（含结构化）+ 无损结构化 JSON + 详细关一键开启。 */
@Composable
fun ContextLogSentScreen(onBack: () -> Unit, viewModel: ContextLogReaderViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copyRaw: (String) -> Unit = { raw ->
        state.entry?.let { e -> scope.launch(Dispatchers.Default) { LogShareActions.copyOrExport(context, raw, LogShareFormat.exportFileName(e.source, e.timestampMillis)) } }
    }
    ContextLogSentContent(
        state = state, search = search, onBack = onBack, onEnableDetail = viewModel::enableDetailLogging,
        onQueryChange = viewModel::setQuery, onCopyMessage = { m -> copyRaw(m.raw) }, onCopyRawJson = copyRaw,
        onCopyAll = { val v = state.view; val e = state.entry; if (v != null && e != null) copyRaw(readerCopyAllText(v, e)) },
    )
}

@Composable
internal fun ContextLogSentContent(
    state: ContextLogReaderUiState,
    search: LogReaderSearch?,
    onBack: () -> Unit,
    onEnableDetail: () -> Unit,
    onQueryChange: (String) -> Unit,
    onCopyMessage: (LogSentMessage) -> Unit,
    onCopyRawJson: (String) -> Unit,
    onCopyAll: () -> Unit,
) {
    val listState = rememberLazyListState()
    val c = rememberLogReaderControls()
    val view = state.view
    val active = c.activeSearch(search)
    val nav = remember(active, view, c.filter) { readerNav(active, view, c.filter) }
    val current = nav.getOrNull(c.current)
    val snap = c.snapshot(search)
    val rows = remember(view, snap) { view?.let { readerRows(it, snap) }.orEmpty() }
    val fixed = readerFixedItems(state, c, rows.isEmpty())
    LogReaderEffects(c, view, search, rows, fixed.size, listState, onQueryChange)
    val focus = remember { FocusRequester() }
    LaunchedEffect(c.searching) { if (c.searching) focus.requestFocus() }
    val jumpsPossible = !c.searching && view != null
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = AppTheme.colors.surface.base,
        topBar = {
            if (c.searching) SearchTopBar(c, nav, search, focus)
            else AppTopBar(
                title = stringResource(R.string.slog_entry_open_sent), onBack = onBack, lifted = listState.canScrollBackward,
                actions = {
                    if (view != null) {
                        AppTopBarAction(AppActionIcons.Search, stringResource(R.string.clog_reader_search), onClick = { c.enterSearch() })
                        AppTopBarAction(AppActionIcons.Copy, stringResource(R.string.clog_reader_copy_all), onClick = onCopyAll)
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, top = AppSpacing.s, bottom = AppSpacing.xxl + if (jumpsPossible) JumpClearanceWarm else 0.dp),
            ) {
                if (!state.loaded) return@LazyColumn
                val e = state.entry ?: run { item(key = "missing") { MissingText() }; return@LazyColumn }
                fixed.forEach { f -> item(key = f.name.lowercase()) { Box(Modifier.padding(bottom = AppSpacing.cardGapInGroup)) { FixedItem(f, state, search, c, onBack, onEnableDetail) } } }
                if (view != null) {
                    items(rows, key = { it.key }) { item ->
                        ReaderRowShell(item.pos, item.tocPos, item.divider, item.gapTop, item.gapBottom, item.tocGapBottom) {
                            LogReaderRowContent(item, view, nav, current, c, onCopyMessage, active?.query.orEmpty(), onCopyRawJson) { m ->
                                val tone = when (m.role) {
                                    LogSentRole.USER -> LogPillTone.USER
                                    LogSentRole.ASSISTANT -> LogPillTone.SUCCESS
                                    else -> LogPillTone.NEUTRAL
                                }
                                LogPill(sentRoleLabel(m, e.characterName), tone)
                            }
                        }
                    }
                    if (!c.searching) item(key = "footer") {
                        Text(readerFooterText(view), style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.m))
                    }
                }
            }
            if (jumpsPossible && (listState.canScrollForward || listState.canScrollBackward)) {
                Column(Modifier.align(Alignment.BottomEnd).padding(end = AppSpacing.l, bottom = AppSpacing.l), verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                    JumpButton(Icons.Outlined.VerticalAlignTop, stringResource(R.string.clog_reader_jump_top)) { scope.launch { listState.readerScrollTo(0, reduceMotion) } }
                    JumpButton(Icons.Outlined.VerticalAlignBottom, stringResource(R.string.clog_reader_jump_bottom)) { scope.launch { listState.readerScrollTo((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0), reduceMotion) } }
                }
            }
        }
    }
}

@Composable
private fun SearchTopBar(c: LogReaderControls, nav: List<LogReaderHit>, search: LogReaderSearch?, focus: FocusRequester) {
    Column(Modifier.background(AppTheme.colors.surface.base)) {
        AppTopBar(
            title = stringResource(R.string.slog_entry_open_sent), onBack = { c.exitSearch() }, lifted = false,
            actions = {
                AppTopBarAction(AppActionIcons.ChevronUp, stringResource(R.string.clog_reader_prev_hit), onClick = { c.current = (c.current - 1).mod(nav.size) }, enabled = nav.isNotEmpty())
                AppTopBarAction(AppActionIcons.ChevronDown, stringResource(R.string.clog_reader_next_hit), onClick = { c.current = (c.current + 1).mod(nav.size) }, enabled = nav.isNotEmpty())
            },
        )
        Row(Modifier.fillMaxWidth().padding(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, bottom = AppSpacing.s), verticalAlignment = Alignment.CenterVertically) {
            AppSearchField(c.query, { c.query = it }, stringResource(R.string.clog_reader_search_hint), Modifier.weight(1f).focusRequester(focus), stringResource(R.string.clog_reader_search_clear))
            readerHitCountText(c.query, nav, c.current, search?.capped == true)?.let {
                Spacer(Modifier.width(AppSpacing.s))
                Text(it, style = AppTheme.typography.captionNumeric, color = AppTheme.colors.text.secondary)
            }
        }
    }
}

@Composable
private fun FixedItem(f: LogReaderFixed, state: ContextLogReaderUiState, search: LogReaderSearch?, c: LogReaderControls, onBack: () -> Unit, onEnableDetail: () -> Unit) {
    val e = state.entry ?: return
    val view = state.view
    when (f) {
        LogReaderFixed.CAPTION -> Text(sentCaptionText(e, state.providerLabel), style = AppTheme.typography.caption, color = AppTheme.colors.text.secondary)
        LogReaderFixed.OVERVIEW -> if (view != null) LogCard { LogReaderOverview(view, e, onOpenMap = onBack) }
        LogReaderFixed.CHIPS -> if (view != null) {
            val counts = c.activeSearch(search)?.countsBy(view) ?: view.counts
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                items(readerChipOptions(counts, c.filter), key = { it.name }) { option ->
                    AppChoiceChip(selected = c.filter == option, onClick = { c.filter = option }, label = readerFilterLabel(option, e) + " " + (counts[option] ?: 0))
                }
            }
        }
        LogReaderFixed.ONLY_HITS -> LogCard(contentPadding = PaddingValues(0.dp)) {
            SettingsSwitchRow(stringResource(R.string.clog_reader_only_hits), c.onlyHits, { c.onlyHits = it }, subtitle = stringResource(R.string.clog_reader_only_hits_note))
        }
        LogReaderFixed.ADAPTATION -> LogNotice(LogNoticeTone.INFO) { LogAdaptationNoticeBody(state.adaptation) }
        LogReaderFixed.FALLBACK -> LogNotice(LogNoticeTone.INFO) { Text(stringResource(R.string.clog_reader_fallback), style = AppTheme.typography.secondary, color = AppTheme.colors.status.onInfo) }
        LogReaderFixed.DETAIL_OFF -> LogNotice(LogNoticeTone.INFO) {
            Text(stringResource(R.string.clog_sent_detail_off), style = AppTheme.typography.secondary, color = AppTheme.colors.status.onInfo)
            state.shapeTokens?.let { tk -> Text(stringResource(R.string.clog_sent_stats, e.messageCount, LogTokenFormat.compact(tk)), style = AppTheme.typography.secondary, color = AppTheme.colors.status.onInfo) }
            Spacer(Modifier.height(AppSpacing.s))
            if (state.detailEnabled) Text(stringResource(R.string.logv2_entry_detail_turned_on), style = AppTheme.typography.caption, color = AppTheme.colors.status.onSuccess)
            else AppButton(onClick = onEnableDetail, style = AppButtonStyle.Primary) { Text(stringResource(R.string.slog_entry_turn_on_detail)) }
        }
        LogReaderFixed.SEARCH_EMPTY -> Text(stringResource(R.string.clog_reader_search_empty, c.query.trim()), style = AppTheme.typography.secondary, color = AppTheme.colors.text.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.xl))
    }
}

@Composable
internal fun ReaderRowShell(pos: LogCardPos, tocPos: LogCardPos?, divider: Boolean, gapTop: Boolean, gapBottom: Boolean, tocGapBottom: Boolean = false, content: @Composable () -> Unit) {
    val surface = when (pos) {
        LogCardPos.SINGLE -> Modifier.appCardSurface()
        LogCardPos.TOP -> Modifier.appCardSegmentSurface(CardSegment.Top)
        LogCardPos.MIDDLE -> Modifier.appCardSegmentSurface(CardSegment.Middle)
        LogCardPos.BOTTOM -> Modifier.appCardSegmentSurface(CardSegment.Bottom)
    }
    Column(Modifier.fillMaxWidth().then(surface).padding(horizontal = AppSpacing.cardInset)) {
        if (divider) AppListDivider(startInset = 0.dp)
        if (gapTop) Spacer(Modifier.height(AppSpacing.xs))
        if (tocPos != null) Column(Modifier.fillMaxWidth().clip(readerTocShape(tocPos)).background(AppTheme.colors.surface.sunken)) { content(); if (tocGapBottom) Spacer(Modifier.height(AppSpacing.s)) }
        else content()
        if (gapBottom) Spacer(Modifier.height(AppSpacing.s))
    }
}

@Composable
private fun JumpButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).appCardSurface(raised = true, cornerRadius = 24.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = AppTheme.colors.text.primary)
    }
}
