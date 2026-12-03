package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryChapterEntity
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
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test

/**
 * 方案 A 总档整理模型路由与思考倍率行为测试（由旧压缩路由测试迁移 · 卷一 §7 裁决 #4）：
 * 验证总档整理走创作槽、显式关闭 OpenRouter 缓存断点、普通模型 4,800 / 思考模型 ×3 = 14,400。
 */
class StoryGenerationServiceCompressionRoutingTest {

    private lateinit var storyRepository: StoryRepository
    private lateinit var archiveDao: StoryArchiveVectorDao
    private lateinit var chapterVectorService: StoryChapterVectorService
    private lateinit var contextLog: ContextLogService
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var archiveService: StoryMasterArchiveService

    private val creationPro = ApiConfigValues(
        providerType = ApiProviderType.OPENROUTER,
        apiKey = "k",
        baseUrl = "https://openrouter.ai/api/v1",
        modelName = "anthropic/claude-sonnet-4",
        isThinkingModel = false,
    )

    @Before
    fun setUp() {
        storyRepository = mockk(relaxed = true)
        archiveDao = mockk(relaxed = true)
        chapterVectorService = mockk(relaxed = true)
        contextLog = mockk(relaxed = true)
        settingsRepository = mockk(relaxed = true)

        coEvery { settingsRepository.getAppSettings() } returns AppSettings()
        coEvery { storyRepository.getStory("s1") } returns StoryEntity(id = "s1", title = "书", genre = "言情", lastArchiveChapter = 0)
        coEvery { storyRepository.getRoles("s1") } returns emptyList()
        coEvery { archiveDao.getChaptersInRange("s1", 0, 10) } returns listOf(
            StoryChapterEntity(id = "c1", storyId = "s1", chapterNumber = 1, title = "章一", content = "正文内容。"),
        )
        coEvery { archiveDao.updateMasterArchive(any(), any(), any()) } just Runs
        coEvery { chapterVectorService.embedAndSaveSummary(any(), any(), any()) } just Runs
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            "【剧情脉络】\n整理完成。"
        }

        archiveService = StoryMasterArchiveService(
            storyRepository = storyRepository,
            archiveDao = archiveDao,
            chapterVectorService = chapterVectorService,
            contextLog = contextLog,
            settingsRepository = settingsRepository,
        )
    }

    @Test
    fun `方案A总档整理走创作槽且显式禁缓存断点_普通模型4800`() = runBlocking {
        archiveService.consolidate("s1", currentChapter = 10, creationConfig = creationPro)

        coVerify(exactly = 1) {
            contextLog.completion(
                source = LogSource.STORY_ARCHIVE,
                characterName = "",
                config = match { it.modelName == "anthropic/claude-sonnet-4" },
                messages = any(),
                temperature = 0.1,
                maxTokens = 4_800,
                responseFormat = null,
                segments = emptyList(),
                onFinishReason = any(),
                cacheControlMode = OpenRouterCacheControlMode.DISABLED,
            )
        }
    }

    @Test
    fun `思考型创作模型_方案A总档整理额度按x3放大至14400`() = runBlocking {
        val thinkingPro = creationPro.copy(isThinkingModel = true)
        archiveService.consolidate("s1", currentChapter = 10, creationConfig = thinkingPro)

        coVerify(exactly = 1) {
            contextLog.completion(
                source = LogSource.STORY_ARCHIVE,
                characterName = "",
                config = thinkingPro,
                messages = any(),
                temperature = 0.1,
                maxTokens = 14_400,
                responseFormat = null,
                segments = emptyList(),
                onFinishReason = any(),
                cacheControlMode = OpenRouterCacheControlMode.DISABLED,
            )
        }
    }
}
