package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.CustomStoryPrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 节奏偏好与写作身份文风避让注入测试（依托现行 [StoryStaticBaseBuilder.build] 单源）。
 */
class StoryPacingPreferenceInjectionTest {

    private val prefix = "节奏偏好（用户指定）："

    private fun story(pacing: String?, otherCustom: Boolean = false) = StoryEntity(
        genre = "悬疑",
        writingStyle = "古风",
        worldSetting = "民国上海",
        plotDirection = "查清旧案",
        customPromptsJson = if (pacing == null && !otherCustom) {
            null
        } else {
            CustomStoryPrompts.encode(
                CustomStoryPrompts(
                    writerIdentity = if (otherCustom) "你是悬疑大师" else null,
                    pacingPreference = pacing,
                ),
            )
        },
    )

    private fun basePrompt(story: StoryEntity): String = StoryStaticBaseBuilder.build(
        story = story,
        sortedRoles = emptyList(),
        characterData = emptyMap(),
    )

    @Test fun 静态底座_填了节奏就多一行labeled行() {
        val text = basePrompt(story("慢热，多写日常"))
        assertTrue("注入行逐字出现", text.contains("${prefix}慢热，多写日常"))
        assertEquals("恰一行、不重复注入", 1, text.lines().count { it.startsWith(prefix) })
        val lines = text.lines()
        val plotIndex = lines.indexOfFirst { it.startsWith("剧情方向：") }
        assertTrue("有剧情方向行", plotIndex >= 0)
        assertEquals("紧跟剧情方向行之后", "${prefix}慢热，多写日常", lines[plotIndex + 1])
    }

    @Test fun 没填节奏_静态底座与无JSON时逐字节相同() {
        val noJson = basePrompt(story(pacing = null))
        val emptyPacing = basePrompt(story(pacing = ""))
        val blankPacing = basePrompt(story(pacing = "   "))
        assertEquals("空串不注入", noJson, emptyPacing)
        assertEquals("纯空白不注入", noJson, blankPacing)
        assertFalse("整条 prompt 不含标签", noJson.contains(prefix))
    }

    @Test fun 老故事只有写作身份字段_节奏不注入且文风行避让() {
        val text = basePrompt(story(pacing = null, otherCustom = true))
        assertFalse("没填节奏就没有这行", text.contains(prefix))
        assertFalse("文风整行不得出现", text.lines().any { it.startsWith("文风：") })
        assertTrue("身份段本体照旧在开头", text.startsWith("你是悬疑大师"))
    }

    @Test fun 注入行标签是单源常量() {
        assertEquals(prefix, StoryPromptSections.PACING_PREFERENCE_PREFIX)
    }
}
