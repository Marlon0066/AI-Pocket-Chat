package com.situ.aichat.story

import android.util.Log
import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.prompt.memory.VectorMemoryService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** 端侧向量回捞命中的一条窗外往事章节（用于末条 `user` 尾针的「相关往事回忆」段）。 */
data class StoryChapterRecallHit(
    val chapterNumber: Int,
    val title: String,
    val summary: String,
    val similarity: Double,
)

/**
 * 故事章节摘要端侧本地向量索引与热窗外往事回捞服务（故事重构卷一 §3.4 · 仿 [com.situ.aichat.prompt.memory.OurDayVectorService]）。
 *
 * 职责边界：只读写 `story_chapters.embedding`（及整理后同步回写 `chapterSummary`），绝不修改章节正文、绝不调 LLM、绝不触碰聊天表。
 * 第 1 周期（`hotWindowStartChapter <= 1`）零查询、零加载 ONNX 模型秒退。
 */
@Singleton
class StoryChapterVectorService @Inject constructor(
    private val dao: StoryArchiveVectorDao,
    private val embedder: TextEmbedder,
) {

    /** 嵌入源文本（纯函数）：标题非空时拼「标题：摘要」，否则纯摘要。 */
    internal fun embedSource(title: String, summary: String): String {
        val cleanSummary = summary.trim()
        val cleanTitle = title.trim()
        return if (cleanTitle.isEmpty()) cleanSummary else "$cleanTitle：$cleanSummary"
    }

    /**
     * 方案 A 整理完成后写入单章一句话索引并当场算端侧向量（0 API 费用）。
     * 嵌入器不可用或摘要过短时照常写入 `summary` 并留 `embedding = null`，交 `EmbeddingBackfillWorker` 自愈。
     */
    suspend fun embedAndSaveSummary(chapterId: String, title: String, summary: String) {
        val cleanSummary = summary.trim()
        val bytes = if (cleanSummary.length >= MIN_SUMMARY_LENGTH && embedder.isAvailable) {
            embedSafely(embedSource(title, cleanSummary))?.let(VectorMemoryService::serializeEmbedding)
        } else {
            null
        }
        dao.updateChapterSummaryAndEmbedding(
            chapterId = chapterId,
            summary = cleanSummary.ifEmpty { null },
            embedding = bytes,
        )
    }

    /**
     * 热窗外往事语义回捞（仅查 `chapterNumber < hotWindowStartChapter`）：
     * 1. 第 1 周期（`hotWindowStartChapter <= 1`）直接返空，零 DB 查询、零模型加载；
     * 2. 检索前对窗外缺向量章做上限 [LAZY_EMBED_LIMIT] 条惰性补嵌；
     * 3. 余弦相似度 `>= thresholdPercent / 100.0` 降序取 [RECALL_TOP_K] 条，再按章号升序返回。
     */
    suspend fun recallOutsideHotWindow(
        storyId: String,
        hotWindowStartChapter: Int,
        userDirection: String?,
        latestChapterTail: String?,
        thresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT,
    ): List<StoryChapterRecallHit> {
        if (hotWindowStartChapter <= 1) return emptyList()
        if (thresholdPercent <= 0 || !embedder.isAvailable) return emptyList()

        val query = buildQuery(userDirection, latestChapterTail)
        if (query.length < MIN_SUMMARY_LENGTH) return emptyList()

        // 惰性补嵌窗外缺失向量（老故事升级/离线恢复自愈）
        val missing = dao.getMissingEmbeddingChaptersForStoryBefore(
            storyId = storyId,
            beforeChapterNumber = hotWindowStartChapter,
            limit = LAZY_EMBED_LIMIT,
        )
        for (row in missing) {
            val cleanSummary = row.chapterSummary?.trim().orEmpty()
            if (cleanSummary.length < MIN_SUMMARY_LENGTH) continue
            val vec = embedSafely(embedSource(row.title, cleanSummary)) ?: break
            dao.updateChapterEmbedding(row.id, VectorMemoryService.serializeEmbedding(vec))
        }

        val queryVec = embedSafely(query) ?: return emptyList()
        val threshold = thresholdPercent / 100.0
        val candidates = dao.getEmbeddedChaptersBefore(storyId, hotWindowStartChapter)

        return candidates.mapNotNull { row ->
            val summary = row.chapterSummary?.trim().orEmpty()
            if (summary.isEmpty()) return@mapNotNull null
            val emb = row.embedding?.let(VectorMemoryService::deserializeEmbedding) ?: return@mapNotNull null
            if (emb.size != queryVec.size) return@mapNotNull null
            val sim = VectorMemoryService.cosineSimilarity(queryVec, emb)
            if (sim < threshold) return@mapNotNull null
            StoryChapterRecallHit(
                chapterNumber = row.chapterNumber,
                title = row.title,
                summary = summary,
                similarity = sim,
            )
        }
            .sortedWith(compareByDescending<StoryChapterRecallHit> { it.similarity }.thenByDescending { it.chapterNumber })
            .take(RECALL_TOP_K)
            .sortedBy { it.chapterNumber }
    }

    /** 后台分批回填缺向量的老章节（供 `EmbeddingBackfillWorker` 末尾调用）。 */
    suspend fun backfillMissing() {
        if (!embedder.isAvailable) return
        while (true) {
            val batch = dao.getMissingEmbeddingChapters(BATCH_SIZE)
            if (batch.isEmpty()) return
            var wroteAny = false
            for (row in batch) {
                val cleanSummary = row.chapterSummary?.trim().orEmpty()
                if (cleanSummary.length < MIN_SUMMARY_LENGTH) continue
                val vec = embedSafely(embedSource(row.title, cleanSummary)) ?: return
                dao.updateChapterEmbedding(row.id, VectorMemoryService.serializeEmbedding(vec))
                wroteAny = true
            }
            if (!wroteAny) return
            delay(BACKFILL_YIELD_MS)
        }
    }

    /** 嵌入模型切换时清空全部故事章节向量（并入 `VectorMemoryService` 第 4 清）。 */
    suspend fun clearAll(): Int = dao.clearAllChapterEmbeddings()

    private suspend fun embedSafely(text: String): FloatArray? = try {
        withContext(Dispatchers.Default) { embedder.embed(text) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "端侧章节向量计算异常，按空向量降级 err=${e.javaClass.simpleName}")
        null
    }

    private fun buildQuery(userDirection: String?, latestChapterTail: String?): String =
        listOfNotNull(
            userDirection?.trim()?.takeIf { it.isNotEmpty() },
            latestChapterTail?.trim()?.takeLast(RECALL_TAIL_CHARS)?.takeIf { it.isNotEmpty() },
        ).joinToString("\n").trim().take(MAX_QUERY_CHARS)

    companion object {
        private const val TAG = "StoryChapterVector"
        const val RECALL_TOP_K = 3
        const val RECALL_TAIL_CHARS = 500
        const val MAX_QUERY_CHARS = 600
        const val MIN_SUMMARY_LENGTH = 10
        const val LAZY_EMBED_LIMIT = 8
        const val BATCH_SIZE = 16
        const val BACKFILL_YIELD_MS = 50L
        const val DEFAULT_THRESHOLD_PERCENT = 65
    }
}
