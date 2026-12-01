package com.situ.aichat.prompt.saver

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.prompt.PromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-4（热聊缓存冻结与闲时无损收口 §7 · E9）：
 * 验证 `planMapReduceChunks` 30 轮分块、2 轮只读重叠、孤立 assistant 归首轮、同毫秒不撕裂，
 * 以及 `extractWindowBridgeHead` 精准截取前 4 轮且绝不含第 5 轮。
 */
class HotSessionMapReducePlanTest {

    private fun userMsg(id: String, ts: Long) = MessageEntity(
        messageUUID = id,
        conversationUuid = "conv1",
        roleRaw = PromptBuilder.ROLE_USER,
        content = "u-$id",
        timestamp = ts,
    )

    private fun aiMsg(id: String, ts: Long) = MessageEntity(
        messageUUID = id,
        conversationUuid = "conv1",
        roleRaw = PromptBuilder.ROLE_ASSISTANT,
        content = "a-$id",
        timestamp = ts,
    )

    private fun buildRounds(count: Int, step: Long = 100L): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = 1000L
        for (i in 1..count) {
            list += userMsg("u$i", ts)
            ts += step
            list += aiMsg("a$i", ts)
            ts += step
        }
        return list
    }

    @Test
    fun `95轮按30轮切4块_每块带前2轮只读重叠`() {
        val messages = buildRounds(95)
        val chunks = HotSessionPolicy.planMapReduceChunks(messages)
        assertEquals(4, chunks.size)

        // 各块 body 轮数：30, 30, 30, 5（每轮 2 条消息）
        assertEquals(60, chunks[0].body.size)
        assertEquals(60, chunks[1].body.size)
        assertEquals(60, chunks[2].body.size)
        assertEquals(10, chunks[3].body.size)

        // 首块无 leadIn；后续每块 leadIn 为前块末尾 2 轮（4 条）
        assertTrue(chunks[0].leadIn.isEmpty())
        assertEquals(listOf("u29", "a29", "u30", "a30"), chunks[1].leadIn.map { it.messageUUID })
        assertEquals(listOf("u59", "a59", "u60", "a60"), chunks[2].leadIn.map { it.messageUUID })
        assertEquals(listOf("u89", "a89", "u90", "a90"), chunks[3].leadIn.map { it.messageUUID })

        // untilTimestamp 严格等于各块最大时间戳且单调递增
        assertEquals(chunks[0].body.last().timestamp, chunks[0].untilTimestamp)
        assertTrue(chunks[0].untilTimestamp < chunks[1].body.first().timestamp)
        assertTrue(chunks[2].untilTimestamp < chunks[3].body.first().timestamp)
    }

    @Test
    fun `首条user前孤立assistant归入第0轮不丢且不误拆块`() {
        val leading = aiMsg("a0", 500L)
        val messages = listOf(leading) + buildRounds(30)
        val chunks = HotSessionPolicy.planMapReduceChunks(messages)
        assertEquals("孤立 assistant 归首轮，30 轮整体仍为 1 块", 1, chunks.size)
        assertEquals("a0", chunks[0].body.first().messageUUID)
        assertEquals(61, chunks[0].body.size)
    }

    @Test
    fun `同毫秒边界不撕裂_保证断点续传不跳过同毫秒消息`() {
        val msgs = mutableListOf<MessageEntity>()
        var ts = 1000L
        for (i in 1..32) {
            // 让第 31 轮 u31 与第 30 轮 a30 落在同一毫秒
            val uTs = if (i == 31) ts - 10L else ts
            msgs += userMsg("u$i", uTs)
            if (i != 31) ts += 10L
            msgs += aiMsg("a$i", ts)
            ts += 10L
        }
        val chunks = HotSessionPolicy.planMapReduceChunks(msgs, chunkRounds = 30, overlapRounds = 2)
        assertEquals(2, chunks.size)
        assertTrue("同毫秒 u31 必须并入第 1 块", chunks[0].body.any { it.messageUUID == "u31" })
        assertTrue("第 2 块首条时间严格大于第 1 块 untilTimestamp", chunks[1].body.first().timestamp > chunks[0].untilTimestamp)
    }

    @Test
    fun `extractWindowBridgeHead精准截取前4轮且不含第5轮`() {
        val head = listOf(aiMsg("a0", 900L)) + buildRounds(7)
        val bridge = HotSessionPolicy.extractWindowBridgeHead(head)
        assertEquals(
            listOf("a0", "u1", "a1", "u2", "a2", "u3", "a3", "u4", "a4"),
            bridge.map { it.messageUUID },
        )
        assertTrue("绝不含第 5 轮", bridge.none { it.messageUUID == "u5" || it.messageUUID == "a5" })
    }
}
