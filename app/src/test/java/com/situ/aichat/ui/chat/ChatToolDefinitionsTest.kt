package com.situ.aichat.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `buildChatToolDefinitions`（H5·#7 解绑「日历集成」连坐）：日历工具只在集成开时下发；
 * 线下/约见面工具与日历无关、只要走工具路就下发（不再被日历开关连坐回暗号）。
 */
class ChatToolDefinitionsTest {

    private fun names(
        includeCalendar: Boolean,
        canInitiate: Boolean,
        allowEnd: Boolean = true,
        offlineMeeting: Boolean = false,
        voiceCall: Boolean = false,
    ) = buildChatToolDefinitions(includeCalendar, canInitiate, allowEnd, offlineMeeting, voiceCall).map { it.function.name }

    @Test fun calendar_tool_only_when_integration_on() {
        assertTrue(names(includeCalendar = true, canInitiate = true).contains("calendar_action"))
        assertFalse(names(includeCalendar = false, canInitiate = true).contains("calendar_action"))
    }

    @Test fun online_scene_drops_end_offline_meeting_and_decouples_from_calendar() {
        val n = names(includeCalendar = false, canInitiate = true)
        assertTrue(n.contains("suggest_offline_meeting"))
        assertFalse("在线聊天绝不下发 end_offline_meeting", n.contains("end_offline_meeting"))
        assertTrue(n.contains("propose_future_meeting"))
    }

    /** 线下见面散场硬闸期：仍恒发 end_offline_meeting 保 KV 缓存，改由执行层/提取层拦截。 */
    @Test fun end_tool_removed_when_hold_active_in_offline_meeting() {
        val n = names(includeCalendar = true, canInitiate = true, allowEnd = false, offlineMeeting = true)
        assertEquals("线下硬闸期 tools 保持与正常线下一致（恒含 end_offline_meeting）", listOf("end_offline_meeting"), n)
    }

    @Test fun promise_tools_downstreamOfFutureMeeting_byDefault() {
        val n = names(includeCalendar = true, canInitiate = true)
        assertTrue(n.contains("record_promise"))
        assertTrue(n.contains("resolve_promise"))
        assertTrue("record_promise 应排在 propose_future_meeting 之后", n.indexOf("record_promise") > n.indexOf("propose_future_meeting"))
        assertEquals("resolve_promise 紧随 record_promise", n.indexOf("record_promise") + 1, n.indexOf("resolve_promise"))
        assertTrue(names(includeCalendar = false, canInitiate = true).contains("record_promise"))
    }

    @Test fun offlineMeeting_only_exposes_end_offline_meeting() {
        val inMeeting = names(includeCalendar = true, canInitiate = true, offlineMeeting = true)
        assertEquals(listOf("end_offline_meeting"), inMeeting)
    }

    @Test fun voiceCall_exposes_no_tools() {
        assertTrue(names(includeCalendar = true, canInitiate = true, allowEnd = true, offlineMeeting = false, voiceCall = true).isEmpty())
        assertTrue(names(includeCalendar = true, canInitiate = true, allowEnd = true, offlineMeeting = true, voiceCall = true).isEmpty())
    }

    @Test fun offline_suggest_filtered_when_cannot_initiate() {
        val n = names(includeCalendar = true, canInitiate = false)
        assertFalse("不能主动邀约 → 过滤 suggest", n.contains("suggest_offline_meeting"))
        assertFalse("在线也不发 end", n.contains("end_offline_meeting"))
        assertTrue(n.contains("propose_future_meeting"))
        assertTrue(n.contains("calendar_action"))
    }

    @Test fun agent_recall_tools_follow_scene_and_vision_flags() {
        val onlineVision = buildChatToolDefinitions(
            includeCalendarTool = true,
            canInitiateOffline = true,
            agentHistoryRecallEnabled = true,
            agentCanViewImage = true,
        ).map { it.function.name }
        assertTrue(onlineVision.contains("search_past_chat"))
        assertTrue(onlineVision.contains("view_image"))
        assertTrue(onlineVision.contains("get_life_context"))
        assertEquals("在线活跃工具总数恰好 8", 8, onlineVision.size)
        assertTrue("在线活跃工具总数 ≤ 8", onlineVision.size <= 8)

        val onlineNoVision = buildChatToolDefinitions(
            includeCalendarTool = false,
            canInitiateOffline = false,
            agentHistoryRecallEnabled = true,
            agentCanViewImage = false,
        ).map { it.function.name }
        assertTrue(onlineNoVision.contains("search_past_chat"))
        assertTrue(onlineNoVision.contains("get_life_context"))
        assertFalse(onlineNoVision.contains("view_image"))

        val offline = buildChatToolDefinitions(
            includeCalendarTool = true,
            canInitiateOffline = true,
            offlineMeeting = true,
            agentHistoryRecallEnabled = true,
            agentCanViewImage = true,
        ).map { it.function.name }
        assertEquals(listOf("end_offline_meeting", "search_past_chat", "get_life_context"), offline)

        val voice = buildChatToolDefinitions(
            includeCalendarTool = true,
            canInitiateOffline = true,
            voiceCall = true,
            agentHistoryRecallEnabled = true,
            agentCanViewImage = true,
        ).map { it.function.name }
        assertTrue("语音通话不下发任何只读工具", voice.isEmpty())
    }
}
