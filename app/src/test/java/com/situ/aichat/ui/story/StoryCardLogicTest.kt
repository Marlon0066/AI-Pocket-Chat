package com.situ.aichat.ui.story

import com.situ.aichat.story.StoryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 故事重构卷三 T1-7：`StoryCardLogic`（4 态快捷操作无 `MAKE_CHOICE` + 3 态长按菜单无 `PAUSE`/`RESUME` 与 `updateMode`）。
 */
class StoryCardLogicTest {

    private fun act(status: String, latest: Int? = null, lastRead: Int? = null) =
        StoryCardLogic.quickAction(status, latest, lastRead)

    @Test fun 快捷操作枚举恰四态() {
        assertEquals(
            listOf(
                StoryQuickAction.REGENERATE,
                StoryQuickAction.GENERATING,
                StoryQuickAction.CONTINUE_READING,
                StoryQuickAction.READ_LATEST,
            ),
            StoryQuickAction.entries,
        )
    }

    @Test fun failed_wins_over_everything() {
        assertEquals(StoryQuickAction.REGENERATE, act(StoryStatus.GENERATION_FAILED, latest = 5, lastRead = 3))
    }

    @Test fun generating_wins_over_read() {
        assertEquals(StoryQuickAction.GENERATING, act(StoryStatus.GENERATING, latest = 5, lastRead = 3))
    }

    @Test fun continue_reading_when_has_last_read() {
        assertEquals(StoryQuickAction.CONTINUE_READING, act(StoryStatus.SERIALIZING, latest = 5, lastRead = 2))
    }

    @Test fun read_latest_when_no_last_read_but_has_chapter() {
        assertEquals(StoryQuickAction.READ_LATEST, act(StoryStatus.SERIALIZING, latest = 5, lastRead = null))
    }

    @Test fun none_when_no_chapter_no_read() {
        assertNull(act(StoryStatus.SERIALIZING, latest = null, lastRead = null))
    }

    @Test fun 菜单枚举恰三态() {
        assertEquals(
            listOf(StoryCardMenuAction.ARCHIVE, StoryCardMenuAction.SETTINGS, StoryCardMenuAction.DELETE),
            StoryCardMenuAction.entries,
        )
    }

    @Test fun 菜单_非生成且非完结态_含归档手账删除() {
        val expected = listOf(StoryCardMenuAction.ARCHIVE, StoryCardMenuAction.SETTINGS, StoryCardMenuAction.DELETE)
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.SERIALIZING))
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.PAUSED))
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.WAITING_CHOICE))
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.GENERATION_FAILED))
    }

    @Test fun 菜单_生成中与已完结_只留手账删除() {
        val expected = listOf(StoryCardMenuAction.SETTINGS, StoryCardMenuAction.DELETE)
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.GENERATING))
        assertEquals(expected, StoryCardLogic.menuActions(StoryStatus.COMPLETED))
        assertEquals(expected, StoryCardLogic.menuActions("unknownRaw"))
    }
}
