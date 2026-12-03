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
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.ui.contextlog.LogPageFixtures.at
import com.situ.aichat.ui.contextlog.model.LogDayKind
import com.situ.aichat.ui.contextlog.model.LogFailureView
import com.situ.aichat.ui.contextlog.model.LogFriendlyCopy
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

        // 可跳转到完整上下文阅读器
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
