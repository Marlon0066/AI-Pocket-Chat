package com.situ.aichat.prompt.saver

import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.diagnostics.LogRequestShape
import com.situ.aichat.prompt.ContextSegment
import com.situ.aichat.prompt.TokenEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * T1-1（时间感知四期·图纸二 §3.2 ① · E8–E13）：叙述句改写 + 插入点 + 挪位分段。期望从规格独立写出（锁定文本重新打字）。
 */
class CacheSaverLayoutTest {

    private val today = LocalDate.of(2026, 9, 28)

    // MARK: - narrate

    @Test
    fun `E13_说话人是角色_写成你说过`() {
        assertEquals("6月14日，你说过：「好想看看」", CacheSaverLayout.narrate("[2026-06-14 22:33] 夏晴子：好想看看", "夏晴子", today))
    }

    @Test
    fun `E13_用户说话人_原名保留`() {
        assertEquals("6月14日，阿远说过：「小时候…」", CacheSaverLayout.narrate("[2026-06-14 22:31] 阿远：小时候…", "夏晴子", today))
    }

    @Test
    fun `E10_去年的片段_带年份`() {
        assertEquals("2025年6月14日，你说过：「好想看看」", CacheSaverLayout.narrate("[2025-06-14 22:33] 夏晴子：好想看看", "夏晴子", today))
        assertEquals("明年也带年份", "2027年1月2日，阿远说过：「x」", CacheSaverLayout.narrate("[2027-01-02 08:00] 阿远：x", "夏晴子", today))
    }

    @Test
    fun `月日去前导零`() {
        assertEquals("1月5日，你说过：「早」", CacheSaverLayout.narrate("[2026-01-05 07:02] 夏晴子：早", "夏晴子", today))
    }

    @Test
    fun `E11_内容有换行_整段进引号`() {
        assertEquals(
            "6月14日，阿远说过：「第一行\n第二行」",
            CacheSaverLayout.narrate("[2026-06-14 22:31] 阿远：第一行\n第二行", "夏晴子", today),
        )
    }

    @Test
    fun `内容里再有全角冒号_只在第一个冒号切说话人`() {
        assertEquals("6月14日，阿远说过：「提醒：别忘了」", CacheSaverLayout.narrate("[2026-06-14 22:31] 阿远：提醒：别忘了", "夏晴子", today))
    }

    @Test
    fun `E12_见面_档案_日子片段_原样`() {
        val meeting = "[2026-06-20 20:00 · 线下见面] 夏晴子：到了吗"
        val archive = "[2026-06-20 23:10 · 见面档案] 一起吃了火锅"
        val day = "[2026-06-21 周日 · 日子] 两人聊到很晚"
        assertEquals(meeting, CacheSaverLayout.narrate(meeting, "夏晴子", today))
        assertEquals(archive, CacheSaverLayout.narrate(archive, "夏晴子", today))
        assertEquals(day, CacheSaverLayout.narrate(day, "夏晴子", today))
    }

    @Test
    fun `不成形的文本_原样`() {
        assertEquals("随便一句话", CacheSaverLayout.narrate("随便一句话", "夏晴子", today))
        assertEquals("前面有字 [2026-06-14 22:31] 阿远：x", CacheSaverLayout.narrate("前面有字 [2026-06-14 22:31] 阿远：x", "夏晴子", today))
    }

    // MARK: - insertIndex（卷二 §3.3 锁定 P4：恒插在列表末尾，位于全部对话历史与最新 user 之后）

    private fun m(role: String, content: String = role) = ChatMessageDto(role = role, content = content)

    @Test
    fun `P4_插入点_恒落在全部历史与最新user之后`() {
        val msgs = listOf(m("system", "sys"), m("assistant"), m("user", "u2"))
        assertEquals(3, CacheSaverLayout.insertIndex(msgs, historyStart = 1))
        val multiUsers = listOf(m("system", "sys"), m("assistant"), m("user", "img"), m("user", "你看这个"))
        assertEquals(4, CacheSaverLayout.insertIndex(multiUsers, historyStart = 1))
        val trailingAssistant = listOf(m("system", "sys"), m("user"), m("assistant", "a1"), m("assistant", "a2"))
        assertEquals(4, CacheSaverLayout.insertIndex(trailingAssistant, historyStart = 1))
        val emptyHistory = listOf(m("system", "sys"), m("system", "截断提示"))
        assertEquals(2, CacheSaverLayout.insertIndex(emptyHistory, historyStart = 2))
    }

    @Test
    fun `isSavedBlockSegmentName_同时识别新旧分段名`() {
        assertEquals("每轮会变的内容（智能缓存）", CacheSaverLayout.SEGMENT_NAME)
        assertEquals("每轮会变的内容（省钱模式）", CacheSaverLayout.LEGACY_SEGMENT_NAME)
        assertTrue(CacheSaverLayout.isSavedBlockSegmentName("每轮会变的内容（智能缓存）"))
        assertTrue(CacheSaverLayout.isSavedBlockSegmentName("每轮会变的内容（省钱模式）"))
        assertEquals(false, CacheSaverLayout.isSavedBlockSegmentName("对话历史"))
        assertEquals(false, CacheSaverLayout.isSavedBlockSegmentName("回复防线守卫"))
    }

    // MARK: - insertBlock

    @Test
    fun `P4_插入一条system在最新user之后并记新分段名`() {
        val msgs = mutableListOf(m("system", "sys"), m("assistant"), m("user", "最新"))
        val sink = mutableListOf<ContextSegment>()
        val block = "## 与当前话题相关的历史对话片段\n6月14日，你说过：「好想看看」"
        CacheSaverLayout.insertBlock(msgs, historyStart = 1, block = block, segmentSink = sink)
        assertEquals(listOf("sys", "assistant", "最新", block), msgs.map { it.content })
        assertEquals("system", msgs[3].role)
        assertEquals(
            listOf(
                ContextSegment(
                    "每轮会变的内容（智能缓存）",
                    null,
                    block.length,
                    TokenEstimator.estimate(block),
                    "history",
                    fingerprint = ContextSegment.fingerprintOf("system\u0000" + block + "\u0000\u0000\u0000"),
                ),
            ),
            sink,
        )
        assertEquals(LogRequestShape.of(msgs).fingerprints[3], sink.single().fingerprint)
        assertTrue(CacheSaverLayout.SEGMENT_NAME == "每轮会变的内容（智能缓存）")
    }

    @Test
    fun `无日志收集器时只插消息到P4末尾`() {
        val msgs = mutableListOf(m("user", "u"))
        CacheSaverLayout.insertBlock(msgs, historyStart = 0, block = "B", segmentSink = null)
        assertEquals(listOf("u", "B"), msgs.map { it.content })
    }
}
