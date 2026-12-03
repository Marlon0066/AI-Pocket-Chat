package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.dao.StoryChapterEmbedSourceRow
import com.situ.aichat.data.local.dao.StoryChapterVectorRow
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.prompt.memory.VectorMemoryService
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T1-5（故事重构卷一 §7 · E1 / E15）：[StoryChapterVectorService] 端侧本地向量回捞与回填测试。
 */
class StoryChapterVectorServiceTest {

    private lateinit var dao: StoryArchiveVectorDao
    private lateinit var embedder: TextEmbedder
    private lateinit var service: StoryChapterVectorService

    @Before
    fun setUp() {
        dao = mockk(relaxed = true)
        embedder = mockk(relaxed = true)
        service = StoryChapterVectorService(dao, embedder)
    }

    private fun vec(x: Float, y: Float): FloatArray = floatArrayOf(x, y)
    private fun bytes(x: Float, y: Float): ByteArray = VectorMemoryService.serializeEmbedding(vec(x, y))

    @Test
    fun firstCycle_hotWindowStartAtMost1_returnsEmptyWithoutTouchingDaoOrEmbedder() = runBlocking {
        val hits = service.recallOutsideHotWindow(
            storyId = "s1",
            hotWindowStartChapter = 1,
            userDirection = "去渡口查当年怀表的真相",
            latestChapterTail = "夜雨拍打在老渡口木桩上，沈砚停下脚步。",
        )
        assertTrue(hits.isEmpty())
        verify(exactly = 0) { embedder.isAvailable }
        coVerify(exactly = 0) { dao.getMissingEmbeddingChaptersForStoryBefore(any(), any(), any()) }
        coVerify(exactly = 0) { dao.getEmbeddedChaptersBefore(any(), any()) }
    }

    @Test
    fun secondCycle_recallsTop3AboveThresholdSortedByChapterAsc() = runBlocking {
        every { embedder.isAvailable } returns true
        coEvery { dao.getMissingEmbeddingChaptersForStoryBefore("s1", 10, 8) } returns emptyList()
        every { embedder.embed(any()) } returns vec(1f, 0f)
        coEvery { dao.getEmbeddedChaptersBefore("s1", 10) } returns listOf(
            StoryChapterVectorRow("c1", 1, "雨夜", "第一章渡口遇见旧怀表线索", bytes(0.95f, 0.31f)),
            StoryChapterVectorRow("c2", 2, "低分", "完全无关的买菜日常剧情", bytes(0.2f, 0.98f)),
            StoryChapterVectorRow("c5", 5, "茶馆", "第五章茶馆听见怀表来历", bytes(0.99f, 0.14f)),
            StoryChapterVectorRow("c7", 7, "旧信", "第七章发现老钟表匠遗信", bytes(0.80f, 0.60f)),
            StoryChapterVectorRow("c9", 9, "灯塔", "第九章灯塔下重提旧怀表", bytes(0.90f, 0.43f)),
        )

        val hits = service.recallOutsideHotWindow(
            storyId = "s1",
            hotWindowStartChapter = 10,
            userDirection = "追查旧怀表的来历",
            latestChapterTail = "他攥紧了手里冰凉的黄铜怀表。",
            thresholdPercent = 65,
        )

        // 应选中 Top 3（c5:0.99, c1:0.95, c9:0.90），淘汰 c7(0.80) 与 c2(0.20)，并按章号升序返回 [1, 5, 9]
        assertEquals(listOf(1, 5, 9), hits.map { it.chapterNumber })
        coVerify(exactly = 1) { dao.getEmbeddedChaptersBefore("s1", 10) }
    }

    @Test
    fun lazyBackfill_respectsLimit8BeforeQuery() = runBlocking {
        every { embedder.isAvailable } returns true
        val missing = (1..8).map { StoryChapterEmbedSourceRow("m$it", "第${it}章", "这是一条超过十字的合法章节摘要记录$it") }
        coEvery { dao.getMissingEmbeddingChaptersForStoryBefore("s1", 10, 8) } returns missing
        every { embedder.embed(any()) } returns vec(1f, 0f)
        coEvery { dao.updateChapterEmbedding(any(), any()) } just Runs
        coEvery { dao.getEmbeddedChaptersBefore("s1", 10) } returns emptyList()

        service.recallOutsideHotWindow("s1", 10, "追查渡口怀表的下落与真相", null)

        coVerify(exactly = 1) { dao.getMissingEmbeddingChaptersForStoryBefore("s1", 10, 8) }
        coVerify(exactly = 8) { dao.updateChapterEmbedding(any(), any()) }
    }

    @Test
    fun zeroThresholdOrUnavailableEmbedder_returnsEmpty() = runBlocking {
        every { embedder.isAvailable } returns false
        assertTrue(service.recallOutsideHotWindow("s1", 10, "追查渡口怀表真相", null, 65).isEmpty())

        every { embedder.isAvailable } returns true
        assertTrue(service.recallOutsideHotWindow("s1", 10, "追查渡口怀表真相", null, 0).isEmpty())
    }

    @Test
    fun backfillMissing_usesBatchSize16_andClearAllDelegates() = runBlocking {
        every { embedder.isAvailable } returns true
        val batch = listOf(StoryChapterEmbedSourceRow("c1", "章一", "这是一条足够长的章节摘要内容"))
        coEvery { dao.getMissingEmbeddingChapters(16) } returnsMany listOf(batch, emptyList())
        every { embedder.embed(any()) } returns vec(1f, 0f)
        coEvery { dao.updateChapterEmbedding("c1", any()) } just Runs
        coEvery { dao.clearAllChapterEmbeddings() } returns 4

        service.backfillMissing()
        coVerify(exactly = 2) { dao.getMissingEmbeddingChapters(16) }
        coVerify(exactly = 1) { dao.updateChapterEmbedding("c1", any()) }
        assertEquals(4, service.clearAll())
    }

    @Test
    fun embedAndSaveSummary_onnxException_stillPersistsSummaryWithNullEmbedding() = runBlocking {
        every { embedder.isAvailable } returns true
        every { embedder.embed(any()) } throws IllegalStateException("onnx runtime failure")
        coEvery { dao.updateChapterSummaryAndEmbedding(any(), any(), any()) } just Runs

        service.embedAndSaveSummary("c9", "雨夜", "沈砚在旧渡口找到了关键怀表并确认幕后黑手。")

        coVerify(exactly = 1) {
            dao.updateChapterSummaryAndEmbedding(
                chapterId = "c9",
                summary = "沈砚在旧渡口找到了关键怀表并确认幕后黑手。",
                embedding = null,
            )
        }
    }
}
