package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.R
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.diagnostics.LogSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-2（状态与日志重构·卷一 §7）：
 * 锁定 38 来源互斥 4 场景分组（6+14+8+10=38）、38 来源文案全覆盖、6 工具友好名与 8 类失败文案映射。
 */
class LogFriendlyCopyTest {

    @Test
    fun sceneGroups_areMutuallyDisjointAndCoverAll39Sources() {
        assertEquals(6, LogSceneGroup.CHAT_AND_VOICE.sources.size)
        assertEquals(14, LogSceneGroup.MEMORY_AND_ANALYSIS.sources.size)
        assertEquals(9, LogSceneGroup.CREATION_AND_LIFE.sources.size)
        assertEquals(10, LogSceneGroup.WORLD_AND_SYSTEM.sources.size)

        val seen = mutableSetOf<String>()
        for (group in LogSceneGroup.entries) {
            for (source in group.sources) {
                assertTrue("来源 $source 重复出现在多个分组中", seen.add(source))
            }
        }
        assertEquals("四组合计必须等于 39", 39, seen.size)
        assertEquals("四组并集必须与 LogSource.ALL 完全一致", LogSource.ALL.toSet(), seen)
        assertEquals(LogSceneGroup.WORLD_AND_SYSTEM, LogSceneGroup.ofSource("未来未知来源"))
    }

    @Test
    fun sourceLabels_coverAll39SourcesWithNonZeroStringRes() {
        assertEquals(39, LogSource.ALL.size)
        for (source in LogSource.ALL) {
            val res = LogFriendlyCopy.sourceLabelRes(source)
            assertNotNull("来源 $source 缺少友好名称映射", res)
            assertNotEquals(0, res!!)
        }
        assertNull(LogFriendlyCopy.sourceLabelRes("未知来源"))
        assertEquals(R.string.slog_src_story_archive, LogFriendlyCopy.sourceLabelRes(LogSource.STORY_ARCHIVE))
    }

    @Test
    fun toolLabels_coverAll8RealToolsAndReturnNullForUnknown() {
        val realTools = listOf(
            "record_promise",
            "resolve_promise",
            "propose_future_meeting",
            "calendar_action",
            "suggest_offline_meeting",
            "end_offline_meeting",
            "search_past_chat",
            "view_image",
            "get_life_context",
        )
        for (tool in realTools) {
            val res = LogFriendlyCopy.toolLabelRes(tool)
            assertNotNull("工具 $tool 缺少友好名映射", res)
            assertNotEquals(0, res!!)
        }
        assertEquals(R.string.slog_tool_search_past_chat, LogFriendlyCopy.toolLabelRes("search_past_chat"))
        assertEquals(R.string.slog_tool_view_image, LogFriendlyCopy.toolLabelRes("view_image"))
        assertEquals(R.string.slog_tool_get_life_context, LogFriendlyCopy.toolLabelRes("get_life_context"))
        assertNull(LogFriendlyCopy.toolLabelRes("unknown_tool"))
    }

    @Test
    fun failureCopy_coversAll8FailureKinds() {
        assertEquals(8, LlmFailureKind.entries.size)
        for (kind in LlmFailureKind.entries) {
            assertNotEquals(0, LogFriendlyCopy.failureHeadRes(kind))
            assertNotEquals(0, LogFriendlyCopy.failureActionRes(kind))
        }
    }
}
