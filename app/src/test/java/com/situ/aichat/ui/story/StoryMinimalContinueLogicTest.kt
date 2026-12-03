package com.situ.aichat.ui.story

import com.situ.aichat.R
import com.situ.aichat.story.StoryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-3（故事重构卷二 §7）：极简章末推进卡与完结卡显示门 + 主按钮文案推导纯函数测试。
 */
class StoryMinimalContinueLogicTest {

    @Test
    fun showContinueCardMatrix() {
        assertTrue(StoryMinimalContinueLogic.showContinueCard(true, true, false, StoryStatus.SERIALIZING))
        assertTrue(StoryMinimalContinueLogic.showContinueCard(true, true, false, StoryStatus.WAITING_CHOICE))
        assertTrue(StoryMinimalContinueLogic.showContinueCard(true, true, false, StoryStatus.PAUSED))
        assertTrue(StoryMinimalContinueLogic.showContinueCard(true, true, false, StoryStatus.GENERATION_FAILED))
        assertTrue(StoryMinimalContinueLogic.showContinueCard(true, true, false, null))

        assertFalse(StoryMinimalContinueLogic.showContinueCard(false, true, false, StoryStatus.SERIALIZING))
        assertFalse(StoryMinimalContinueLogic.showContinueCard(true, false, false, StoryStatus.SERIALIZING))
        assertFalse(StoryMinimalContinueLogic.showContinueCard(true, true, true, StoryStatus.SERIALIZING))
        assertFalse(StoryMinimalContinueLogic.showContinueCard(true, true, false, StoryStatus.COMPLETED))
    }

    @Test
    fun showCompletedCardMatrix() {
        assertTrue(StoryMinimalContinueLogic.showCompletedCard(true, true, false, StoryStatus.COMPLETED))
        assertFalse(StoryMinimalContinueLogic.showCompletedCard(false, true, false, StoryStatus.COMPLETED))
        assertFalse(StoryMinimalContinueLogic.showCompletedCard(true, false, false, StoryStatus.COMPLETED))
        assertFalse(StoryMinimalContinueLogic.showCompletedCard(true, true, true, StoryStatus.COMPLETED))
        assertFalse(StoryMinimalContinueLogic.showCompletedCard(true, true, false, StoryStatus.SERIALIZING))
    }

    @Test
    fun nextChapterNumberClampsAtLeastOne() {
        assertEquals(1, StoryMinimalContinueLogic.nextChapterNumber(0))
        assertEquals(1, StoryMinimalContinueLogic.nextChapterNumber(-5))
        assertEquals(2, StoryMinimalContinueLogic.nextChapterNumber(1))
        assertEquals(13, StoryMinimalContinueLogic.nextChapterNumber(12))
    }

    @Test
    fun primaryActionLabelSwitchesOnTrimmedInput() {
        assertEquals(R.string.story_continue_next_chapter_n, StoryMinimalContinueLogic.primaryActionLabelRes(""))
        assertEquals(R.string.story_continue_next_chapter_n, StoryMinimalContinueLogic.primaryActionLabelRes("   \n\t  "))
        assertEquals(R.string.story_continue_by_direction_n, StoryMinimalContinueLogic.primaryActionLabelRes("让她先开口"))
        assertEquals(R.string.story_continue_by_direction_n, StoryMinimalContinueLogic.primaryActionLabelRes("  去海边  "))
    }
}
