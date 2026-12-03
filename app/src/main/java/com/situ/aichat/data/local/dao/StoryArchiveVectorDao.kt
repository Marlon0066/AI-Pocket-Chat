package com.situ.aichat.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.situ.aichat.data.local.entity.StoryChapterEntity
import kotlinx.coroutines.flow.Flow

/** 热窗外已嵌入章节的轻量投影（绝不拉正文 `content` 列）。 */
data class StoryChapterVectorRow(
    val id: String,
    val chapterNumber: Int,
    val title: String,
    val chapterSummary: String?,
    val embedding: ByteArray?,
)

/** 待补建本地向量的章节轻量投影。 */
data class StoryChapterEmbedSourceRow(
    val id: String,
    val title: String,
    val chapterSummary: String?,
)

/**
 * 故事 v2 总档、热窗、批量章节索引与端侧本地向量专用 DAO（故事重构卷一 §3.1）。
 *
 * 全部写操作均为列级定向 UPDATE，绝不整行覆盖 `stories` / `story_chapters`，亦不修改 `stories.status`；
 * 仅用户手动编辑总档口（[updateMasterArchiveUserEdit]）刷新 `updatedAt`。
 */
@Dao
interface StoryArchiveVectorDao {

    /** 方案 A 后台总档整理落库：仅更新 `storyMasterArchive` 与 `lastArchiveChapter`，不动 `updatedAt` / `status`。 */
    @Query(
        "UPDATE stories SET storyMasterArchive = :archive, lastArchiveChapter = :lastArchiveChapter " +
            "WHERE id = :id",
    )
    suspend fun updateMasterArchive(id: String, archive: String?, lastArchiveChapter: Int)

    /** 用户手账编辑总档（供卷三）：同时更新 `updatedAt`。 */
    @Query("UPDATE stories SET storyMasterArchive = :archive, updatedAt = :now WHERE id = :id")
    suspend fun updateMasterArchiveUserEdit(id: String, archive: String?, now: Long)

    /** 单书整理周期覆写（null = 跟随全局）。 */
    @Query("UPDATE stories SET archiveIntervalOverride = :interval WHERE id = :id")
    suspend fun updateArchiveIntervalOverride(id: String, interval: Int?)

    /** 实时观察某故事已建端侧本地向量的章节数（供卷三透明省流舱）。 */
    @Query("SELECT COUNT(*) FROM story_chapters WHERE storyId = :storyId AND embedding IS NOT NULL")
    fun observeEmbeddedChapterCount(storyId: String): Flow<Int>

    /** 重写撞整十章且内存回滚快照缺失时的水位线自愈回退。 */
    @Query("UPDATE stories SET lastArchiveChapter = :newWatermark WHERE id = :id")
    suspend fun rollbackArchiveWatermark(id: String, newWatermark: Int)

    /** 方案 A 整理后批量回写本周期各章一句话索引与本地向量。 */
    @Query("UPDATE story_chapters SET chapterSummary = :summary, embedding = :embedding WHERE id = :chapterId")
    suspend fun updateChapterSummaryAndEmbedding(chapterId: String, summary: String?, embedding: ByteArray?)

    /** 读取热窗章节（含起始衔接章 `minChapterNumber`），按章号升序。 */
    @Query(
        "SELECT * FROM story_chapters " +
            "WHERE storyId = :storyId AND chapterNumber >= :minChapterNumber " +
            "ORDER BY chapterNumber ASC",
    )
    suspend fun getHotWindowChapters(storyId: String, minChapterNumber: Int): List<StoryChapterEntity>

    /** 读取本整理周期内的新增章节（`fromChapterExclusive < N <= toChapterInclusive`），按章号升序。 */
    @Query(
        "SELECT * FROM story_chapters " +
            "WHERE storyId = :storyId AND chapterNumber > :fromChapterExclusive " +
            "AND chapterNumber <= :toChapterInclusive " +
            "ORDER BY chapterNumber ASC",
    )
    suspend fun getChaptersInRange(
        storyId: String,
        fromChapterExclusive: Int,
        toChapterInclusive: Int,
    ): List<StoryChapterEntity>

    /** 读取热窗外已带向量的章节轻量投影（绝不拉正文）。 */
    @Query(
        "SELECT id, chapterNumber, title, chapterSummary, embedding FROM story_chapters " +
            "WHERE storyId = :storyId AND chapterNumber < :beforeChapterNumber AND embedding IS NOT NULL " +
            "ORDER BY chapterNumber ASC",
    )
    suspend fun getEmbeddedChaptersBefore(storyId: String, beforeChapterNumber: Int): List<StoryChapterVectorRow>

    /** 全局扫描缺失本地向量的有摘要章节（供 `EmbeddingBackfillWorker` 分批回填；SQL 层过滤 < 10 字防短摘要饿死后续章节）。 */
    @Query(
        "SELECT id, title, chapterSummary FROM story_chapters " +
            "WHERE embedding IS NULL AND chapterSummary IS NOT NULL AND LENGTH(TRIM(chapterSummary)) >= 10 " +
            "ORDER BY createdAt DESC LIMIT :limit",
    )
    suspend fun getMissingEmbeddingChapters(limit: Int): List<StoryChapterEmbedSourceRow>

    /** 检索前惰性补嵌本故事热窗外缺失向量的章节（SQL 层过滤 < 10 字防短摘要占满限额）。 */
    @Query(
        "SELECT id, title, chapterSummary FROM story_chapters " +
            "WHERE storyId = :storyId AND chapterNumber < :beforeChapterNumber " +
            "AND embedding IS NULL AND chapterSummary IS NOT NULL AND LENGTH(TRIM(chapterSummary)) >= 10 " +
            "ORDER BY chapterNumber DESC LIMIT :limit",
    )
    suspend fun getMissingEmbeddingChaptersForStoryBefore(
        storyId: String,
        beforeChapterNumber: Int,
        limit: Int,
    ): List<StoryChapterEmbedSourceRow>

    /** 单章回写本地向量 BLOB。 */
    @Query("UPDATE story_chapters SET embedding = :embedding WHERE id = :chapterId")
    suspend fun updateChapterEmbedding(chapterId: String, embedding: ByteArray)

    /** 切换嵌入模型时清空全部故事章节向量。 */
    @Query("UPDATE story_chapters SET embedding = NULL WHERE embedding IS NOT NULL")
    suspend fun clearAllChapterEmbeddings(): Int
}
