package com.situ.aichat.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（故事重构卷一 §7 · E2 / E3）：[StoryLegacyArchiveMerger] 合并格式测试。
 */
class StoryLegacyArchiveMergerTest {

    @Test
    fun merge_allFourPresent_combinesInCanonicalOrder() {
        val merged = StoryLegacyArchiveMerger.merge(
            storySummary = "  第1章雨夜相逢。  ",
            storyBible = " - 沈砚｜刑警｜最后出场：第3章 ",
            intimacyLedger = "[里程碑] 第2章交换旧怀表",
            sceneLedger = "第3章·江边长椅",
        )
        val expected = """
            【剧情脉络】
            第1章雨夜相逢。

            【人物状态档案】
            - 沈砚｜刑警｜最后出场：第3章

            【关系与场景台账】
            [里程碑] 第2章交换旧怀表

            第3章·江边长椅
        """.trimIndent()
        assertEquals(expected, merged)
    }

    @Test
    fun merge_partialFields_omitsBlankAndNullSections() {
        val merged = StoryLegacyArchiveMerger.merge(
            storySummary = "   ",
            storyBible = "第1章角色：林晚",
            intimacyLedger = null,
            sceneLedger = "第2章·书店雨夜",
        )
        assertEquals(
            "【人物状态档案】\n第1章角色：林晚\n\n【关系与场景台账】\n第2章·书店雨夜",
            merged,
        )
    }

    @Test
    fun merge_onlyIntimacyLedger_wrapsUnderRelationSection() {
        val merged = StoryLegacyArchiveMerger.merge(
            storySummary = null,
            storyBible = "",
            intimacyLedger = "[近况] 仍带防备",
            sceneLedger = "  ",
        )
        assertTrue(merged != null && merged.startsWith("【关系与场景台账】\n[近况] 仍带防备"))
    }

    @Test
    fun merge_allEmptyOrNull_returnsNull() {
        assertNull(StoryLegacyArchiveMerger.merge(null, null, null, null))
        assertNull(StoryLegacyArchiveMerger.merge("", "   ", "\n", "\t"))
    }
}
