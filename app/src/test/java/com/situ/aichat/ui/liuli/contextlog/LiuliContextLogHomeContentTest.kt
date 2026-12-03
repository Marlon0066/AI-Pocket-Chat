package com.situ.aichat.ui.liuli.contextlog

import androidx.compose.runtime.Composable
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.contextlog.ContextLogHomeUiState
import com.situ.aichat.ui.contextlog.LogHomeContentCases
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T2-4（状态与日志重构·卷二）：琉璃首页跑与暖陶同一批用例，验证 1:1 功能齐平。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class LiuliContextLogHomeContentTest : LogHomeContentCases() {
    override val skin = AppSkin.LIULI

    @Composable
    override fun Content(
        state: ContextLogHomeUiState,
        onOpenEntry: (Long) -> Unit,
        onSelectTab: (LogHomeTab) -> Unit,
        onSelectFilter: (LogFeedFilter) -> Unit,
        onSetDetailEnabled: (Boolean) -> Unit,
        onPurgeFullText: () -> Unit,
        onClearAll: () -> Unit,
    ) = LiuliContextLogHomeContent(
        state = state,
        onBack = {},
        onOpenEntry = onOpenEntry,
        onOpenApiSettings = {},
        onOpenSaver = {},
        onOpenPerfCollect = {},
        onSelectTab = onSelectTab,
        onSelectFilter = onSelectFilter,
        onSelectCharacter = {},
        onSelectTrendRange = {},
        onSelectTrendDay = {},
        onOpenSearch = {},
        onCloseSearch = {},
        onSearchQueryChange = {},
        onSetDetailEnabled = onSetDetailEnabled,
        onCommitRetention = {},
        onPurgeFullText = onPurgeFullText,
        onClearAll = onClearAll,
    )
}
