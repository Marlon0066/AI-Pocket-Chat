package com.situ.aichat.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-6（故事重构卷一 §7 · E9 / E10）：[StoryStreamTitleParser] 流式首行防闪烁与落库净化测试。
 */
class StoryStreamTitleParserTest {

    @Test
    fun parseLive_unclosedHeadingLine_holdsPendingWithoutFlicker() {
        val live = StoryStreamTitleParser.parseLive("# 雾港")
        assertNull(live.title)
        assertEquals("", live.body)
        assertTrue(live.pendingTitleLine)
    }

    @Test
    fun parseLive_closedHeadingLine_extractsTitleAndSanitizesBody() {
        val live = StoryStreamTitleParser.parseLive("<think>构思一下</think>\n### 雾港之夜\n\n[text:whisper]灯塔亮了。[/text]")
        assertFalse(live.pendingTitleLine)
        assertEquals("雾港之夜", live.title)
        assertEquals("灯塔亮了。", live.body)
    }

    @Test
    fun finalizeTitleAndBody_missingHeading_fallsBackToChapterNumber() {
        val result = StoryStreamTitleParser.finalizeTitleAndBody(
            rawFullText = "雨点打在玻璃上，没有标题行。\n---METADATA---\nmood: sad",
            chapterNumber = 7,
        )
        assertEquals("第7章", result.title)
        assertEquals("雨点打在玻璃上，没有标题行。", result.body)
    }

    @Test
    fun finalizeTitleAndBody_stripsThinkAndLongTitleTruncatesTo40() {
        val longTitle = "超".repeat(55)
        val result = StoryStreamTitleParser.finalizeTitleAndBody(
            rawFullText = "<think>内部推演</think># $longTitle\n\n正文段落。",
            chapterNumber = 3,
        )
        assertEquals(40, result.title.length)
        assertEquals("正文段落。", result.body)
    }
}
