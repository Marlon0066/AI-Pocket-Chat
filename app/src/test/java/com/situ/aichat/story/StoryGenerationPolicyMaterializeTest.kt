package com.situ.aichat.story

import com.situ.aichat.story.StoryGenerationPolicy.StatusDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `StoryGenerationPolicy` 纯逻辑测试：
 * - [StoryGenerationPolicy.decideStatus] = 状态机（结局请求 > 有选择 > 连载）
 * - [StoryGenerationPolicy.rollbackBible] = 重写回滚兼容旧故事圣经
 */
class StoryGenerationPolicyMaterializeTest {

    private fun decide(
        requestedEndingType: String? = null,
        hasChoice: Boolean = false,
    ) = StoryGenerationPolicy.decideStatus(requestedEndingType, hasChoice)

    @Test fun requested_ending_forces_completed_and_clears_flags() {
        assertEquals(
            StatusDecision(StoryStatus.COMPLETED, clearRequestedEnding = true),
            decide(requestedEndingType = "open", hasChoice = true),
        )
    }

    @Test fun requested_ending_without_choice_also_completes() {
        assertEquals(
            StatusDecision(StoryStatus.COMPLETED, clearRequestedEnding = true),
            decide(requestedEndingType = "ai", hasChoice = false),
        )
    }

    @Test fun requested_ending_uses_non_null_check_not_emptiness() {
        assertEquals(
            StatusDecision(StoryStatus.COMPLETED, clearRequestedEnding = true),
            decide(requestedEndingType = ""),
        )
    }

    @Test fun only_requested_ending_completes() {
        for (hasChoice in listOf(false, true)) {
            val d = decide(requestedEndingType = null, hasChoice = hasChoice)
            assertNotEquals("未请求结局绝不许完结（hasChoice=$hasChoice）", StoryStatus.COMPLETED, d.status)
            assertEquals("非请求结局路不许清一次性结局字段", false, d.clearRequestedEnding)
        }
    }

    @Test fun without_choice_keeps_serializing() {
        assertEquals(
            StatusDecision(StoryStatus.SERIALIZING, clearRequestedEnding = false),
            decide(hasChoice = false),
        )
    }

    @Test fun with_choice_waits_for_choice() {
        assertEquals(
            StatusDecision(StoryStatus.WAITING_CHOICE, clearRequestedEnding = false),
            decide(hasChoice = true),
        )
    }

    @Test fun rollback_null_bible_stays_null() {
        assertNull(StoryGenerationPolicy.rollbackBible(null, 3))
    }

    @Test fun rollback_removes_only_target_chapter_lines() {
        val bible = "第1章角色：A\n第2章角色：B\n第3章角色：C\n第3章伏笔：D\n第2章伏笔：E"
        assertEquals(
            "第1章角色：A\n第2章角色：B\n第2章伏笔：E",
            StoryGenerationPolicy.rollbackBible(bible, 3),
        )
    }

    @Test fun rollback_to_empty_returns_null() {
        assertNull(StoryGenerationPolicy.rollbackBible("第3章角色：C\n第3章伏笔：D", 3))
    }

    @Test fun rollback_trims_trailing_newline_after_removal() {
        assertEquals(
            "第1章角色：A",
            StoryGenerationPolicy.rollbackBible("第3章角色：C\n第1章角色：A\n", 3),
        )
    }

    @Test fun rollback_prefix_is_exact_not_numeric_prefix() {
        assertEquals(
            "第30章角色：X",
            StoryGenerationPolicy.rollbackBible("第3章角色：C\n第30章角色：X", 3),
        )
    }

    @Test fun rollback_no_matching_lines_returns_trimmed_unchanged() {
        assertEquals("第1章角色：A", StoryGenerationPolicy.rollbackBible("第1章角色：A", 3))
    }
}
