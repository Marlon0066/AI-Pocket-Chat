package com.situ.aichat.story

import android.util.Log
import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 方案 A · 每 N 章后台单轨《故事总档》+ 本周期各章一句话索引与端侧本地向量整理服务（故事重构卷一 §3.4）。
 *
 * 严格红线：
 * - 整理调用走创作槽（无独立结构化槽）、显式传 [OpenRouterCacheControlMode.DISABLED]、`LogSource.STORY_ARCHIVE`；
 * - 仅列级写 `storyMasterArchive` 与 `lastArchiveChapter`，绝不修改 `stories.status` 或 `stories.updatedAt`；
 * - 三重保命验收闸失败保旧档并计失败，连续失败 [MAX_ARCHIVE_FAILURES] 次本进程熔断（手动触发可复位）；
 * - 日志绝不打印故事正文、总档正文或摘要内容。
 */
@Singleton
class StoryMasterArchiveService @Inject constructor(
    private val storyRepository: StoryRepository,
    private val archiveDao: StoryArchiveVectorDao,
    private val chapterVectorService: StoryChapterVectorService,
    private val contextLog: ContextLogService,
    private val settingsRepository: SettingsRepository,
) {

    /** 整理前状态内存快照（供重写撞整十章时无损复原热窗，零新 DB 列）。 */
    data class ArchiveRollbackSnapshot(
        val previousArchive: String?,
        val previousWatermark: Int,
        val archivedAtChapter: Int,
    )

    private val failureCounts = ConcurrentHashMap<String, Int>()

    /** 方案 A 触发条件纯判定（§3.4 锁定）。 */
    internal fun shouldTriggerArchive(
        chaptersSinceArchive: Int,
        interval: Int,
        hotWindowTokens: Int,
        hotWindowSoftCapTokens: Int,
        forceArchiveNow: Boolean,
    ): Boolean {
        if (chaptersSinceArchive <= 0) return false
        return forceArchiveNow ||
            chaptersSinceArchive >= interval ||
            (chaptersSinceArchive >= 2 && hotWindowTokens >= hotWindowSoftCapTokens)
    }

    /** 写章后按当前全局/单书周期与模型族充裕软上限判定是否触发整理。 */
    internal suspend fun shouldTriggerAfterChapter(
        story: StoryEntity,
        currentChapter: Int,
        hotWindowTokens: Int,
        creationConfig: ApiConfigValues,
        forceArchiveNow: Boolean,
    ): Boolean {
        val globalInterval = settingsRepository.getAppSettings().sanitizedStoryArchiveInterval
        val interval = StoryContextBudgetPolicy.effectiveArchiveInterval(story.archiveIntervalOverride, globalInterval)
        val chaptersSinceArchive = currentChapter - story.lastArchiveChapter
        val softCap = StoryContextBudgetPolicy.hotWindowSoftCapTokens(creationConfig)
        return shouldTriggerArchive(
            chaptersSinceArchive = chaptersSinceArchive,
            interval = interval,
            hotWindowTokens = hotWindowTokens,
            hotWindowSoftCapTokens = softCap,
            forceArchiveNow = forceArchiveNow,
        )
    }

    /**
     * 执行一次总档整理 + 本周期各章一句话索引回写 + 端侧 bge 本地向量化。
     *
     * @return 成功落库返回整理前的 [ArchiveRollbackSnapshot]；未通过验收闸 / 熔断 / 无新增章返回 `null`。
     */
    suspend fun consolidate(
        storyId: String,
        currentChapter: Int,
        creationConfig: ApiConfigValues,
        manual: Boolean = false,
    ): ArchiveRollbackSnapshot? {
        if (manual) {
            failureCounts.remove(storyId)
        }
        val failedCount = failureCounts[storyId] ?: 0
        if (failedCount >= MAX_ARCHIVE_FAILURES) {
            Log.i(TAG, "总档整理熔断跳过 story=${storyId.take(8)} failedCount=$failedCount")
            return null
        }

        val story = storyRepository.getStory(storyId) ?: return null
        val previousWatermark = story.lastArchiveChapter
        if (currentChapter <= previousWatermark) return null

        val periodChapters = archiveDao.getChaptersInRange(
            storyId = storyId,
            fromChapterExclusive = previousWatermark,
            toChapterInclusive = currentChapter,
        )
        if (periodChapters.isEmpty()) return null

        val roleNames = storyRepository.getRoles(storyId).map { it.roleName }
        val fullTextBudget = StoryContextBudgetPolicy.consolidationFullTextBudget(creationConfig)
        val messages = listOf(
            ChatMessageDto(role = "system", content = StoryMasterArchivePrompts.buildSystemPrompt(story.genre)),
            ChatMessageDto(
                role = "user",
                content = StoryMasterArchivePrompts.buildUserPrompt(
                    roleNames = roleNames,
                    existingArchive = story.storyMasterArchive,
                    lastArchiveChapter = previousWatermark,
                    periodChapters = periodChapters,
                    fullTextBudgetTokens = fullTextBudget,
                ),
            ),
        )

        var finishReason: String? = null
        val rawOutput = try {
            contextLog.completion(
                source = LogSource.STORY_ARCHIVE,
                characterName = "",
                config = creationConfig,
                messages = messages,
                temperature = ARCHIVE_TEMPERATURE,
                maxTokens = StoryContextBudgetPolicy.preferredBackgroundMaxTokens(
                    StoryContextBudgetPolicy.ARCHIVE_MAX_TOKENS,
                    creationConfig.isThinkingModel,
                ),
                onFinishReason = { finishReason = it },
                cacheControlMode = OpenRouterCacheControlMode.DISABLED,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failureCounts.merge(storyId, 1, Int::plus)
            Log.w(TAG, "总档整理请求失败 story=${storyId.take(8)} ch=$currentChapter err=${e.javaClass.simpleName}")
            return null
        }

        val parsed = StoryMasterArchivePrompts.parseArchiveAndIndex(rawOutput)
        val archiveBody = parsed.archiveBody

        // 三重保命验收闸（仅校验上半部《故事总档》）
        val truncated = LlmClient.isLengthTruncated(finishReason)
        val overLimit = archiveBody.length > StoryMasterArchivePrompts.ARCHIVE_REJECT_CHAR_LIMIT
        val missingNames = StoryMasterArchivePrompts.missingProtectedNames(story.storyMasterArchive, archiveBody)
        if (archiveBody.isBlank() || truncated || overLimit || missingNames.isNotEmpty()) {
            failureCounts.merge(storyId, 1, Int::plus)
            Log.w(
                TAG,
                "总档整理未通过验收闸 story=${storyId.take(8)} len=${archiveBody.length} " +
                    "finish=$finishReason missingNames=${missingNames.size}",
            )
            return null
        }

        val snapshot = ArchiveRollbackSnapshot(
            previousArchive = story.storyMasterArchive,
            previousWatermark = previousWatermark,
            archivedAtChapter = currentChapter,
        )
        archiveDao.updateMasterArchive(storyId, archiveBody, currentChapter)
        failureCounts.remove(storyId)

        // 同步批写本周期各章一句话索引并当场算端侧 bge 本地向量（缺某章索引则回落正文前 80 字）
        for (ch in periodChapters) {
            val summary = parsed.chapterIndexes[ch.chapterNumber]?.takeIf { it.isNotBlank() }
                ?: StoryTextSanitizer.sanitize(ch.content).take(TEMP_PREVIEW_SUMMARY_CHARS)
            chapterVectorService.embedAndSaveSummary(ch.id, ch.title, summary)
        }

        Log.d(
            TAG,
            "总档整理完成 story=${storyId.take(8)} ch=${previousWatermark + 1}..$currentChapter " +
                "archiveLen=${archiveBody.length} indexed=${parsed.chapterIndexes.size}/${periodChapters.size}",
        )
        return snapshot
    }

    companion object {
        private const val TAG = "StoryMasterArchive"
        const val MAX_ARCHIVE_FAILURES = 2
        const val TEMP_PREVIEW_SUMMARY_CHARS = 80
        private const val ARCHIVE_TEMPERATURE = 0.1
    }
}
