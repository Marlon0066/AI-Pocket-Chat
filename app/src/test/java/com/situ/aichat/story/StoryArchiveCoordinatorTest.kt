package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-3（故事重构卷一 §7 · E1 / E7 / E12 / E13 / E16）：[StoryMasterArchiveService] 与
 * [StoryArchiveCoordinator] 方案 A 零平时调用、满 N 章整理、三重验收闸、熔断、回滚快照与取消隔离行为测试。
 */
class StoryArchiveCoordinatorTest {

    private lateinit var storyRepository: StoryRepository
    private lateinit var archiveDao: StoryArchiveVectorDao
    private lateinit var chapterVectorService: StoryChapterVectorService
    private lateinit var contextLog: ContextLogService
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var archiveService: StoryMasterArchiveService
    private lateinit var coordinator: StoryArchiveCoordinator

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENROUTER,
        apiKey = "k",
        baseUrl = "https://openrouter.ai/api/v1",
        modelName = "anthropic/claude-sonnet-4",
    )

    private val baseStory = StoryEntity(
        id = "story-1",
        title = "雾港",
        genre = "悬疑",
        lastArchiveChapter = 0,
    )

    @Before
    fun setUp() {
        storyRepository = mockk(relaxed = true)
        archiveDao = mockk(relaxed = true)
        chapterVectorService = mockk(relaxed = true)
        contextLog = mockk(relaxed = true)
        settingsRepository = mockk(relaxed = true)
        coEvery { settingsRepository.getAppSettings() } returns AppSettings(storyArchiveInterval = 10)
        coEvery { storyRepository.getRoles("story-1") } returns listOf(
            StoryCharacterRoleEntity(id = "r1", storyId = "story-1", roleName = "沈砚"),
        )
        coEvery { archiveDao.updateMasterArchive(any(), any(), any()) } just Runs
        coEvery { chapterVectorService.embedAndSaveSummary(any(), any(), any()) } just Runs

        archiveService = StoryMasterArchiveService(
            storyRepository = storyRepository,
            archiveDao = archiveDao,
            chapterVectorService = chapterVectorService,
            contextLog = contextLog,
            settingsRepository = settingsRepository,
        )
        coordinator = StoryArchiveCoordinator(archiveService)
    }

    @Test
    fun chapters1To9_underSoftCap_makeZeroBackgroundLlmCalls() = runBlocking {
        for (ch in 1..9) {
            coordinator.scheduleAfterChapter(
                story = baseStory,
                currentChapter = ch,
                hotWindowTokens = 20_000,
                creationConfigProvider = { config },
            )
            coordinator.joinMaintenance("story-1")
        }
        coVerify(exactly = 0) {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun chapter10_triggersSingleArchiveWithDisabledCache_updatesSummariesAndSavesRollbackSnapshot() = runBlocking {
        val chapters = (1..10).map { n ->
            StoryChapterEntity(id = "c$n", storyId = "story-1", chapterNumber = n, title = "章$n", content = "第${n}章完整正文内容。")
        }
        coEvery { storyRepository.getStory("story-1") } returns baseStory
        coEvery { archiveDao.getChaptersInRange("story-1", 0, 10) } returns chapters
        coEvery {
            contextLog.completion(
                source = LogSource.STORY_ARCHIVE,
                characterName = "",
                config = config,
                messages = any(),
                temperature = 0.1,
                maxTokens = StoryContextBudgetPolicy.ARCHIVE_MAX_TOKENS,
                responseFormat = null,
                segments = emptyList(),
                onFinishReason = any(),
                cacheControlMode = OpenRouterCacheControlMode.DISABLED,
            )
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            """
                【剧情脉络】
                第1-10章渡口查案完整脉络。
                【人物状态档案】
                - 沈砚｜刑警｜谨慎｜最后出场：第10章
                ${StoryMasterArchivePrompts.CHAPTER_INDEX_DELIMITER}
                第1章：沈砚初到雾港调查失踪钟表匠。
            """.trimIndent()
        }

        coordinator.scheduleAfterChapter(
            story = baseStory,
            currentChapter = 10,
            hotWindowTokens = 80_000,
            creationConfigProvider = { config },
        )
        coordinator.joinMaintenance("story-1")

        coVerify(exactly = 1) {
            archiveDao.updateMasterArchive(
                "story-1",
                match { it.contains("【剧情脉络】") && !it.contains(StoryMasterArchivePrompts.CHAPTER_INDEX_DELIMITER) },
                10,
            )
        }
        // 第 1 章取索引行，第 2-10 章缺索引静默回落正文前 80 字并照常建本地向量
        coVerify(exactly = 1) {
            chapterVectorService.embedAndSaveSummary("c1", "章1", "沈砚初到雾港调查失踪钟表匠。")
        }
        coVerify(exactly = 1) {
            chapterVectorService.embedAndSaveSummary("c2", "章2", "第2章完整正文内容。")
        }
        coVerify(exactly = 10) { chapterVectorService.embedAndSaveSummary(any(), any(), any()) }

        // 重写第 10 章命中回滚快照且消费一次即清
        val snap = coordinator.popRollbackSnapshotForChapter("story-1", 10)
        assertNotNull(snap)
        assertNull(snap!!.previousArchive)
        assertEquals(0, snap.previousWatermark)
        assertEquals(10, snap.archivedAtChapter)
        assertNull(coordinator.popRollbackSnapshotForChapter("story-1", 10))
    }

    @Test
    fun safetyGate_rejectsMissingNameAndTruncated_andCircuitBreaksAfterTwoFailures() = runBlocking {
        val storyWithArchive = baseStory.copy(
            storyMasterArchive = "【人物状态档案】\n- 沈砚｜刑警｜最后出场：第5章\n- 林晚｜修复师｜最后出场：第5章",
            lastArchiveChapter = 5,
        )
        val period = listOf(StoryChapterEntity(id = "c6", storyId = "story-1", chapterNumber = 6, title = "六", content = "正文"))
        coEvery { storyRepository.getStory("story-1") } returns storyWithArchive
        coEvery { archiveDao.getChaptersInRange("story-1", 5, 6) } returns period

        // 第 1 次失败：丢失旧角色「林晚」
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            "【人物状态档案】\n- 沈砚｜刑警｜最后出场：第6章"
        }
        assertNull(archiveService.consolidate("story-1", 6, config))

        // 第 2 次失败：被截断（finish_reason = "length"）
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("length")
            "【人物状态档案】\n- 沈砚｜刑警\n- 林晚｜修复师"
        }
        assertNull(archiveService.consolidate("story-1", 6, config))

        // 第 3 次自动触发：已连续失败 2 次 → 熔断跳过（不发第 3 次 LLM 请求）
        assertNull(archiveService.consolidate("story-1", 6, config, manual = false))
        coVerify(exactly = 2) {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
        coVerify(exactly = 0) { archiveDao.updateMasterArchive(any(), any(), any()) }

        // 手动整理复位熔断并成功
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            "【人物状态档案】\n- 沈砚｜刑警\n- 林晚｜修复师"
        }
        assertTrue(coordinator.triggerManualArchive("story-1", 6, config))
        coVerify(exactly = 1) { archiveDao.updateMasterArchive("story-1", any(), 6) }
    }

    @Test
    fun cancelingCallerCoroutine_doesNotCancelBackgroundArchiveJob() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val chapters = listOf(StoryChapterEntity(id = "c10", storyId = "story-1", chapterNumber = 10, title = "十", content = "正文"))
        coEvery { storyRepository.getStory("story-1") } returns baseStory
        coEvery { archiveDao.getChaptersInRange("story-1", 0, 10) } returns chapters
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers {
            started.complete(Unit)
            release.await()
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            "【剧情脉络】\n完成整理。"
        }

        val callerJob = launch {
            coordinator.scheduleAfterChapter(baseStory, 10, 50_000, creationConfigProvider = { config })
            coordinator.joinMaintenance("story-1")
        }
        started.await()
        callerJob.cancelAndJoin()

        // 调用方已被取消，放行后台整理并验证完整落库
        release.complete(Unit)
        coordinator.joinMaintenance("story-1")
        coVerify(exactly = 1) { archiveDao.updateMasterArchive("story-1", "【剧情脉络】\n完成整理。", 10) }
    }
}
