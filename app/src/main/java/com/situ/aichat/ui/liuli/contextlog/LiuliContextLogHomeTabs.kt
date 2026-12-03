package com.situ.aichat.ui.liuli.contextlog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.situ.aichat.R
import com.situ.aichat.ui.contextlog.ContextLogHomeUiState
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.TrendRange
import com.situ.aichat.ui.contextlog.shared.LogFeedCardBody
import com.situ.aichat.ui.contextlog.shared.LogFeedCharacterBar
import com.situ.aichat.ui.contextlog.shared.LogFeedDayHeader
import com.situ.aichat.ui.contextlog.shared.LogHealthAiServiceContent
import com.situ.aichat.ui.contextlog.shared.LogHealthDeepMemoryContent
import com.situ.aichat.ui.contextlog.shared.LogHealthOverallBanner
import com.situ.aichat.ui.contextlog.shared.LogHealthPerfEntryRow
import com.situ.aichat.ui.contextlog.shared.LogHealthPhoneSurvivalContent
import com.situ.aichat.ui.contextlog.shared.LogHealthStorageContent
import com.situ.aichat.ui.contextlog.shared.LogSearchResultCardBody
import com.situ.aichat.ui.contextlog.shared.LogTrendCacheChartSection
import com.situ.aichat.ui.contextlog.shared.LogTrendKpiGrid
import com.situ.aichat.ui.contextlog.shared.LogTrendModelsSection
import com.situ.aichat.ui.contextlog.shared.LogTrendRangeAndHeadline
import com.situ.aichat.ui.contextlog.shared.LogTrendSceneBreakdownSection
import com.situ.aichat.ui.contextlog.shared.LogTrendTopCharactersSection
import com.situ.aichat.ui.contextlog.shared.LogTrendUsageChartSection
import com.situ.aichat.ui.contextlog.shared.feedFilterLabel
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliSwitch
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry

internal fun LazyListScope.liuliSearchItems(
    state: ContextLogHomeUiState,
    onOpenEntry: (Long) -> Unit,
    onSetDetailEnabled: (Boolean) -> Unit,
) {
    val q = state.searchQuery.trim()
    if (q.isEmpty()) return
    if (!state.searchLoading && state.searchResults.isEmpty()) {
        item(key = "search-empty") {
            LiuliGroup(Modifier.padding(horizontal = LiuliPageGeometry.gutter)) {
                LiuliLogFreeRow(first = true) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            if (!state.detailEnabled) stringResource(R.string.logv2_search_empty_detail_off) else stringResource(R.string.logv2_search_empty_no_match, q),
                            style = AppTypography.secondary,
                            color = AppTheme.colors.text.secondary,
                        )
                        if (!state.detailEnabled) {
                            Spacer(Modifier.height(AppSpacing.s))
                            LiuliButton(onClick = { onSetDetailEnabled(true) }, style = LiuliButtonStyle.Prominent) {
                                Text(stringResource(R.string.slog_entry_turn_on_detail))
                            }
                        }
                    }
                }
            }
        }
        return
    }
    items(state.searchResults, key = { "hit-${it.row.id}" }) { hit ->
        LiuliLogCard(
            failed = !hit.row.isSuccess,
            contentPadding = PaddingValues(AppSpacing.cardInset),
            modifier = Modifier.padding(bottom = LiuliLogItemGap),
            onClick = { onOpenEntry(hit.row.id) },
        ) { LogSearchResultCardBody(hit) }
    }
}

internal fun LazyListScope.liuliFeedItems(
    state: ContextLogHomeUiState,
    onSelectCharacter: (String?) -> Unit,
    onSelectFilter: (LogFeedFilter) -> Unit,
    onOpenEntry: (Long) -> Unit,
) {
    if (state.feed.characterChips.size >= 2) {
        item(key = "feed-chars") {
            LogFeedCharacterBar(state.feed.characterChips, state.selectedCharacterKey, onSelectCharacter, Modifier.padding(bottom = AppSpacing.xs))
        }
    }
    item(key = "feed-filters") {
        LiuliLogChipRow(
            options = LogFeedFilter.entries.toList(),
            selected = { it == state.feedFilter },
            label = { feedFilterLabel(it, state.feed.attentionCount) },
            onSelect = onSelectFilter,
            modifier = Modifier.padding(bottom = AppSpacing.m),
        )
    }
    if (state.feed.empty) {
        item(key = "feed-empty") {
            Text(
                text = stringResource(if (state.feed.totalCount == 0) R.string.clog_home_empty else R.string.logv2_feed_empty_filtered),
                style = AppTypography.secondary,
                color = AppTheme.colors.text.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter, vertical = AppSpacing.xl),
            )
        }
        return
    }
    state.feed.groups.forEach { group ->
        item(key = "day-${group.dayKey}") {
            LogFeedDayHeader(
                group.dayKind,
                group.items.first().primaryRow.timestampMillis,
                Modifier.padding(horizontal = LiuliPageGeometry.gutter).padding(top = AppSpacing.xs, bottom = AppSpacing.s),
            )
        }
        items(group.items, key = { "feed-${it.primaryRow.id}" }) { item ->
            LiuliLogCard(
                failed = !item.primaryRow.isSuccess,
                contentPadding = PaddingValues(AppSpacing.cardInset),
                modifier = Modifier.padding(bottom = LiuliLogItemGap),
                onClick = { onOpenEntry(item.primaryRow.id) },
            ) { LogFeedCardBody(item) }
        }
    }
}

/** 琉璃体检段：每个模块包在独立 LiuliGroup（自带 bottom=24dp，外层 LazyColumn 零 spacedBy·PITFALLS §2 #23）。 */
internal fun LazyListScope.liuliHealthItems(
    state: ContextLogHomeUiState,
    onOpenApiSettings: () -> Unit,
    onOpenSaver: () -> Unit,
    onOpenPerfCollect: () -> Unit,
    onSetDetailEnabled: (Boolean) -> Unit,
    onOpenManage: () -> Unit,
) {
    val h = state.health
    val g = Modifier.padding(horizontal = LiuliPageGeometry.gutter)
    item(key = "h-overall") { LogHealthOverallBanner(h, g.padding(bottom = AppSpacing.m)) }
    item(key = "h-bg") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogHealthPhoneSurvivalContent(h.phoneSurvival) } } } }
    item(key = "h-mem") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogHealthDeepMemoryContent(h.deepMemory) } } } }
    item(key = "h-ai") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogHealthAiServiceContent(h.aiService, onOpenApiSettings, onOpenSaver) } } } }
    item(key = "h-store") {
        LiuliGroup(g) {
            LiuliLogFreeRow(first = true) {
                Column(Modifier.fillMaxWidth()) {
                    LogHealthStorageContent(h.storage, onSetDetailEnabled, onOpenManage) { c, fn -> LiuliSwitch(checked = c, onCheckedChange = fn) }
                }
            }
        }
    }
    item(key = "h-perf") { LogHealthPerfEntryRow(onOpenPerfCollect, g) }
}

internal fun LazyListScope.liuliTrendItems(
    state: ContextLogHomeUiState,
    onSelectRange: (TrendRange) -> Unit,
    onSelectDay: (Int) -> Unit,
) {
    val t = state.trend
    val g = Modifier.padding(horizontal = LiuliPageGeometry.gutter)
    item(key = "t-head") { LogTrendRangeAndHeadline(state.trendRange, t, onSelectRange, g.padding(bottom = AppSpacing.m)) }
    if (t.empty) {
        item(key = "t-empty") {
            Text(
                text = stringResource(R.string.clog_trend_empty),
                style = AppTypography.secondary,
                color = AppTheme.colors.text.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter, vertical = AppSpacing.xl),
            )
        }
        return
    }
    item(key = "t-kpi") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendKpiGrid(t) } } } }
    item(key = "t-usage") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendUsageChartSection(t.days, state.selectedTrendDayIndex, onSelectDay) } } } }
    item(key = "t-cache") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendCacheChartSection(t.days, state.selectedTrendDayIndex, onSelectDay) } } } }
    item(key = "t-scene") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendSceneBreakdownSection(t.sceneBreakdown) } } } }
    if (t.topCharacters.isNotEmpty()) {
        item(key = "t-chars") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendTopCharactersSection(t.topCharacters) } } } }
    }
    if (t.models.isNotEmpty()) {
        item(key = "t-models") { LiuliGroup(g) { LiuliLogFreeRow(first = true) { Column(Modifier.fillMaxWidth()) { LogTrendModelsSection(t.models) } } } }
    }
}
