package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/**
 * 拒答兜底接线命门测试（v2 纯正文管线迁移版）。
 */
class StoryGenerationServiceRefusalWiringTest {

    private lateinit var llmClient: LlmClient
    private lateinit var materializer: StoryChapterMaterializer
    private lateinit var service: StoryGenerationService

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://example.test",
        modelName = "m",
    )

    private val story = StoryEntity(
        id = "s1",
        title = "书",
        genre = "言情",
        cachedLatestChapterNumber = 5,
        cachedChapterCount = 5,
    )

    @Before
    fun setUp() {
        llmClient = mockk()
        materializer = mockk(relaxed = true)
        val storyRepository = mockk<StoryRepository>(relaxed = true)
        val archiveDao = mockk<StoryArchiveVectorDao>(relaxed = true)
        val settingsRepository = mockk<SettingsRepository>()
        val apiConfigRepository = mockk<ApiConfigRepository>()
        val collector = mockk<StoryCharacterDataCollector>(relaxed = true).also {
            coEvery { it.collectCharacterData(any(), any()) } returns emptyMap()
            coEvery { it.collectVoiceCharacterData(any()) } returns emptyMap()
            coEvery { it.collectProtagonistDynamicState(any()) } returns (null to null)
        }
        val worldInfoService = mockk<StoryWorldInfoService>().also {
            coEvery { it.buildSplitWorldInfo(any(), any(), any(), any()) } returns StoryWorldInfoSplit()
        }
        val vectorService = mockk<StoryChapterVectorService>().also {
            coEvery { it.recallOutsideHotWindow(any(), any(), any(), any(), any()) } returns emptyList()
        }

        service = StoryGenerationService(
            llmClient = llmClient,
            contextLog = mockk(relaxed = true),
            storyRepository = storyRepository,
            archiveDao = archiveDao,
            apiConfigRepository = apiConfigRepository,
            storyCharacterDataCollector = collector,
            storyChapterMaterializer = materializer,
            storyWorldInfoService = worldInfoService,
            storyChapterVectorService = vectorService,
            storyArchiveCoordinator = mockk(relaxed = true),
            settingsRepository = settingsRepository,
        )
        coEvery { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) } returns config
        coEvery { storyRepository.getStory("s1") } returns null
        coEvery { storyRepository.getRoles("s1") } returns emptyList()
        coEvery { storyRepository.getLatestChapter("s1") } returns null
        coEvery { archiveDao.getHotWindowChapters("s1", any()) } returns emptyList()
        every { settingsRepository.appSettings } returns flowOf(AppSettings())
    }

    private fun creationYields(output: String) {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content(output))
    }

    @Test
    fun `拒答输出抛 RefusalDetected 且绝不落库`() {
        creationYields("抱歉，我不能创作此类内容。")

        assertThrows(StoryGenerationError.RefusalDetected::class.java) {
            runBlocking { service.generateNextChapter(story, nowMillis = 1_000L) }
        }
        coVerify(exactly = 0) {
            materializer.materializePureProseChapter(any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `正常纯正文长文本照常落库`() {
        creationYields("# 雨夜来信\n\n" + "他推开门。".repeat(80))

        runBlocking { service.generateNextChapter(story, nowMillis = 1_000L) }

        coVerify(exactly = 1) {
            materializer.materializePureProseChapter("雨夜来信", any(), any(), 6, story, 1_000L)
        }
    }
}
