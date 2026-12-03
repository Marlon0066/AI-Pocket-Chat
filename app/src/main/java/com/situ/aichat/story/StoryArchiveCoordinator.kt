package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.remote.llm.ApiConfigValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 方案 A per-storyId 后台总档整理单飞调度器（故事重构卷一 §3.4 · 仿 [StoryCompressionCoordinator]）。
 *
 * - 平时写第 1～N-1 章且未超充裕软上限时空过零 LLM 调用；
 * - 满 N 章 / 超模型族充裕软上限 / HTTP 400 强制标记才在独立 [SupervisorJob] 作用域后台整理；
 * - 绝不阻塞写章返回；下章或 `prepareRewrite` 入口必须先 [joinMaintenance] 再重读 [StoryEntity]；
 * - 维护内存回滚快照 [rollbackSnapshots]，支持重写撞整十章时无损恢复整理前热窗。
 */
@Singleton
class StoryArchiveCoordinator @Inject constructor(
    private val archiveService: StoryMasterArchiveService,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val rollbackSnapshots = ConcurrentHashMap<String, StoryMasterArchiveService.ArchiveRollbackSnapshot>()

    /** 等待该故事正在进行的后台总档整理结束；无在途任务立即返回。 */
    suspend fun joinMaintenance(storyId: String) {
        jobs[storyId]?.join()
    }

    /**
     * 写章落库后调度方案 A 后台整理（非挂起、立即返回）。
     * 未满足触发条件时零 LLM 调用直接退出；生成协程取消绝不殃及后台整理。
     */
    fun scheduleAfterChapter(
        story: StoryEntity,
        currentChapter: Int,
        hotWindowTokens: Int,
        forceArchiveNow: Boolean = false,
        creationConfigProvider: suspend () -> ApiConfigValues?,
    ) {
        val storyId = story.id
        val previousJob = jobs[storyId]
        val job = scope.launch(start = CoroutineStart.LAZY) {
            previousJob?.join()
            val config = creationConfigProvider() ?: return@launch
            val shouldRun = archiveService.shouldTriggerAfterChapter(
                story = story,
                currentChapter = currentChapter,
                hotWindowTokens = hotWindowTokens,
                creationConfig = config,
                forceArchiveNow = forceArchiveNow,
            )
            if (!shouldRun) return@launch
            val snapshot = archiveService.consolidate(
                storyId = storyId,
                currentChapter = currentChapter,
                creationConfig = config,
                manual = false,
            )
            if (snapshot != null) {
                rollbackSnapshots[storyId] = snapshot
            }
        }
        job.invokeOnCompletion { jobs.remove(storyId, job) }
        jobs[storyId] = job
        job.start()
    }

    /** 手动触发「立即整理总档」（会复位熔断计数，供卷三手账页调用）。 */
    suspend fun triggerManualArchive(
        storyId: String,
        currentChapter: Int,
        creationConfig: ApiConfigValues,
    ): Boolean {
        joinMaintenance(storyId)
        val snapshot = archiveService.consolidate(
            storyId = storyId,
            currentChapter = currentChapter,
            creationConfig = creationConfig,
            manual = true,
        )
        if (snapshot != null) {
            rollbackSnapshots[storyId] = snapshot
            return true
        }
        return false
    }

    /**
     * 取出并消费指定章号触发整理时留下的回滚快照（仅当 `archivedAtChapter == chapterNumber` 命中）。
     */
    fun popRollbackSnapshotForChapter(
        storyId: String,
        chapterNumber: Int,
    ): StoryMasterArchiveService.ArchiveRollbackSnapshot? {
        var matched: StoryMasterArchiveService.ArchiveRollbackSnapshot? = null
        rollbackSnapshots.compute(storyId) { _, existing ->
            if (existing != null && existing.archivedAtChapter == chapterNumber) {
                matched = existing
                null
            } else {
                existing
            }
        }
        return matched
    }
}
