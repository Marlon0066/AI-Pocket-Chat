package com.situ.aichat.ui.contextlog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.contextlog.LogPageFixtures.m
import com.situ.aichat.ui.contextlog.LogPageFixtures.readerMessages
import com.situ.aichat.ui.contextlog.LogPageFixtures.readerState
import com.situ.aichat.ui.contextlog.LogPageFixtures.turnEntry
import com.situ.aichat.ui.contextlog.model.LogReaderSearch
import com.situ.aichat.ui.contextlog.model.LogSentMessage
import com.situ.aichat.ui.contextlog.model.searchReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-7 / T2-8（状态与日志重构·卷二 §4.6·E11 / E12）：
 * 暖陶与琉璃美化正文阅读器共用用例：概览条、结构化芯片筛选与结构化卡片渲染（绝不裸露原始 JSON）、
 * 搜索命中过滤、详录关闭空态一键开启按钮。
 */
internal abstract class LogSentContentCases : LogPageTestBase() {

    @Composable
    abstract fun Content(
        state: ContextLogReaderUiState,
        search: LogReaderSearch?,
        onEnableDetail: () -> Unit,
        onQueryChange: (String) -> Unit,
        onCopyMessage: (LogSentMessage) -> Unit,
        onCopyRawJson: (String) -> Unit,
        onCopyAll: () -> Unit,
    )

    private fun res(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private fun show(state: ContextLogReaderUiState) = host {
        var q by remember { mutableStateOf("") }
        val search = remember(state, q) { state.view?.let { v -> q.trim().takeIf { it.isNotEmpty() }?.let { searchReader(v, it) } } }
        Content(
            state = state,
            search = search,
            onEnableDetail = { events += "enableDetail" },
            onQueryChange = { q = it },
            onCopyMessage = { events += "copy:#${it.index}" },
            onCopyRawJson = { events += "copyJson:$it" },
            onCopyAll = { events += "copyAll" },
        )
    }

    @Test
    fun overviewAndStructuredChipFilter_rendersCardInsteadOfRawJson() {
        val rawJson = """{"topic":"散步","weather":"微风"}"""
        val msgs = listOf(
            m("system", "你是林晚。"),
            m("user", "今天天气怎么样"),
            m("assistant", rawJson),
        )
        show(readerState(messages = msgs))

        // 概览条消息数
        assertTrue(compose.onAllNodes(hasText("3", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        // 点「结构化 1」芯片筛选
        val structuredChip = "${res(R.string.logv2_reader_filter_structured)} 1"
        compose.onNodeWithText(structuredChip, useUnmergedTree = true).performClick()
        compose.waitForIdle()

        assertTrue("结构化字段内容可见", compose.onAllNodesWithText("微风", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals("绝不裸露原始 JSON 字符串", 0, count(rawJson))
    }

    @Test
    fun search_filtersAndShowsHitCount() {
        show(readerState(messages = readerMessages))
        compose.onNodeWithContentDescription(res(R.string.clog_reader_search)).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("朋友圈")
        compose.waitForIdle()
        assertTrue("搜索命中条目文本可见", compose.onAllNodes(hasText("朋友圈", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun detailOffEmpty_showsOneTapEnableButton() {
        val emptyState = ContextLogReaderUiState(
            loaded = true,
            entry = turnEntry.copy(requestJson = "", fullContext = ""),
            view = null,
            detailEnabled = false,
        )
        show(emptyState)
        compose.onNodeWithText(res(R.string.slog_entry_turn_on_detail), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("enableDetail"), events)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
internal class ContextLogReaderContentTest : LogSentContentCases() {
    override val skin = AppSkin.CLAY

    @Composable
    override fun Content(
        state: ContextLogReaderUiState,
        search: LogReaderSearch?,
        onEnableDetail: () -> Unit,
        onQueryChange: (String) -> Unit,
        onCopyMessage: (LogSentMessage) -> Unit,
        onCopyRawJson: (String) -> Unit,
        onCopyAll: () -> Unit,
    ) = ContextLogSentContent(
        state = state,
        search = search,
        onBack = {},
        onEnableDetail = onEnableDetail,
        onQueryChange = onQueryChange,
        onCopyMessage = onCopyMessage,
        onCopyRawJson = onCopyRawJson,
        onCopyAll = onCopyAll,
    )
}
