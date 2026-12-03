package com.situ.aichat.ui.contextlog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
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
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppChoiceChip
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppSwitch
import com.situ.aichat.ui.designsystem.AppTheme

internal fun LazyListScope.warmSearchItems(
    state: ContextLogHomeUiState,
    onOpenEntry: (Long) -> Unit,
    onSetDetailEnabled: (Boolean) -> Unit,
) {
    val q = state.searchQuery.trim()
    if (q.isEmpty()) return
    if (!state.searchLoading && state.searchResults.isEmpty()) {
        item(key = "search-empty") {
            LogCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    text = if (!state.detailEnabled) stringResource(R.string.logv2_search_empty_detail_off) else stringResource(R.string.logv2_search_empty_no_match, q),
                    style = AppTheme.typography.secondary,
                    color = AppTheme.colors.text.secondary,
                )
                if (!state.detailEnabled) {
                    Spacer(Modifier.height(AppSpacing.s))
                    AppButton(onClick = { onSetDetailEnabled(true) }, style = AppButtonStyle.Primary) {
                        Text(stringResource(R.string.slog_entry_turn_on_detail))
                    }
                }
            }
        }
        return
    }
    items(state.searchResults, key = { "hit-${it.row.id}" }) { hit ->
        LogStripCard(
            failed = !hit.row.isSuccess,
            contentPadding = PaddingValues(AppSpacing.cardInset),
            modifier = Modifier.padding(horizontal = 20.dp),
            onClick = { onOpenEntry(hit.row.id) },
        ) { LogSearchResultCardBody(hit) }
    }
}

internal fun LazyListScope.warmFeedItems(
    state: ContextLogHomeUiState,
    onSelectCharacter: (String?) -> Unit,
    onSelectFilter: (LogFeedFilter) -> Unit,
    onOpenEntry: (Long) -> Unit,
) {
    if (state.feed.characterChips.size >= 2) {
        item(key = "feed-chars") { LogFeedCharacterBar(state.feed.characterChips, state.selectedCharacterKey, onSelectCharacter) }
    }
    item(key = "feed-filters") {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            items(LogFeedFilter.entries, key = { it.name }) { filter ->
                AppChoiceChip(
                    selected = state.feedFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = feedFilterLabel(filter, state.feed.attentionCount),
                )
            }
        }
    }
    if (state.feed.empty) {
        item(key = "feed-empty") {
            Text(
                text = stringResource(if (state.feed.totalCount == 0) R.string.clog_home_empty else R.string.logv2_feed_empty_filtered),
                style = AppTheme.typography.secondary,
                color = AppTheme.colors.text.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = AppSpacing.xl),
            )
        }
        return
    }
    state.feed.groups.forEach { group ->
        item(key = "day-${group.dayKey}") {
            LogFeedDayHeader(group.dayKind, group.items.first().primaryRow.timestampMillis, Modifier.padding(horizontal = 20.dp))
        }
        items(group.items, key = { "feed-${it.primaryRow.id}" }) { item ->
            LogStripCard(
                failed = !item.primaryRow.isSuccess,
                contentPadding = PaddingValues(AppSpacing.cardInset),
                modifier = Modifier.padding(horizontal = 20.dp),
                onClick = { onOpenEntry(item.primaryRow.id) },
            ) { LogFeedCardBody(item) }
        }
    }
}

internal fun LazyListScope.warmHealthItems(
    state: ContextLogHomeUiState,
    onOpenApiSettings: () -> Unit,
    onOpenSaver: () -> Unit,
    onOpenPerfCollect: () -> Unit,
    onSetDetailEnabled: (Boolean) -> Unit,
    onOpenManage: () -> Unit,
) {
    val h = state.health
    item(key = "h-overall") { LogHealthOverallBanner(h, Modifier.padding(horizontal = 20.dp)) }
    item(key = "h-bg") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogHealthPhoneSurvivalContent(h.phoneSurvival) } }
    item(key = "h-mem") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogHealthDeepMemoryContent(h.deepMemory) } }
    item(key = "h-ai") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogHealthAiServiceContent(h.aiService, onOpenApiSettings, onOpenSaver) } }
    item(key = "h-store") {
        LogCard(Modifier.padding(horizontal = 20.dp)) {
            LogHealthStorageContent(h.storage, onSetDetailEnabled, onOpenManage) { c, fn -> AppSwitch(checked = c, onCheckedChange = fn) }
        }
    }
    item(key = "h-perf") { LogHealthPerfEntryRow(onOpenPerfCollect, Modifier.padding(horizontal = 20.dp)) }
}

internal fun LazyListScope.warmTrendItems(
    state: ContextLogHomeUiState,
    onSelectRange: (TrendRange) -> Unit,
    onSelectDay: (Int) -> Unit,
) {
    val t = state.trend
    item(key = "t-head") { LogTrendRangeAndHeadline(state.trendRange, t, onSelectRange, Modifier.padding(horizontal = 20.dp)) }
    if (t.empty) {
        item(key = "t-empty") {
            Text(
                text = stringResource(R.string.clog_trend_empty),
                style = AppTheme.typography.secondary,
                color = AppTheme.colors.text.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = AppSpacing.xl),
            )
        }
        return
    }
    item(key = "t-kpi") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendKpiGrid(t) } }
    item(key = "t-usage") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendUsageChartSection(t.days, state.selectedTrendDayIndex, onSelectDay) } }
    item(key = "t-cache") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendCacheChartSection(t.days, state.selectedTrendDayIndex, onSelectDay) } }
    item(key = "t-scene") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendSceneBreakdownSection(t.sceneBreakdown) } }
    if (t.topCharacters.isNotEmpty()) {
        item(key = "t-chars") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendTopCharactersSection(t.topCharacters) } }
    }
    if (t.models.isNotEmpty()) {
        item(key = "t-models") { LogCard(Modifier.padding(horizontal = 20.dp)) { LogTrendModelsSection(t.models) } }
    }
}
