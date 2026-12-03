package com.situ.aichat.ui.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 章节页共用件（卷三精简：4 字段派生量 + 2 态已读/未读节点）。 */
class StoryChapterListSupportTest {

    private val ch1 = StoryChapterEntity(id = "c1", chapterNumber = 1)
    private val ch2 = StoryChapterEntity(id = "c2", chapterNumber = 2)

    @Test fun 四个派生量() {
        val s = storyChapterListSummary(listOf(ch1, ch2), lastReadChapterId = "c1", advancedFromChapterNumber = null)
        assertSame(ch1, s.resume)
        assertEquals(listOf(ch2, ch1), s.newestFirst)
        assertEquals("c2", s.latestId)
        assertEquals(1, s.lastReadNumber)
    }

    @Test fun 上次阅读是未知id_已读话数为0() {
        assertEquals(0, storyChapterListSummary(listOf(ch1, ch2), "unknown", null).lastReadNumber)
    }

    @Test fun 节点仅二态_按已读分实心与描边() {
        assertEquals(listOf(StoryChapterNodeKind.DOT, StoryChapterNodeKind.RING), StoryChapterNodeKind.entries)
        assertEquals(StoryChapterNodeKind.DOT, storyChapterNodeKind(StoryChapterEntity(chapterNumber = 1), lastReadNumber = 3))
        assertEquals(StoryChapterNodeKind.DOT, storyChapterNodeKind(StoryChapterEntity(chapterNumber = 3), lastReadNumber = 3))
        assertEquals(StoryChapterNodeKind.RING, storyChapterNodeKind(StoryChapterEntity(chapterNumber = 4), lastReadNumber = 3))
    }
}
