package com.situ.aichat.ui.contextlog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.notification.NotificationPermission
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import com.situ.aichat.ui.contextlog.model.TrendRange
import com.situ.aichat.ui.contextlog.shared.LogDetailBanner
import com.situ.aichat.ui.contextlog.shared.LogManageSheetContent
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppProfileIcons
import com.situ.aichat.ui.designsystem.AppSearchField
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppSwitch
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTopBarAction
import com.situ.aichat.work.BackgroundReliability

/** 状态与日志首页（卷二 §4.1·暖陶）：三段（动态 / 体检 / 趋势）+ 搜索 + 页内记录管理半屏弹层。 */
@Composable
fun ContextLogHomeScreen(
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenApiSettings: () -> Unit = {},
    onOpenSaver: () -> Unit = {},
    onOpenPerfCollect: () -> Unit = {},
    viewModel: ContextLogHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val refresh = {
            viewModel.refreshSystemHealth(
                isBatteryExempt = BackgroundReliability.isIgnoringBatteryOptimizations(context),
                notificationsGranted = NotificationPermission.isGranted(context),
            )
        }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    ContextLogHomeContent(
        state = state,
        onBack = onBack,
        onOpenEntry = onOpenEntry,
        onOpenApiSettings = onOpenApiSettings,
        onOpenSaver = onOpenSaver,
        onOpenPerfCollect = onOpenPerfCollect,
        onSelectTab = viewModel::selectTab,
        onSelectFilter = viewModel::setFeedFilter,
        onSelectCharacter = viewModel::selectCharacter,
        onSelectTrendRange = viewModel::setTrendRange,
        onSelectTrendDay = viewModel::selectTrendDay,
        onOpenSearch = viewModel::openSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::setSearchQuery,
        onSetDetailEnabled = viewModel::setDetailEnabled,
        onCommitRetention = viewModel::setRetentionCount,
        onPurgeFullText = viewModel::purgeFullText,
        onClearAll = viewModel::clearAll,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContextLogHomeContent(
    state: ContextLogHomeUiState,
    onBack: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenApiSettings: () -> Unit,
    onOpenSaver: () -> Unit,
    onOpenPerfCollect: () -> Unit,
    onSelectTab: (LogHomeTab) -> Unit,
    onSelectFilter: (LogFeedFilter) -> Unit,
    onSelectCharacter: (String?) -> Unit,
    onSelectTrendRange: (TrendRange) -> Unit,
    onSelectTrendDay: (Int) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSetDetailEnabled: (Boolean) -> Unit,
    onCommitRetention: (Int) -> Unit,
    onPurgeFullText: () -> Unit,
    onClearAll: () -> Unit,
) {
    val listState = rememberLazyListState()
    var bannerDismissed by rememberSaveable { mutableStateOf(false) }
    var showManageSheet by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(state.searchActive) { if (state.searchActive) searchFocus.requestFocus() }
    BackHandler(enabled = state.searchActive) { onCloseSearch() }

    Scaffold(
        containerColor = AppTheme.colors.surface.base,
        topBar = {
            if (state.searchActive) {
                Column {
                    AppTopBar(title = stringResource(R.string.slog_title), onBack = onCloseSearch, lifted = false)
                    AppSearchField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.slog_search_placeholder),
                        clearContentDescription = stringResource(R.string.slog_search_clear),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = AppSpacing.xs).focusRequester(searchFocus),
                    )
                }
            } else {
                AppTopBar(
                    title = stringResource(R.string.slog_title),
                    onBack = onBack,
                    lifted = listState.canScrollBackward,
                    actions = {
                        AppTopBarAction(AppActionIcons.Search, stringResource(R.string.slog_action_search), onClick = onOpenSearch)
                        AppTopBarAction(AppProfileIcons.Tune, stringResource(R.string.slog_action_manage), onClick = { showManageSheet = true })
                    },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(top = AppSpacing.s, bottom = AppSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.m),
        ) {
            if (state.searchActive) {
                warmSearchItems(state, onOpenEntry, onSetDetailEnabled)
                return@LazyColumn
            }
            item(key = "home-tabs") {
                AppSegmentedControl(
                    options = LogHomeTab.entries.toList(),
                    selected = state.tab,
                    onSelect = onSelectTab,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                ) { tabLabel(it) }
            }
            item(key = "detail-banner") {
                LogDetailBanner(visible = !state.detailEnabled && !bannerDismissed, onDismiss = { bannerDismissed = true }) {
                    AppSwitch(checked = false, onCheckedChange = { if (it) onSetDetailEnabled(true) })
                }
            }
            if (!state.loaded) return@LazyColumn
            when (state.tab) {
                LogHomeTab.FEED -> warmFeedItems(state, onSelectCharacter, onSelectFilter, onOpenEntry)
                LogHomeTab.HEALTH -> warmHealthItems(state, onOpenApiSettings, onOpenSaver, onOpenPerfCollect, onSetDetailEnabled) { showManageSheet = true }
                LogHomeTab.TREND -> warmTrendItems(state, onSelectTrendRange, onSelectTrendDay)
            }
        }
    }

    if (showManageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showManageSheet = false },
            containerColor = AppTheme.colors.surface.raised,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            LogManageSheetContent(
                detailEnabled = state.detailEnabled,
                retentionCount = state.retentionCount,
                storedCount = state.storedCount,
                onSetDetailEnabled = onSetDetailEnabled,
                onCommitRetention = onCommitRetention,
                onPurgeFullText = onPurgeFullText,
                onClearAll = onClearAll,
            ) { checked, onChange -> AppSwitch(checked = checked, onCheckedChange = onChange) }
        }
    }
}

@Composable
internal fun tabLabel(tab: LogHomeTab): String = stringResource(
    when (tab) {
        LogHomeTab.FEED -> R.string.slog_tab_feed
        LogHomeTab.HEALTH -> R.string.slog_tab_health
        LogHomeTab.TREND -> R.string.slog_tab_trend
    },
)
