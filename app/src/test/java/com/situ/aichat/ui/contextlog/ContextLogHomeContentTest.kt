package com.situ.aichat.ui.contextlog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.LogDailyStatEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.diagnostics.BgWorkHealthSnapshot
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.ui.contextlog.LogPageFixtures.at
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import com.situ.aichat.ui.contextlog.model.TrendRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-3 / T2-4（状态与日志重构·卷二 §4.1–§4.4·E1 / E8）：
 * 暖陶与琉璃首页共用用例：三段切换（动态 / 体检 / 趋势）、顶部详录关闭条切换开关与点 × 隐藏、
 * 搜索空态详录关一键开启、管理半屏弹层二次确认（清空全文 / 全部清空）。
 */
internal abstract class LogHomeContentCases : LogPageTestBase() {

    @Composable
    abstract fun Content(
        state: ContextLogHomeUiState,
        onOpenEntry: (Long) -> Unit,
        onSelectTab: (LogHomeTab) -> Unit,
        onSelectFilter: (LogFeedFilter) -> Unit,
        onSetDetailEnabled: (Boolean) -> Unit,
        onPurgeFullText: () -> Unit,
        onClearAll: () -> Unit,
    )

    private fun res(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private fun sampleState(
        tab: LogHomeTab = LogHomeTab.FEED,
        detailEnabled: Boolean = false,
        searchActive: Boolean = false,
        searchQuery: String = "",
        rows: List<LogListRow> = listOf(
            LogListRow(
                id = 11, timestampMillis = at(27, 21, 50), characterName = "林晚", modelName = "deepseek-chat",
                isSuccess = true, source = LogSource.CHAT, messageCount = 8, durationMillis = 1_500,
                cacheHitTokens = 800, cacheMissTokens = 200,
            ),
            LogListRow(
                id = 12, timestampMillis = at(27, 21, 51), characterName = "林晚", modelName = "deepseek-chat",
                isSuccess = false, source = LogSource.DIARY_GENERATION, failureKind = "network",
            ),
        ),
    ): ContextLogHomeUiState {
        val today = "2026-09-27"
        val stats = listOf(
            LogDailyStatEntity(today, "deepseek-chat", LogSource.CHAT, calls = 5, failures = 0, promptTokens = 1000, completionTokens = 200, cacheHitTokens = 800, cacheMissTokens = 200),
        )
        return buildUnifiedHomeUiState(
            rows = rows,
            stats = stats,
            characters = emptyList(),
            settings = AppSettings(logDetailEnabled = detailEnabled, logRetentionCount = 200),
            activeConfigLabel = "DeepSeek · deepseek-chat",
            embedderState = TextEmbedder.LoadState.NOT_ATTEMPTED,
            systemEnv = SystemEnvState(isBatteryExempt = true, notificationsGranted = true),
            rememberedRaw = tab.raw,
            tabOverride = tab,
            feedFilter = LogFeedFilter.ALL,
            selectedCharacterKey = null,
            trendRange = TrendRange.WEEK,
            selectedTrendDayIndex = -1,
            searchActive = searchActive,
            searchQuery = searchQuery,
            searchLoading = false,
            searchResults = emptyList(),
            todayKey = today,
            nowMillis = at(27, 22, 0),
            zone = LogPageFixtures.zone,
        )
    }

    private fun show(initial: ContextLogHomeUiState) = host {
        var state by remember { mutableStateOf(initial) }
        Content(
            state = state,
            onOpenEntry = { events += "entry:$it" },
            onSelectTab = { next ->
                events += "tab:${next.raw}"
                state = state.copy(tab = next)
            },
            onSelectFilter = { f ->
                events += "filter:${f.name}"
                state = state.copy(feedFilter = f)
            },
            onSetDetailEnabled = { on ->
                events += "detail:$on"
                state = state.copy(detailEnabled = on)
            },
            onPurgeFullText = { events += "purge" },
            onClearAll = { events += "clear" },
        )
    }

    @Test
    fun tabs_switchBetweenFeedHealthAndTrend() {
        show(sampleState(tab = LogHomeTab.FEED, detailEnabled = true))
        assertTrue("动态流默认渲染记录", compose.onAllNodes(hasText("林晚", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithText(res(R.string.slog_tab_health), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("tab:health"))
        assertTrue("体检段显示后台模块", compose.onAllNodesWithText(res(R.string.slog_health_bg_title), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithText(res(R.string.slog_tab_trend), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("tab:trend"))
        assertTrue("趋势段显示近 7 天", compose.onAllNodesWithText(res(R.string.slog_trend_range_7d), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun detailBanner_toggleAndDismiss() {
        show(sampleState(detailEnabled = false))
        val bannerTitle = res(R.string.slog_detail_banner_title)
        assertEquals(1, count(bannerTitle))

        // 点关闭钮 × → 隐藏横幅
        compose.onNodeWithContentDescription(res(R.string.slog_detail_banner_dismiss)).performClick()
        compose.waitForIdle()
        assertEquals(0, count(bannerTitle))
    }

    @Test
    fun detailBanner_switchEnablesDetail() {
        show(sampleState(detailEnabled = false))
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("detail:true"))
    }

    @Test
    fun searchEmpty_detailOffShowsOneTapEnable() {
        show(sampleState(detailEnabled = false, searchActive = true, searchQuery = "猫咪"))
        assertEquals(1, count(res(R.string.logv2_search_empty_detail_off)))
        compose.onNodeWithText(res(R.string.slog_entry_turn_on_detail), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("detail:true"))
    }

    @Test
    fun manageSheet_doubleConfirmClearAll() {
        show(sampleState(detailEnabled = true))
        compose.onNodeWithContentDescription(res(R.string.slog_action_manage)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(res(R.string.slog_manage_clear_title), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        // 二次确认框弹出前不触发清空
        assertTrue(events.none { it == "clear" })
        compose.onNodeWithText(res(R.string.slog_manage_confirm_clear), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("clear"))
    }

    @Test
    fun healthTab_failedToInspect_showsInspectFailedInsteadOfOk() {
        val base = sampleState(tab = LogHomeTab.HEALTH, detailEnabled = true)
        val broken = base.copy(
            health = base.health.copy(
                phoneSurvival = base.health.phoneSurvival.copy(
                    bgSnapshot = BgWorkHealthSnapshot(failedToInspect = true),
                ),
            ),
        )
        show(broken)
        assertEquals(1, count(res(R.string.logv2_health_bg_sched_inspect_failed)))
        assertEquals(0, count(res(R.string.slog_health_bg_sched_ok)))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class ContextLogHomeContentTest : LogHomeContentCases() {
    override val skin = AppSkin.CLAY

    @Composable
    override fun Content(
        state: ContextLogHomeUiState,
        onOpenEntry: (Long) -> Unit,
        onSelectTab: (LogHomeTab) -> Unit,
        onSelectFilter: (LogFeedFilter) -> Unit,
        onSetDetailEnabled: (Boolean) -> Unit,
        onPurgeFullText: () -> Unit,
        onClearAll: () -> Unit,
    ) = ContextLogHomeContent(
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
