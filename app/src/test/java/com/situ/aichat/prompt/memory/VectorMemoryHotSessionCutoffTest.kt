package com.situ.aichat.prompt.memory

import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.dao.EmbeddedMessageRow
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MessageEmbeddingDao
import com.situ.aichat.data.local.entity.ConversationEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-2（热聊缓存冻结与闲时无损收口 §7 · E6）：
 * 验证 `VectorMemoryService.searchRelevantMemories` 传 `windowCutoffOverrideMillis` 时跳过 `recentOnlineUserTimestamps`、
 * 精准排除锚点及之后消息并向 `ourDayIndex` 透传同一切点；传 null 时保持原逻辑。
 */
class VectorMemoryHotSessionCutoffTest {

    private val messageDao = mockk<MessageDao>()
    private val messageEmbeddingDao = mockk<MessageEmbeddingDao>()
    private val conversationDao = mockk<ConversationDao>()
    private val embedder = mockk<TextEmbedder>()
    private val archiveIndex = mockk<MeetingArchiveVectorService>()
    private val ourDayIndex = mockk<OurDayVectorService>()
    private lateinit var service: VectorMemoryService

    private val queryText = "还记得那次一起看海边日落吗"
    private val vec = floatArrayOf(1f, 0f, 0f, 0f)
    private val vecBytes = VectorMemoryService.serializeEmbedding(vec)

    @Before
    fun setUp() {
        service = VectorMemoryService(
            messageDao,
            conversationDao,
            embedder,
            archiveIndex,
            ourDayIndex,
            mockk(relaxed = true),
            MessageEmbeddingMemoryPool.cursorOnly(messageEmbeddingDao),
        )
        every { embedder.embed(queryText) } returns vec
        coEvery { archiveIndex.retrieval(any(), any(), any()) } returns
            MeetingArchiveVectorService.Retrieval(emptyList(), emptySet())
        coEvery { ourDayIndex.retrieval(any(), any(), any(), any()) } returns
            OurDayVectorService.Retrieval(emptyList())
        coEvery { conversationDao.getByCharacter("char1") } returns listOf(
            ConversationEntity(uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L),
        )
    }

    @Test
    fun `传windowCutoffOverrideMillis时跳过recentOnlineUserTimestamps并排除锚点后消息`() = runBlocking {
        val anchorTs = 5_000L
        val oldMsg = EmbeddedMessageRow(
            messageUUID = "m-old",
            conversationUuid = "conv1",
            roleRaw = "user",
            content = "早些时候我们在海边看了特别美的日落",
            timestamp = 3_000L,
            imageRelativePath = null,
            mediaMemorySummary = "",
            embedding = vecBytes,
            isOfflineMode = false,
            offlineSessionId = null,
            messageKindRaw = "plain_text",
        )
        val inHotWindowMsg = EmbeddedMessageRow(
            messageUUID = "m-hot",
            conversationUuid = "conv1",
            roleRaw = "user",
            content = "刚刚热聊窗口里又提到海边日落了",
            timestamp = 6_000L,
            imageRelativePath = null,
            mediaMemorySummary = "",
            embedding = vecBytes,
            isOfflineMode = false,
            offlineSessionId = null,
            messageKindRaw = "plain_text",
        )
        coEvery { messageEmbeddingDao.getEmbeddedPageFirst("conv1", any()) } returns listOf(inHotWindowMsg, oldMsg)
        coEvery { messageEmbeddingDao.getEmbeddedPageAfter("conv1", any(), any(), any()) } returns emptyList()

        val result = service.searchRelevantMemories(
            query = queryText,
            characterUuid = "char1",
            currentConversationUuid = "conv1",
            userName = "阿远",
            characterName = "林晚",
            shortTermLength = 30,
            thresholdPercent = 65,
            windowCutoffOverrideMillis = anchorTs,
        )

        coVerify(exactly = 0) { messageDao.recentOnlineUserTimestamps(any(), any()) }
        coVerify(exactly = 1) { ourDayIndex.retrieval(any(), "char1", any(), anchorTs) }
        assertEquals("仅应召回锚点之前的旧消息", 1, result.size)
        assertTrue(result.single().contains("早些时候"))
    }

    @Test
    fun `传null时沿用recentOnlineUserTimestamps原逻辑`() = runBlocking {
        val msg = EmbeddedMessageRow(
            messageUUID = "m-1",
            conversationUuid = "conv1",
            roleRaw = "user",
            content = "旧窗口之外的海边日落回忆记录",
            timestamp = 1_000L,
            imageRelativePath = null,
            mediaMemorySummary = "",
            embedding = vecBytes,
            isOfflineMode = false,
            offlineSessionId = null,
            messageKindRaw = "plain_text",
        )
        coEvery { messageDao.recentOnlineUserTimestamps("conv1", 2) } returns listOf(4_000L, 2_000L)
        coEvery { messageEmbeddingDao.getEmbeddedPageFirst("conv1", any()) } returns listOf(msg)
        coEvery { messageEmbeddingDao.getEmbeddedPageAfter("conv1", any(), any(), any()) } returns emptyList()

        val result = service.searchRelevantMemories(
            query = queryText,
            characterUuid = "char1",
            currentConversationUuid = "conv1",
            userName = "阿远",
            characterName = "林晚",
            shortTermLength = 2,
            thresholdPercent = 65,
            windowCutoffOverrideMillis = null,
        )

        coVerify(exactly = 1) { messageDao.recentOnlineUserTimestamps("conv1", 2) }
        coVerify(exactly = 1) { ourDayIndex.retrieval(any(), "char1", any(), 2_000L) }
        assertEquals(1, result.size)
    }
}
