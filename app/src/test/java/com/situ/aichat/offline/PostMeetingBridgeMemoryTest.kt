package com.situ.aichat.offline

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-9（卷一 §7 · E10/E15）：[PostMeetingBridgeMemory] 散场过渡回忆卡纯函数单测。
 */
class PostMeetingBridgeMemoryTest {

    private fun msg(
        id: String,
        role: String,
        content: String,
        kind: MessageKind = MessageKind.PLAIN_TEXT,
        ts: Long = 1_000L,
    ) = MessageEntity(
        messageUUID = id,
        conversationUuid = "conv1",
        roleRaw = role,
        content = content,
        timestamp = ts,
        isOfflineMode = true,
        offlineSessionId = "s1",
        messageKindRaw = kind.raw,
    )

    @Test
    fun buildsBridgeCardWithMetaRecapAndLastSixTagStrippedLines() {
        val start = OfflineMarkerStartPayload("江边咖啡馆", "喝拿铁看晚霞", "2026-12-08 17:00").makeContent()
        val end = OfflineMarkerEndPayload("约45分钟", "2026-12-08 17:45", "你们自然地结束了这次见面").makeContent()
        val messages = mutableListOf(
            msg("m0", "system", start, MessageKind.OFFLINE_MARKER_START, 1),
        )
        // 放 8 条实质对话（应只保留末尾 6 条：m3..m8），夹杂系统提示与结束卡应被过滤
        for (i in 1..8) {
            val role = if (i % 2 == 1) "user" else "assistant"
            val raw = if (role == "assistant") {
                "[环境]暖黄的灯光洒下来[/环境]\n[动作]她轻轻搅动咖啡[/动作]\n[对话]第${i}句对话内容[/对话]"
            } else {
                "用户说的第${i}句话"
            }
            messages += msg("m$i", role, raw, MessageKind.PLAIN_TEXT, (i + 1).toLong())
        }
        messages += msg("hint", "system", "系统提示", MessageKind.SYSTEM_HINT, 10)
        messages += msg("card", "system", "{}", MessageKind.OFFLINE_END_CARD, 11)
        messages += msg("end", "system", end, MessageKind.OFFLINE_MARKER_END, 12)

        val card = PostMeetingBridgeMemory.buildBridgeCard(
            inSceneRecap = "两人一见面就聊起昨晚下雨的事。",
            sessionMessages = messages,
            userName = "阿哲",
            characterName = "林晚",
        )
        assertNotNull(card)
        val text = card!!
        assertTrue(text.startsWith("[刚结束的这次见面片段]\n你们刚刚结束了一次线下见面（在江边咖啡馆·喝拿铁看晚霞·约45分钟）（完整见面日记正在整理中，以下为刚发生的内容参考，聊到时自然延续，不要把方括号标题或格式原样复述进回复）："))
        assertTrue(text.contains("早段回顾：\n两人一见面就聊起昨晚下雨的事。"))
        assertTrue(text.contains("临别前最近的交流："))
        assertFalse("最早第 1/2 句应截断出 6 条窗", text.contains("第1句") || text.contains("第2句"))
        assertTrue("应含最后 6 条且说话人正确", text.contains("- 阿哲：用户说的第3句话") && text.contains("- 林晚：暖黄的灯光洒下来 她轻轻搅动咖啡 第8句对话内容"))
        assertFalse("9 标签必须剥离干净", text.contains("[对话]") || text.contains("[/对话]") || text.contains("[环境]"))
        assertFalse("系统提示与结束卡必须过滤", text.contains("系统提示"))
    }

    @Test
    fun enforcesTotal900CharCapAnd120LineCapWithoutBreakingHeader() {
        val longRecap = "忆".repeat(500)
        val messages = (1..6).map { i ->
            msg("m$i", "user", "话$i" + "很".repeat(200), ts = i.toLong())
        }
        val card = PostMeetingBridgeMemory.buildBridgeCard(longRecap, messages, "阿哲", "林晚")!!
        assertTrue("总长不得超过 900 字，实测=${card.length}", card.length <= PostMeetingBridgeMemory.MAX_TOTAL_CHARS)
        assertTrue("首行标题保持完整", card.startsWith(PostMeetingBridgeMemory.BRIDGE_HEADER))
        assertTrue("超长应以省略号结尾", card.endsWith("…"))
    }

    @Test
    fun emptyRecapAndNoSubstantiveMessages_returnsNull() {
        val onlyMarkers = listOf(
            msg("m0", "system", OfflineMarkerStartPayload("公园", "散步", "17:00").makeContent(), MessageKind.OFFLINE_MARKER_START),
            msg("m1", "system", "   ", MessageKind.PLAIN_TEXT),
            msg("m2", "system", OfflineMarkerEndPayload("约10分钟", "17:10", "结束").makeContent(), MessageKind.OFFLINE_MARKER_END),
        )
        assertNull(PostMeetingBridgeMemory.buildBridgeCard(null, onlyMarkers, "阿哲", "林晚"))
        assertNull(PostMeetingBridgeMemory.buildBridgeCard("   ", emptyList(), "阿哲", "林晚"))
        // 仅有 recap 无实质消息时仍可产出
        val recapOnly = PostMeetingBridgeMemory.buildBridgeCard("刚才聊得很开心。", onlyMarkers, "阿哲", "林晚")
        assertNotNull(recapOnly)
        assertTrue(recapOnly!!.contains("早段回顾：\n刚才聊得很开心。"))
        assertFalse(recapOnly.contains("临别前最近的交流："))
    }
}
