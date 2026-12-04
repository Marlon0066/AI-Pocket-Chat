package com.situ.aichat.ui.contextlog

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.diagnostics.CacheBreakKind
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.ui.contextlog.LogPageFixtures.at
import com.situ.aichat.ui.contextlog.model.LogContextMap
import com.situ.aichat.ui.contextlog.model.LogDayKind
import com.situ.aichat.ui.contextlog.model.LogFailureView
import com.situ.aichat.ui.contextlog.model.LogFriendlyCopy
import com.situ.aichat.ui.contextlog.model.LogMapBlock
import com.situ.aichat.ui.contextlog.model.LogMapCut
import com.situ.aichat.ui.contextlog.model.LogMapHistory
import com.situ.aichat.ui.contextlog.model.LogMapLabel
import com.situ.aichat.ui.contextlog.model.LogMapZone
import com.situ.aichat.ui.contextlog.model.LogMapZoneLabel
import com.situ.aichat.ui.contextlog.model.LogMarkerKind
import com.situ.aichat.ui.contextlog.model.LogMarkerLine
import com.situ.aichat.ui.contextlog.model.buildMiniMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-5 / T2-6（状态与日志重构·卷二 §4.5·E6 / E11）：
 * 暖陶与琉璃统一详情页共用用例：成功态/失败态（含一键跳 AI 服务）、JSON 回复渲染结构化字段而非裸 `{...}`、
 * 默认折叠专业详情 → 点击展开后显现技术字段与导出可重放按钮。
 */
internal abstract class LogEntryContentCases : LogPageTestBase() {

    @Composable
    abstract fun Content(
        state: ContextLogEntryUiState,
        onOpenEntry: (Long) -> Unit,
        onOpenSent: (Long) -> Unit,
        onOpenApiSettings: () -> Unit,
        onOpenSaver: () -> Unit,
        onCopyText: (String) -> Unit,
        onCopyDiag: (LogEntryEntity) -> Unit,
        onExportReplay: (LogEntryEntity) -> Unit,
        onEnableDetail: () -> Unit,
    )

    private fun res(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private fun show(state: ContextLogEntryUiState) = host {
        Content(
            state = state,
            onOpenEntry = { events += "entry:$it" },
            onOpenSent = { events += "sent:$it" },
            onOpenApiSettings = { events += "api" },
            onOpenSaver = { events += "saver" },
            onCopyText = { events += "copy:$it" },
            onCopyDiag = { events += "diag:${it.id}" },
            onExportReplay = { events += "export:${it.id}" },
            onEnableDetail = { events += "enableDetail" },
        )
    }

    private fun scrollToText(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))
        compose.waitForIdle()
    }

    @Test
    fun successJsonReply_rendersStructuredCardWithoutRawBraces() {
        val rawJson = """{"mood":"开心","summary":"今天一起散步很轻松"}"""
        val entry = LogPageFixtures.turnEntry.copy(responseContent = rawJson)
        val state = LogPageFixtures.turnState(entry = entry).copy(
            friendlySourceRes = LogFriendlyCopy.sourceLabelRes(entry.source),
        )
        show(state)

        // 可跳转到完整上下文阅读器（已合并至结构卡底部，先滚动确保可见）
        scrollToText(res(R.string.slog_entry_open_sent))
        compose.onNodeWithText(res(R.string.slog_entry_open_sent), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("sent:1"))

        // 滚到 AI 回复区：结构化字段值渲染出来，绝不裸露 raw JSON 大括号串
        scrollToText("今天一起散步很轻松")
        assertTrue(compose.onAllNodesWithText("今天一起散步很轻松", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals("绝不裸露原始 JSON 字符串", 0, count(rawJson))
    }

    @Test
    fun failureState_showsFriendlyCardAndJumpsToApiSettings() {
        val failedEntry = LogPageFixtures.turnEntry.copy(
            isSuccess = false,
            httpStatus = 401,
            errorMessage = "Invalid API key",
            responseContent = null,
        )
        val state = LogPageFixtures.turnState(entry = failedEntry).copy(
            failure = LogFailureView(LlmFailureKind.INVALID_KEY, 401, "Invalid API key", 1, listOf(at(27, 21, 52)), LogDayKind.TODAY),
            friendlyFailureHeadlineRes = R.string.slog_fail_head_invalid_key,
            friendlyFailureActionRes = R.string.slog_fail_act_invalid_key,
        )
        show(state)

        assertEquals(1, count(res(R.string.slog_fail_head_invalid_key)))
        assertEquals(1, count(res(R.string.slog_fail_act_invalid_key)))
        assertTrue(
            "失败态仍回显角色名便于定位",
            compose.onAllNodes(hasText("林晚", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
        )
        compose.onNodeWithText(res(R.string.slog_health_ai_btn_config), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("api"), events)
    }

    @Test
    fun emptyReplyWhenDetailOff_showsOneTapEnableDetailButton() {
        val entry = LogPageFixtures.turnEntry.copy(responseContent = null)
        val state = LogPageFixtures.turnState(entry = entry).copy(detailEnabled = false, replySegments = emptyList())
        show(state)
        scrollToText(res(R.string.slog_entry_turn_on_detail))
        compose.onNodeWithText(res(R.string.slog_entry_turn_on_detail), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("enableDetail"))
    }

    @Test
    fun proDetails_collapsedByDefault_expandRevealsTechFieldsAndExport() {
        val failedEntry = LogPageFixtures.turnEntry.copy(
            httpStatus = 429,
            errorMessage = "rate_limit_exceeded",
        )
        val state = LogPageFixtures.turnState(entry = failedEntry)
        show(state)

        // 默认收起：看不到导出钮与原始错误
        assertEquals(0, count(res(R.string.clog_export_replay)))

        val expandLabel = res(R.string.slog_pro_expand)
        scrollToText(expandLabel)
        compose.onNode(hasText(expandLabel, substring = true), useUnmergedTree = true).performClick()
        compose.waitForIdle()

        scrollToText(res(R.string.clog_export_replay))
        assertTrue(compose.onAllNodes(hasText("429", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText(res(R.string.clog_export_replay), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("export:1"))
    }

    @Test
    fun simpleTwoBlockCall_hidesZoneHeadersAndLegend_andOpensSent() {
        val simpleMap = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                LogMapBlock(LogMapZone.PREFIX, emptyList(), 0, LogMapLabel.SYSTEM_PROMPT, 489, false, false, 24),
                LogMapZoneLabel(LogMapZone.HISTORY),
                LogMapHistory(1, 407, 24, emptyList(), emptyList(), 0),
            ),
            note = CacheBreakKind.NO_PREVIOUS,
            segmentsPurged = false,
            totalTokens = 896,
        )
        val state = LogPageFixtures.turnState(comparison = LogPageFixtures.comparison(CacheBreakKind.NO_PREVIOUS, prev = null)).copy(
            isTurn = false,
            map = simpleMap,
            miniMap = buildMiniMap(simpleMap),
        )
        show(state)

        scrollToText("共 896 tk")
        assertEquals(1, count("共 896 tk"))
        assertEquals(1, count("2 部分构成"))
        assertEquals(1, count("489 tk"))
        assertEquals(1, count("55%"))
        assertEquals(1, count("407 tk"))
        assertEquals(1, count("45%"))
        assertEquals(0, count(res(R.string.clog_zone_prefix)))
        assertEquals(0, count(res(R.string.clog_legend_prefix)))
        assertEquals(0, count(res(R.string.clog_cut_body_no_previous)))

        scrollToText(res(R.string.slog_entry_open_sent))
        compose.onNodeWithText(res(R.string.slog_entry_open_sent), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("sent:1"))
    }

    @Test
    fun healthyMainTurn_showsGreenCutAndCollapsibleTimeMarkers() {
        val markers = listOf(
            LogMarkerLine("今天 21:40", "距离上条消息过去了约 12 分钟", LogMarkerKind.PAUSE),
            LogMarkerLine("今天 21:52", null, LogMarkerKind.TICK),
        )
        val map = LogContextMap(
            items = listOf(
                LogMapZoneLabel(LogMapZone.PREFIX),
                LogMapBlock(LogMapZone.PREFIX, listOf("核心规则", "人物设定"), 5, null, 600, false, false, 24),
                LogMapZoneLabel(LogMapZone.HISTORY),
                LogMapHistory(12, 1200, 48, listOf(0.2f, 0.8f), markers, moreMarkers = 3),
                LogMapCut(CacheBreakKind.TAIL, null, at(27, 21, 31), 120),
                LogMapZoneLabel(LogMapZone.TAIL),
                LogMapBlock(LogMapZone.TAIL, listOf("末尾指令"), 0, null, 120, false, false, 24),
            ),
            note = null,
            segmentsPurged = false,
            totalTokens = 1920,
        )
        val state = LogPageFixtures.turnState().copy(map = map, miniMap = buildMiniMap(map))
        show(state)

        scrollToText(res(R.string.clog_zone_prefix))
        assertEquals(1, count(res(R.string.clog_zone_prefix)))
        // 图例与区头共用「聊天记录」文案，完整态恰现 2 处（图例 1 + 区头 1）
        assertEquals(2, count(res(R.string.clog_zone_history)))
        assertEquals(1, count(res(R.string.logv2_map_status_tail_only)))
        scrollToText(res(R.string.logv2_map_cut_ok_title))
        assertEquals(1, count(res(R.string.logv2_map_cut_ok_title)))
        assertEquals(1, count(res(R.string.clog_zone_tail)))

        val toggleText = RuntimeEnvironment.getApplication().getString(R.string.logv2_map_markers_toggle, 5)
        scrollToText(toggleText)
        assertEquals(0, compose.onAllNodes(hasText("距离上条消息过去了约 12 分钟", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)

        compose.onNodeWithText(toggleText, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        scrollToText("还有 3")
        assertTrue(compose.onAllNodes(hasText("距离上条消息过去了约 12 分钟", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasText("还有 3", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        scrollToText(toggleText)
        compose.onNodeWithText(toggleText, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasText("距离上条消息过去了约 12 分钟", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun abnormalBreakWithoutSaver_showsBrokenCutAndEnableSaverAction() {
        val comparison = LogPageFixtures.comparison(CacheBreakKind.SYSTEM_PROMPT, module = "人设", cached = 200, total = 630)
        val state = LogPageFixtures.turnState(comparison = comparison).copy(cacheSaverEnabled = false)
        show(state)

        scrollToText(res(R.string.logv2_map_status_broken))
        assertEquals(1, count(res(R.string.logv2_map_status_broken)))
        scrollToText(res(R.string.clog_cut_title))
        assertEquals(1, count(res(R.string.clog_cut_title)))

        scrollToText(res(R.string.logv2_entry_enable_saver))
        compose.onNodeWithText(res(R.string.logv2_entry_enable_saver), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("saver"))
    }

    @Test
    fun missingOrEmptyMap_showsOldFallbackAndKeepsOpenSentWithoutSaver() {
        val brokenComp = LogPageFixtures.comparison(CacheBreakKind.SYSTEM_PROMPT, module = "人设")
        val state = LogPageFixtures.turnState(comparison = brokenComp).copy(
            map = null,
            miniMap = null,
            cacheSaverEnabled = false,
        )
        show(state)

        scrollToText(res(R.string.clog_map_old))
        assertEquals(1, count(res(R.string.slog_entry_brain_title)))
        assertEquals(1, count(res(R.string.clog_map_old)))
        assertEquals(0, count(res(R.string.logv2_entry_enable_saver)))

        scrollToText(res(R.string.slog_entry_open_sent))
        compose.onNodeWithText(res(R.string.slog_entry_open_sent), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("sent:1"))
    }

    @Test
    fun emptyShapeMap_degradesToOldFallbackAndHidesSaver() {
        val emptyMap = LogContextMap(items = emptyList(), note = CacheBreakKind.NO_DATA, segmentsPurged = false, totalTokens = 0)
        val brokenComp = LogPageFixtures.comparison(CacheBreakKind.SYSTEM_PROMPT, module = "人设")
        val state = LogPageFixtures.turnState(comparison = brokenComp).copy(
            map = emptyMap,
            miniMap = buildMiniMap(emptyMap),
            cacheSaverEnabled = false,
        )
        show(state)

        scrollToText(res(R.string.clog_map_old))
        assertEquals(1, count(res(R.string.slog_entry_brain_title)))
        assertEquals(1, count(res(R.string.clog_map_old)))
        assertEquals(0, count(res(R.string.logv2_entry_enable_saver)))

        scrollToText(res(R.string.slog_entry_open_sent))
        compose.onNodeWithText(res(R.string.slog_entry_open_sent), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(events.contains("sent:1"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class ContextLogEntryContentTest : LogEntryContentCases() {
    override val skin = AppSkin.CLAY

    @Composable
    override fun Content(
        state: ContextLogEntryUiState,
        onOpenEntry: (Long) -> Unit,
        onOpenSent: (Long) -> Unit,
        onOpenApiSettings: () -> Unit,
        onOpenSaver: () -> Unit,
        onCopyText: (String) -> Unit,
        onCopyDiag: (LogEntryEntity) -> Unit,
        onExportReplay: (LogEntryEntity) -> Unit,
        onEnableDetail: () -> Unit,
    ) = ContextLogEntryContent(
        state = state,
        onBack = {},
        onOpenEntry = onOpenEntry,
        onOpenSent = onOpenSent,
        onOpenApiSettings = onOpenApiSettings,
        onOpenSaver = onOpenSaver,
        onCopyText = onCopyText,
        onCopyDiag = onCopyDiag,
        onExportReplay = onExportReplay,
        onEnableDetail = onEnableDetail,
    )
}
