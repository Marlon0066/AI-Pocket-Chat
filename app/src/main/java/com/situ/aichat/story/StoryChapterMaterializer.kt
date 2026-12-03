package com.situ.aichat.story

import android.util.Log
import com.situ.aichat.data.local.dao.StoryChapterCacheRow
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 故事章节落库器（故事重构 v2 纯正文单口）。
 *
 * 承载「一章纯正文生成结果 → Room」的持久化编排：[materializePureProseChapter] 与重写准备 [prepareRewrite]。
 * D1 安全：叙事字段经 [StoryRepository.updateNarrativeState] 定向写、缓存经 refreshChapterCaches 定向写，两组列不互相 clobber。
 */
@Singleton
class StoryChapterMaterializer @Inject constructor(
    private val storyRepository: StoryRepository,
) {

    /**
     * 故事重构 v2 纯正文落库口：
     * - 剥 `<think>` 与旧标签后判空（空抛 [StoryGenerationError.EmptyResponse]）；
     * - 恒写 `hasChoice = false`、`choicePrompt = null`、`choiceOptions = null`、`aiSuggestedEnding = false`、`unlockAt = null`；
     * - 保存 [sentUserPrompt] 供同周期热缓存原样回放；临时目录预览摘要取正文前 80 字（满 N 章由总档整理升级为一句话索引）；
     * - 状态机仅 `COMPLETED`（大结局）或 `SERIALIZING`，绝不进入 `waitingChoice`/`paused`；消费重写接力棒并清空一次性指令。
     */
    internal suspend fun materializePureProseChapter(
        rawTitle: String,
        rawBody: String,
        sentUserPrompt: String,
        chapterNumber: Int,
        story: StoryEntity,
        nowMillis: Long,
    ): StoryChapterEntity {
        val cleanedBody = StoryTextSanitizer.sanitize(StoryTextCleaning.cleanContentThinkingTags(rawBody))
        if (cleanedBody.isBlank()) throw StoryGenerationError.EmptyResponse

        val finalTitle = rawTitle.trim().take(StoryStreamTitleParser.MAX_TITLE_CHARS).ifEmpty { "第${chapterNumber}章" }
        val decision = StoryGenerationPolicy.decideStatus(
            requestedEndingType = story.requestedEndingType,
            hasChoice = false,
        )
        val carriedDraftJson = story.pendingRewriteDraftJson?.takeIf { story.rewriteInstruction != null }
        val tempSummary = cleanedBody.take(TEMP_PREVIEW_SUMMARY_CHARS)

        val chapter = StoryChapterEntity(
            storyId = story.id,
            chapterNumber = chapterNumber,
            title = finalTitle,
            teaser = null,
            createdAt = nowMillis,
            content = cleanedBody,
            mood = "peaceful",
            hasChoice = false,
            choicePrompt = null,
            choiceOptions = null,
            aiSuggestedEnding = false,
            chapterSummary = tempSummary,
            unlockAt = null,
            previousDraftJson = carriedDraftJson,
            sentUserPrompt = sentUserPrompt,
            embedding = null,
        )
        storyRepository.insertChapter(chapter)
        if (carriedDraftJson != null) storyRepository.clearPendingRewriteDraft(story.id)

        val newFinalEndingType =
            if (decision.status == StoryStatus.COMPLETED && story.requestedEndingType != null) story.requestedEndingType
            else story.finalEndingType

        StoryStateTransitions.check(story.status, decision.status, "StoryChapterMaterializer.materializePureProseChapter")
        storyRepository.updateNarrativeState(
            id = story.id,
            storySummary = story.storySummary,
            currentArc = story.currentArc,
            characterStates = story.characterStates,
            openThreads = story.openThreads,
            pendingChapterBeats = null,
            storyBible = story.storyBible,
            status = decision.status,
            maxChapters = story.maxChapters,
            autoExtendCount = story.autoExtendCount,
            requestedEndingType = if (decision.clearRequestedEnding) null else story.requestedEndingType,
            requestedEndingDetail = if (decision.clearRequestedEnding) null else story.requestedEndingDetail,
            rewriteInstruction = null,
            finalEndingType = newFinalEndingType,
            intimacyLedger = story.intimacyLedger,
            sceneState = story.sceneState,
            sceneLedger = story.sceneLedger,
            updatedAt = nowMillis,
        )
        storyRepository.refreshChapterCaches(story.id, explicitLatest = chapter.toCacheRow())
        Log.d(TAG, "纯正文落库：story=${story.id.take(8)} ch=$chapterNumber len=${cleanedBody.length} status=${decision.status}")
        return chapter
    }

    /**
     * 删除最新章并还原故事状态，准备重新生成：
     * 先存「上一版」快照 → 删最新章 → 设重写指令 + 复位 serializing → 刷新缓存。
     */
    internal suspend fun prepareRewrite(
        story: StoryEntity,
        latestChapter: StoryChapterEntity,
        instruction: String?,
        nowMillis: Long,
    ) {
        val chapterNumber = latestChapter.chapterNumber
        val newBible = StoryGenerationPolicy.rollbackBible(story.storyBible, chapterNumber)

        val previous = storyRepository.getChapterMetaBefore(story.id, chapterNumber)
        val restoredSummary = previous?.chapterSummary?.takeIf { it.isNotEmpty() } ?: story.storySummary

        storyRepository.setPendingRewriteDraft(
            story.id,
            StoryChapterDraft.encode(StoryChapterDraft.fromEntity(latestChapter)),
        )

        storyRepository.deleteChapter(latestChapter.id)

        StoryStateTransitions.check(story.status, StoryStatus.SERIALIZING, "StoryChapterMaterializer.prepareRewrite")
        storyRepository.updateRewriteState(
            id = story.id,
            storyBible = newBible,
            storySummary = restoredSummary,
            rewriteInstruction = instruction ?: "",
            status = StoryStatus.SERIALIZING,
            pendingChapterBeats = null,
            intimacyLedger = story.intimacyLedger,
            sceneState = null,
            sceneLedger = story.sceneLedger,
            updatedAt = nowMillis,
        )

        storyRepository.refreshChapterCaches(story.id, explicitLatest = previous?.toCacheRow())
        Log.d(TAG, "重写准备：删第 $chapterNumber 章，回滚至上一章并复位 serializing")
    }

    private fun StoryChapterEntity.toCacheRow(): StoryChapterCacheRow =
        StoryChapterCacheRow(chapterNumber, title, createdAt, hasChoice, userChoice)

    private companion object {
        const val TAG = "StoryGeneration"
        const val TEMP_PREVIEW_SUMMARY_CHARS = 80
    }
}
