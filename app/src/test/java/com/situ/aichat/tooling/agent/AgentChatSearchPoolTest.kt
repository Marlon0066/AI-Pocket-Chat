package com.situ.aichat.tooling.agent

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MessageEmbeddingDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.prompt.memory.MeetingArchiveVectorService
import com.situ.aichat.prompt.memory.MessageEmbeddingMemoryPool
import com.situ.aichat.prompt.memory.OurDayVectorService
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.prompt.memory.VectorMemoryService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4：[AgentChatSearchService] 热池共享零 BLOB 读取与冷路逐字等价，以及删消息/标脏后零幽灵分测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AgentChatSearchPoolTest {

    private lateinit var db: AppDatabase
    private val embedder = mockk<TextEmbedder>()
    private val queryVec = floatArrayOf(1f, 0f, 0f, 0f)
    private val zone = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        every { embedder.embed(any()) } returns queryVec

        db.characterDao().upsert(CharacterEntity(uuid = "c1", name = "林晚", creationDate = 0L))
        db.conversationDao().upsert(ConversationEntity(uuid = "conv-1", title = "主会话", characterUuid = "c1", creationDate = 0L))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun warmPoolHit_usesNoEmbeddingDao_matchesColdPathBitForBit_andDropsDeletedGhost() = runBlocking {
        val embMatch = VectorMemoryService.serializeEmbedding(floatArrayOf(0.95f, 0.3122499f, 0f, 0f))
        val embOther = VectorMemoryService.serializeEmbedding(floatArrayOf(0f, 1f, 0f, 0f))
        db.messageDao().upsert(
            MessageEntity("m1", "conv-1", "user", "那天我们在海边咖啡馆喝了焦糖拿铁", 1_700_000_000_000L, embedding = embMatch),
        )
        db.messageDao().upsert(
            MessageEntity("m2", "conv-1", "assistant", "我记得那家咖啡馆窗外能看到橘色晚霞", 1_700_000_060_000L, embedding = embMatch),
        )
        db.messageDao().upsert(
            MessageEntity("m3", "conv-1", "user", "平时聊的无关日常琐事", 1_700_000_120_000L, embedding = embOther),
        )

        val noEmbeddingCalls = AtomicInteger(0)
        val fullBlobCalls = AtomicInteger(0)
        val countingEmbeddingDao = object : MessageEmbeddingDao by db.messageEmbeddingDao() {
            override suspend fun recentForCharacterSearchNoEmbedding(characterUuid: String, limit: Int): List<MessageEntity> {
                noEmbeddingCalls.incrementAndGet()
                return db.messageEmbeddingDao().recentForCharacterSearchNoEmbedding(characterUuid, limit)
            }
        }
        val countingMessageDao = object : MessageDao by db.messageDao() {
            override suspend fun recentForCharacterAnalysis(characterUuid: String, limit: Int): List<MessageEntity> {
                fullBlobCalls.incrementAndGet()
                return db.messageDao().recentForCharacterAnalysis(characterUuid, limit)
            }
        }

        val archiveIndex = mockk<MeetingArchiveVectorService>()
        val ourDayIndex = mockk<OurDayVectorService>()
        coEvery { archiveIndex.retrieval(any(), any(), any()) } returns MeetingArchiveVectorService.Retrieval(emptyList(), emptySet())
        coEvery { ourDayIndex.retrieval(any(), any(), any(), any()) } returns OurDayVectorService.Retrieval(emptyList())

        val pool = MessageEmbeddingMemoryPool(db, countingEmbeddingDao, db.conversationDao())
        val vectorMemory = VectorMemoryService(
            db.messageDao(), db.conversationDao(), embedder, archiveIndex, ourDayIndex, mockk(relaxed = true), pool,
        )
        // 先预热角色向量池
        pool.getOrLoad("c1", listOf("conv-1"))
        assertTrue(pool.isCharacterCached("c1"))

        val warmSearchService = AgentChatSearchService(
            countingMessageDao, db.offlineMeetingMemoryDao(), db.momentDao(), db.ourDayDao(), vectorMemory, pool,
        )
        val coldSearchService = AgentChatSearchService(
            db.messageDao(), db.offlineMeetingMemoryDao(), db.momentDao(), db.ourDayDao(), vectorMemory, MessageEmbeddingMemoryPool.noop(),
        )

        val args = SearchPastChatArgs(query = "海边咖啡馆焦糖拿铁", dateFrom = null, dateTo = null, scope = AgentSearchScope.CHAT, limit = 5)
        val warmOutput = warmSearchService.search("c1", "阿远", "林晚", args, zone = zone)
        val coldOutput = coldSearchService.search("c1", "阿远", "林晚", args, zone = zone)

        assertEquals("热池命中应走无向量列 DAO", 1, noEmbeddingCalls.get())
        assertEquals("热池命中不应走带 BLOB 的 recentForCharacterAnalysis", 0, fullBlobCalls.get())
        assertEquals("热池与冷路输出必须逐字一致", coldOutput, warmOutput)
        assertTrue(warmOutput.contains("焦糖拿铁"))

        // 绕过仓库直删 m1：热池检测到指纹变化 / 标脏后自动回退冷路新鲜读，绝不返回幽灵分
        db.messageDao().deleteByUuid("m1")
        val afterDelete = warmSearchService.search(
            "c1", "阿远", "林晚", SearchPastChatArgs(query = "焦糖拿铁", dateFrom = null, dateTo = null, scope = AgentSearchScope.CHAT, limit = 5), zone = zone,
        )
        assertEquals("删消息后应回退新鲜库读", 1, fullBlobCalls.get())
        assertFalse("绝不可返回已删消息", afterDelete.contains("焦糖拿铁"))
    }
}
