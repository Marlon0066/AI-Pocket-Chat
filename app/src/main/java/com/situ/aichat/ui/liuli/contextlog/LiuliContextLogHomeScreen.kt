package com.situ.aichat.ui.liuli.contextlog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.notification.NotificationPermission
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.contextlog.ContextLogHomeViewModel
import com.situ.aichat.ui.contextlog.ContextLogHomeUiState
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import com.situ.aichat.ui.contextlog.model.TrendRange
import com.situ.aichat.ui.contextlog.shared.LogDetailBanner
import com.situ.aichat.ui.contextlog.shared.LogManageSheetContent
import com.situ.aichat.ui.contextlog.tabLabel
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppProfileIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliSearchSlot
import com.situ.aichat.ui.liuli.designsystem.LiuliSegmented
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.liuli.designsystem.LiuliSwitch
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageCircleAction
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.work.BackgroundReliability

/** 状态与日志首页（卷二 §4.1·琉璃 2.0 默认脸）：大标题页 + 玻璃搜索槽 + 嵌套在 LiuliPage 内的玻璃管理半屏。 */
@Composable
fun LiuliContextLogHomeScreen(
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
    LiuliContextLogHomeContent(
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
internal fun LiuliContextLogHomeContent(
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
    listState: LazyListState = rememberLazyListState(),
) {
    var bannerDismissed by rememberSaveable { mutableStateOf(false) }
    var showManageSheet by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(state.searchActive) { if (state.searchActive) searchFocus.requestFocus() }
    BackHandler(enabled = state.searchActive) { onCloseSearch() }
    val title = stringResource(R.string.slog_title)
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val collapsedByScroll = rememberLargeTitleCollapsed(listState)

    LiuliPage(
        title = title,
        onBack = if (state.searchActive) onCloseSearch else onBack,
        collapsed = state.searchActive || collapsedByScroll,
        actions = {
            if (!state.searchActive) {
                LiuliPageCircleAction(onOpenSearch, stringResource(R.string.slog_action_search), AppActionIcons.Search)
                LiuliPageCircleAction({ showManageSheet = true }, stringResource(R.string.slog_action_manage), AppProfileIcons.Tune)
            }
        },
        subBar = if (state.searchActive) ({
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                LiuliSearchSlot(
                    value = state.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.slog_search_placeholder),
                    clearContentDescription = stringResource(R.string.slog_search_clear),
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                )
            }
        }) else null,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(
                top = if (state.searchActive) LiuliPageGeometry.compactBar + LiuliPageGeometry.subBar else LiuliPageGeometry.navRow,
                bottom = bottomInset,
            ),
        ) {
            if (state.searchActive) {
                liuliSearchItems(state, onOpenEntry, onSetDetailEnabled)
                return@LazyColumn
            }
            item(key = "large-title") { LiuliLargeTitle(title) }
            item(key = "home-tabs") {
                LiuliSegmented(
                    options = LogHomeTab.entries.toList(),
                    selected = state.tab,
                    label = { tabLabel(it) },
                    onSelect = onSelectTab,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter).padding(bottom = AppSpacing.s),
                )
            }
            item(key = "detail-banner") {
                LogDetailBanner(visible = !state.detailEnabled && !bannerDismissed, onDismiss = { bannerDismissed = true }) {
                    LiuliSwitch(checked = false, onCheckedChange = { if (it) onSetDetailEnabled(true) })
                }
            }
            if (!state.loaded) return@LazyColumn
            when (state.tab) {
                LogHomeTab.FEED -> liuliFeedItems(state, onSelectCharacter, onSelectFilter, onOpenEntry)
                LogHomeTab.HEALTH -> liuliHealthItems(state, onOpenApiSettings, onOpenSaver, onOpenPerfCollect, onSetDetailEnabled) { showManageSheet = true }
                LogHomeTab.TREND -> liuliTrendItems(state, onSelectTrendRange, onSelectTrendDay)
            }
        }

        // PITFALLS §2 #25：LiuliSheetShell 严格置于 LiuliPage 内容层之内，确保穿透 Haze 玻璃采集真实背景！
        if (showManageSheet) {
            LiuliSheetShell(
                onDismissRequest = { showManageSheet = false },
                title = stringResource(R.string.slog_manage_title),
            ) {
                LogManageSheetContent(
                    detailEnabled = state.detailEnabled,
                    retentionCount = state.retentionCount,
                    storedCount = state.storedCount,
                    onSetDetailEnabled = onSetDetailEnabled,
                    onCommitRetention = onCommitRetention,
                    onPurgeFullText = onPurgeFullText,
                    onClearAll = onClearAll,
                    confirmDialogSlot = { dlgTitle, body, confirmText, dismissText, danger, onConfirm, onDismiss ->
                        LiuliDialog(
                            onDismissRequest = onDismiss, title = dlgTitle, body = body,
                            confirmText = confirmText, onConfirm = onConfirm, confirmDanger = danger,
                            dismissText = dismissText, onDismiss = onDismiss,
                        )
                    },
                ) { checked, onChange -> LiuliSwitch(checked = checked, onCheckedChange = onChange) }
            }
        }
    }
}
