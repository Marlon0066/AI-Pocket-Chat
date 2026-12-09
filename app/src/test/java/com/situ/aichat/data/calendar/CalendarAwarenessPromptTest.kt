package com.situ.aichat.data.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-11（E15）：日历感知提示词在空日程暗号模式仍注入建日程说明、全文不含退役 `[mood:`、离线与通话恒空。
 */
class CalendarAwarenessPromptTest {

    @Test
    fun `empty upcoming events in marker mode still injects create_event instructions without mood tag`() {
        val prompt = CalendarAction.buildAwarenessPrompt(
            calendarIntegrationEnabled = true,
            upcomingEvents = null,
            userName = "阿哲",
            toolCallingEnabled = false,
        )
        assertTrue(prompt.contains("【日历操作】"))
        assertTrue(prompt.contains("[CALENDAR_ACTION]{\"action\":\"create_event\""))
        assertFalse("空日程不应出现 [#E1] 照抄卡片规则", prompt.contains("[#E1]"))
        assertFalse("不得残留已退役的 [mood: 措辞", prompt.contains("[mood:"))
    }

    @Test
    fun `empty upcoming events in tool mode returns empty string`() {
        assertEquals(
            "",
            CalendarAction.buildAwarenessPrompt(
                calendarIntegrationEnabled = true,
                upcomingEvents = "",
                userName = "阿哲",
                toolCallingEnabled = true,
            ),
        )
    }

    @Test
    fun `non-empty upcoming events in marker mode omits retired mood wording`() {
        val prompt = CalendarAction.buildAwarenessPrompt(
            calendarIntegrationEnabled = true,
            upcomingEvents = "[#E1] 开会（5月31日 14:00~15:00）",
            userName = "阿哲",
            toolCallingEnabled = false,
        )
        assertTrue(prompt.contains("【阿哲的日程】"))
        assertTrue(prompt.contains("【日历操作】"))
        assertTrue(prompt.contains("在回复末尾追加一条操作指令"))
        assertFalse(prompt.contains("[mood:"))
    }
}
