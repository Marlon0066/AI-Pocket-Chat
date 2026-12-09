package com.situ.aichat.tooling.agent

import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MomentDao
import com.situ.aichat.data.local.dao.OfflineMeetingMemoryDao
import com.situ.aichat.data.local.dao.OurDayDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.MomentPostEntity
import com.situ.aichat.data.local.entity.OfflineMeetingMemoryEntity
import com.situ.aichat.data.local.entity.OurDayEntity
import com.situ.aichat.prompt.memory.VectorMemoryService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T1-2（图纸 §7 / E3）：严格角色隔离验证——角色 A 检索角色 B 专属关键词时，
 * 聊天、见面回忆、朋友圈、「我们的日子」四路零漏出角色 B 数据。
 */
class AgentChatSearchIsolationTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun character_a_never_receives_character_b_records_across_all_four_tables() = runTest {
        val messageDao = mockk<MessageDao>()
        val meetingDao = mockk<OfflineMeetingMemoryDao>()
        val momentDao = mockk<MomentDao>()
        val ourDayDao = mockk<OurDayDao>()
        val vectorService = mockk<VectorMemoryService>()

        val msgA = MessageEntity(
            messageUUID = "a-msg-1",
            conversationUuid = "conv-a",
            roleRaw = "user",
            content = "我们在桂花咖啡馆喝了拿铁",
            timestamp = 1_765_000_000_000L,
        )
        val msgB = MessageEntity(
            messageUUID = "b-msg-1",
            conversationUuid = "conv-b",
            roleRaw = "user",
            content = "极光天文台秘密暗号X99",
            timestamp = 1_765_000_100_000L,
        )
        val meetingB = OfflineMeetingMemoryEntity(
            uuid = "meet-b",
            characterUuid = "char-b",
            startedAtMillis = 1_765_000_200_000L,
            location = "极光天文台",
            activity = "观星",
            summary = "和角色B在极光天文台许愿",
            createdAtMillis = 1L,
            updatedAtMillis = 1L,
        )
        val momentA = MomentPostEntity(
            uuid = "mom-a",
            content = "桂花拿铁很香",
            timestamp = 1_765_000_300_000L,
            authorTypeRaw = "character",
            characterUuid = "char-a",
        )
        val momentBLeaked = MomentPostEntity(
            uuid = "mom-b",
            content = "极光天文台秘密暗号X99",
            timestamp = 1_765_000_350_000L,
            authorTypeRaw = "character",
            characterUuid = "char-b",
        )
        val dayB = OurDayEntity(
            uuid = "day-b",
            characterUuid = "char-b",
            dayKey = "2026-12-01",
            factLine = "去极光天文台看星星",
            createdAtMillis = 1L,
            updatedAtMillis = 1L,
        )

        coEvery { vectorService.generateEmbedding(any()) } returns null
        coEvery { messageDao.recentForCharacterAnalysis("char-a", any()) } returns listOf(msgA)
        coEvery { messageDao.recentForCharacterAnalysis("char-b", any()) } returns listOf(msgB)
        coEvery { messageDao.contextBefore(any(), any(), any()) } returns emptyList()
        coEvery { messageDao.contextAfter(any(), any(), any()) } returns emptyList()
        coEvery { meetingDao.byCharacter("char-a") } returns emptyList()
        coEvery { meetingDao.byCharacter("char-b") } returns listOf(meetingB)
        // 即使模拟 DAO 误塞入角色 B 朋友圈，服务层 Kotlin 复核也必须拦住
        coEvery { momentDao.searchablePostsForCharacter("char-a", any(), any(), any()) } returns listOf(momentA, momentBLeaked)
        coEvery { ourDayDao.daysInRange("char-a", any(), any()) } returns emptyList()
        coEvery { ourDayDao.daysInRange("char-b", any(), any()) } returns listOf(dayB)

        val service = AgentChatSearchService(messageDao, meetingDao, momentDao, ourDayDao, vectorService)

        val resultForBKeyword = service.search(
            characterUuid = "char-a",
            userName = "小满",
            characterName = "阿川",
            args = SearchPastChatArgs("极光天文台", AgentSearchScope.ALL, null, null, 5),
            zone = zone,
        )
        assertEquals(AgentChatSearchService.NO_MATCH_GUIDANCE, resultForBKeyword)
        assertFalse(resultForBKeyword.contains("极光天文台"))
        assertFalse(resultForBKeyword.contains("X99"))

        // 确认所有 DAO 只按 char-a 查询，绝未触碰 char-b
        coVerify(exactly = 0) { messageDao.recentForCharacterAnalysis("char-b", any()) }
        coVerify(exactly = 0) { meetingDao.byCharacter("char-b") }
        coVerify(exactly = 0) { ourDayDao.daysInRange("char-b", any(), any()) }

        // 查角色 A 自身数据则正常命中
        val resultForAKeyword = service.search(
            characterUuid = "char-a",
            userName = "小满",
            characterName = "阿川",
            args = SearchPastChatArgs("桂花咖啡馆", AgentSearchScope.ALL, null, null, 5),
            zone = zone,
        )
        assertTrue(resultForAKeyword.contains("桂花咖啡馆"))
        assertTrue(resultForAKeyword.contains("小满"))
    }
}
