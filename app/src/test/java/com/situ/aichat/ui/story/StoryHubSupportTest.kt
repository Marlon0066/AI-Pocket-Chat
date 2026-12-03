package com.situ.aichat.ui.story

import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.CustomStoryPrompts
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryFieldKind
import com.situ.aichat.story.StoryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 故事重构卷三 T1-4：80/20 双层渐进披露单源拆分（4 + 3 = 7 互不相交）与自定义计数 0..3。 */
class StoryHubSupportTest {

    @Test fun 写法八二拆分_四明三折_互斥且恰好覆盖全部七项写法() {
        assertEquals(
            listOf(
                StoryEditableField.PACING,
                StoryEditableField.BANNED_OVERRIDE,
                StoryEditableField.SCENE_BEATS,
                StoryEditableField.TASTE_PROFILE,
            ),
            storyHubPrimaryCraftFields,
        )
        assertEquals(
            listOf(
                StoryEditableField.WRITER_IDENTITY,
                StoryEditableField.GENRE_TECHNIQUES,
                StoryEditableField.WRITING_RULES,
            ),
            storyHubAdvancedCraftFields,
        )
        val primarySet = storyHubPrimaryCraftFields.toSet()
        val advancedSet = storyHubAdvancedCraftFields.toSet()
        assertTrue("明面 4 项与折叠 3 项必须互不相交", (primarySet intersect advancedSet).isEmpty())
        val allCraft = StoryEditableField.entries.filter { it.kind != StoryFieldKind.ARCHIVE }.toSet()
        assertEquals(7, allCraft.size)
        assertEquals(allCraft, primarySet union advancedSet)
    }

    @Test fun 低频三项自定义计数_零到三精确覆盖且忽略纯空白() {
        val story = StoryEntity(id = "s1")
        assertEquals(0, storyHubCustomizedAdvancedCount(story, null))
        assertEquals(
            0,
            storyHubCustomizedAdvancedCount(story, CustomStoryPrompts(writerIdentity = "   ", genreTechniques = "", writingRules = "\n")),
        )
        assertEquals(
            1,
            storyHubCustomizedAdvancedCount(story, CustomStoryPrompts(writerIdentity = "冷硬悬疑作家")),
        )
        assertEquals(
            2,
            storyHubCustomizedAdvancedCount(story, CustomStoryPrompts(writerIdentity = "冷硬作家", writingRules = "多用短句")),
        )
        assertEquals(
            3,
            storyHubCustomizedAdvancedCount(
                story,
                CustomStoryPrompts(writerIdentity = "作家", genreTechniques = "技法", writingRules = "铁律"),
            ),
        )
    }

    @Test fun 完结操作钮仅已完结态显示() {
        assertTrue(storyHubShowCompletedOps(StoryEntity(status = StoryStatus.COMPLETED)))
        assertFalse(storyHubShowCompletedOps(StoryEntity(status = StoryStatus.PAUSED)))
        assertFalse(storyHubShowCompletedOps(StoryEntity(status = StoryStatus.SERIALIZING)))
        assertFalse(storyHubShowCompletedOps(StoryEntity(status = StoryStatus.WAITING_CHOICE)))
    }

    @Test fun 双Tab文案() {
        assertEquals(R.string.story_hub_tab_archive, storyHubTabLabelRes(0))
        assertEquals(R.string.story_hub_tab_settings, storyHubTabLabelRes(1))
    }
}
