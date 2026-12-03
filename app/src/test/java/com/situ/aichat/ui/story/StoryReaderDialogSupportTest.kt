package com.situ.aichat.ui.story

import com.situ.aichat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 阅读器精简对话框两张脸共用的纯式子单测（卷二 §7）。 */
class StoryReaderDialogSupportTest {

    @Test
    fun 结局三选前两项_开放式在前_AI自由发挥在后() {
        assertEquals(
            listOf(R.string.story_ending_open to "open", R.string.story_ending_ai to "ai"),
            storyEndingQuickOptions,
        )
    }

    @Test
    fun 重写指令_只有空串算直接重写_不trim() {
        assertNull(storyRewriteInstruction(""))
        assertEquals("换个视角", storyRewriteInstruction("换个视角"))
        assertEquals(" ", storyRewriteInstruction(" "))
    }

    @Test
    fun 输入框确认_trim后先交出再关框() {
        val events = mutableListOf<String>()
        storyDialogInputConfirm("  小结  ", onConfirm = { events += "confirm:$it" }, onDismiss = { events += "dismiss" })
        assertEquals(listOf("confirm:小结", "dismiss"), events)
    }
}
