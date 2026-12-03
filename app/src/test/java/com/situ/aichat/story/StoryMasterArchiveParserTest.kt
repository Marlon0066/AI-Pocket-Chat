package com.situ.aichat.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 故事重构卷三 T1-1：`StoryMasterArchiveParser` 纯函数规格锁定（§3.2 / E1 / E6）。
 */
class StoryMasterArchiveParserTest {

    @Test
    fun parseSections_空与纯空白返回空表() {
        assertEquals(emptyList<StoryMasterArchiveSection>(), StoryMasterArchiveParser.parseSections(null))
        assertEquals(emptyList<StoryMasterArchiveSection>(), StoryMasterArchiveParser.parseSections(""))
        assertEquals(emptyList<StoryMasterArchiveSection>(), StoryMasterArchiveParser.parseSections("   \n\r\n  "))
    }

    @Test
    fun parseSections_四段式标准总档完整切分且清理首尾空行() {
        val raw = """
            【剧情脉络】
            第1-5章：两人在渡口重逢，交换密信。
            第6-10章：雨夜突围。

            【人物状态档案】
            - 林晚｜书坊掌柜｜对主角戒心渐消｜最后出场：第10章

            【未解伏笔与线索】
            - 玉佩裂纹（埋设：第3章｜状态：未回收）

            【关系与场景台账】
            - [里程碑] 第8章共同脱险
        """.trimIndent()

        val sections = StoryMasterArchiveParser.parseSections(raw)
        assertEquals(4, sections.size)
        assertEquals("【剧情脉络】", sections[0].title)
        assertEquals("第1-5章：两人在渡口重逢，交换密信。\n第6-10章：雨夜突围。", sections[0].body)
        assertEquals("【人物状态档案】", sections[1].title)
        assertTrue(sections[1].body.contains("林晚"))
        assertEquals("【未解伏笔与线索】", sections[2].title)
        assertTrue(sections[2].body.contains("玉佩裂纹"))
        assertEquals("【关系与场景台账】", sections[3].title)
        assertEquals("- [里程碑] 第8章共同脱险", sections[3].body)
    }

    @Test
    fun parseSections_无标题自由手写文本兜底为单段纯正文() {
        val raw = "  这是我自己手写的总档草稿。\r\n第二行补充细节。  "
        val sections = StoryMasterArchiveParser.parseSections(raw)
        assertEquals(1, sections.size)
        assertEquals("", sections[0].title)
        assertEquals("这是我自己手写的总档草稿。\n第二行补充细节。", sections[0].body)
    }

    @Test
    fun parseSections_标题前非空前言归入无标题前置段() {
        val raw = "开篇注记：本卷主打悬疑。\n\n【剧情脉络】\n第一章起事。\n【补充】同行正文"
        val sections = StoryMasterArchiveParser.parseSections(raw)
        assertEquals(3, sections.size)
        assertEquals(StoryMasterArchiveSection("", "开篇注记：本卷主打悬疑。"), sections[0])
        assertEquals(StoryMasterArchiveSection("【剧情脉络】", "第一章起事。"), sections[1])
        assertEquals(StoryMasterArchiveSection("【补充】", "同行正文"), sections[2])
    }

    @Test
    fun summarize_空书零章_热窗零且不可手动整理() {
        val s = StoryMasterArchiveParser.summarize(
            latestChapter = 0,
            lastArchiveChapter = 0,
            storyIntervalOverride = null,
            globalInterval = 10,
        )
        assertEquals(0, s.latestChapter)
        assertEquals(0, s.lastArchiveChapter)
        assertEquals(10, s.effectiveInterval)
        assertEquals(0, s.chaptersSinceArchive)
        assertEquals(10, s.chaptersUntilNextAuto)
        assertEquals(0, s.hotWindowStartChapter)
        assertFalse(s.canManualConsolidate)
    }

    @Test
    fun summarize_第一周期已有新章_热窗从1起且可手动整理() {
        val s = StoryMasterArchiveParser.summarize(
            latestChapter = 4,
            lastArchiveChapter = 0,
            storyIntervalOverride = null,
            globalInterval = 10,
        )
        assertEquals(4, s.chaptersSinceArchive)
        assertEquals(6, s.chaptersUntilNextAuto)
        assertEquals(1, s.hotWindowStartChapter)
        assertTrue(s.canManualConsolidate)
    }

    @Test
    fun summarize_整理后后续周期_含桥接章起点并支持单书覆写与边界钳位() {
        val mid = StoryMasterArchiveParser.summarize(
            latestChapter = 14,
            lastArchiveChapter = 10,
            storyIntervalOverride = 5,
            globalInterval = 10,
        )
        assertEquals(5, mid.effectiveInterval)
        assertEquals(4, mid.chaptersSinceArchive)
        assertEquals(1, mid.chaptersUntilNextAuto)
        assertEquals(10, mid.hotWindowStartChapter)
        assertTrue(mid.canManualConsolidate)

        // 刚整理完，无新增章 → 不可手动整理
        val synced = StoryMasterArchiveParser.summarize(
            latestChapter = 10,
            lastArchiveChapter = 10,
            storyIntervalOverride = null,
            globalInterval = 10,
        )
        assertEquals(0, synced.chaptersSinceArchive)
        assertEquals(10, synced.chaptersUntilNextAuto)
        assertEquals(10, synced.hotWindowStartChapter)
        assertFalse(synced.canManualConsolidate)

        // 满周期未整理 → chaptersUntilNextAuto 钳在 0，可手动整理
        val overdue = StoryMasterArchiveParser.summarize(
            latestChapter = 25,
            lastArchiveChapter = 10,
            storyIntervalOverride = 1, // 低于下限 3 → 钳到 3
            globalInterval = 10,
        )
        assertEquals(3, overdue.effectiveInterval)
        assertEquals(15, overdue.chaptersSinceArchive)
        assertEquals(0, overdue.chaptersUntilNextAuto)
        assertTrue(overdue.canManualConsolidate)
    }
}
