package com.situ.aichat.tooling.agent

import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MomentDao
import com.situ.aichat.data.local.dao.OfflineMeetingMemoryDao
import com.situ.aichat.data.local.dao.OurDayDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.prompt.memory.VectorMemoryService
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * T1-4（图纸 §7 / E5 / E11）：中英文分词、日期跨天边界、空结果反编造、3_500 字截断上限与 ONNX 异常自动降级。
 */
class AgentQueryTokenizerAndSearchFallbackTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun tokenizer_handles_mixed_cjk_latin_hybrid_and_date_boundaries() {
        val mixed = AgentQueryTokenizer.tokenize("咖啡馆 LatTe 1024")
        assertTrue(mixed.cjkNgrams.contains("咖啡"))
        assertTrue(mixed.cjkNgrams.contains("啡馆"))
        assertTrue(mixed.cjkNgrams.contains("咖啡馆"))
        assertTrue(mixed.latinTokens.contains("latte"))
        assertTrue(mixed.latinTokens.contains("1024"))

        // 混合融合权重锁定 0.55 / 0.45
        val fused = AgentQueryTokenizer.hybridScore(keywordScore = 0.4, vectorSimilarity = 0.8)
        assertEquals(0.55 * 0.8 + 0.45 * 0.4, fused, 1e-6)
        assertEquals(0.4, AgentQueryTokenizer.hybridScore(keywordScore = 0.4, vectorSimilarity = null), 1e-6)

        // 日期区间按指定时区当日 [00:00, 次日 00:00)
        val range = AgentQueryTokenizer.parseDateRange("2026-12-01", "2026-12-03", zone)
        assertNotNull(range)
        val expectedStart = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val expectedEnd = LocalDate.of(2026, 12, 4).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(expectedStart, range!!.first)
        assertEquals(expectedEnd, range.second)

        assertNull(AgentQueryTokenizer.parseDateRange(null, "invalid", zone))
    }

    @Test fun empty_history_returns_locked_anti_hallucination_guidance() = runTest {
        val messageDao = mockk<MessageDao>()
        val meetingDao = mockk<OfflineMeetingMemoryDao>()
        val momentDao = mockk<MomentDao>()
        val ourDayDao = mockk<OurDayDao>()
        val vectorService = mockk<VectorMemoryService>()

        coEvery { vectorService.generateEmbedding(any()) } returns null
        coEvery { messageDao.recentForCharacterAnalysis(any(), any()) } returns emptyList()
        coEvery { meetingDao.byCharacter(any()) } returns emptyList()
        coEvery { momentDao.searchablePostsForCharacter(any(), any(), any(), any()) } returns emptyList()
        coEvery { ourDayDao.daysInRange(any(), any(), any()) } returns emptyList()

        val service = AgentChatSearchService(messageDao, meetingDao, momentDao, ourDayDao, vectorService)
        val result = service.search(
            characterUuid = "char-empty",
            userName = "小满",
            characterName = "阿川",
            args = SearchPastChatArgs("不存在的话题", AgentSearchScope.ALL, null, null, 3),
            zone = zone,
        )
        assertEquals(
            "未找到匹配记录。可尝试更换近义词或放宽时间范围再查一次；若仍无记录，请自然表示记不太清，绝不要编造细节。",
            result,
        )
    }

    @Test fun onnx_failure_falls_back_to_keyword_and_truncates_output_within_3500_chars() = runTest {
        val messageDao = mockk<MessageDao>()
        val meetingDao = mockk<OfflineMeetingMemoryDao>()
        val momentDao = mockk<MomentDao>()
        val ourDayDao = mockk<OurDayDao>()
        val vectorService = mockk<VectorMemoryService>()

        // 模拟本地 ONNX 嵌入器抛异常：不得崩溃，必须降级纯关键词命中
        coEvery { vectorService.generateEmbedding(any()) } throws IllegalStateException("onnx unavailable")
        val longBody = "海边灯塔回忆 " + "浪花拍打礁石的声音很温柔。".repeat(120)
        val hits = (1..5).map { idx ->
            MessageEntity(
                messageUUID = "long-$idx",
                conversationUuid = "conv-$idx",
                roleRaw = "assistant",
                content = "$longBody #$idx",
                timestamp = 1_765_000_000_000L + idx * 10_000L,
            )
        }
        coEvery { messageDao.recentForCharacterAnalysis("char-1", any()) } returns hits
        coEvery { messageDao.contextBefore(any(), any(), any()) } returns emptyList()
        coEvery { messageDao.contextAfter(any(), any(), any()) } returns emptyList()
        coEvery { meetingDao.byCharacter("char-1") } returns emptyList()
        coEvery { momentDao.searchablePostsForCharacter("char-1", any(), any(), any()) } returns emptyList()
        coEvery { ourDayDao.daysInRange("char-1", any(), any()) } returns emptyList()

        val service = AgentChatSearchService(messageDao, meetingDao, momentDao, ourDayDao, vectorService)
        val out = service.search(
            characterUuid = "char-1",
            userName = "小满",
            characterName = "阿川",
            args = SearchPastChatArgs("海边灯塔", AgentSearchScope.CHAT, null, null, 5),
            zone = zone,
        )

        assertTrue("降级关键词检索仍应命中", out.contains("海边灯塔回忆"))
        assertTrue(
            "输出必须严格控制在 3_500 字上限以内，实际=${out.length}",
            out.length <= AgentChatSearchService.MAX_SEARCH_OUTPUT_CHARS,
        )
    }
}
