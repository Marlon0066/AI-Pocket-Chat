package com.situ.aichat.tooling

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.ui.chat.buildChatToolDefinitions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（E1、E2）：在线 / 线下 / 散场硬闸 / 语音通话 × 各开关全矩阵，断言 tools 与日历提示词零串场景。
 */
class ChatToolSceneWhitelistTest {

    private val sampleEvents = "[#E1] 开会（5月31日 14:00~15:00 · A会议室）"

    @Test
    fun `online chat whitelist matrix`() {
        val full = buildChatToolDefinitions(includeCalendarTool = true, canInitiateOffline = true, allowEndMeeting = true, offlineMeeting = false, voiceCall = false)
            .map { it.function.name }
        assertEquals(
            listOf("calendar_action", "suggest_offline_meeting", "propose_future_meeting", "record_promise", "resolve_promise"),
            full,
        )

        val noCalNoInit = buildChatToolDefinitions(includeCalendarTool = false, canInitiateOffline = false, allowEndMeeting = true, offlineMeeting = false, voiceCall = false)
            .map { it.function.name }
        assertEquals(
            listOf("propose_future_meeting", "record_promise", "resolve_promise"),
            noCalNoInit,
        )
    }

    @Test
    fun `offline meeting whitelist matrix and hold turns`() {
        for (cal in listOf(true, false)) {
            for (init in listOf(true, false)) {
                val allowed = buildChatToolDefinitions(includeCalendarTool = cal, canInitiateOffline = init, allowEndMeeting = true, offlineMeeting = true, voiceCall = false)
                    .map { it.function.name }
                assertEquals("线下非硬闸仅允许 end_offline_meeting", listOf("end_offline_meeting"), allowed)

                val held = buildChatToolDefinitions(includeCalendarTool = cal, canInitiateOffline = init, allowEndMeeting = false, offlineMeeting = true, voiceCall = false)
                    .map { it.function.name }
                assertEquals("线下硬闸期仍恒含 end_offline_meeting 保 KV 缓存", listOf("end_offline_meeting"), held)
            }
        }
        assertEquals(
            "",
            CalendarAction.buildAwarenessPrompt(
                calendarIntegrationEnabled = true,
                upcomingEvents = sampleEvents,
                userName = "阿哲",
                toolCallingEnabled = false,
                isOfflineMode = true,
                isVoiceCall = false,
            ),
        )
        assertEquals(
            "",
            CalendarAction.buildAwarenessPrompt(
                calendarIntegrationEnabled = true,
                upcomingEvents = sampleEvents,
                userName = "阿哲",
                toolCallingEnabled = true,
                isOfflineMode = true,
                isVoiceCall = false,
            ),
        )
    }

    @Test
    fun `voice call whitelist always empty for tools and calendar prompts`() {
        for (cal in listOf(true, false)) {
            for (init in listOf(true, false)) {
                for (offline in listOf(true, false)) {
                    val tools = buildChatToolDefinitions(
                        includeCalendarTool = cal,
                        canInitiateOffline = init,
                        allowEndMeeting = true,
                        offlineMeeting = offline,
                        voiceCall = true,
                    )
                    assertTrue("语音通话恒零工具", tools.isEmpty())
                }
            }
        }
        for (toolMode in listOf(true, false)) {
            assertEquals(
                "",
                CalendarAction.buildAwarenessPrompt(
                    calendarIntegrationEnabled = true,
                    upcomingEvents = sampleEvents,
                    userName = "阿哲",
                    toolCallingEnabled = toolMode,
                    isOfflineMode = false,
                    isVoiceCall = true,
                ),
            )
            val ctx = ChatToolContext(
                toolCallingEnabled = toolMode,
                includeCalendarTool = true,
                canInitiateOffline = true,
                allowEndMeeting = true,
                offlineMeeting = false,
                voiceCall = true,
            )
            assertTrue(chatToolRegistry.mapNotNull { it.stepFiveGuardPrompt(ctx) }.isEmpty())
        }
    }
}
