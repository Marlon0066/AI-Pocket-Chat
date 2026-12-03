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
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 故事创作温度端到端贯通行为测试（v2 管线迁移版）。
 */
class StoryGenerationServiceTemperatureTest {

    private lateinit var llmClient: LlmClient
    private lateinit var storyRepository: StoryRepository
    private lateinit var settingsRepository: SettingsRepository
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
        storyRepository = mockk(relaxed = true)
        settingsRepository = mockk()
        val archiveDao = mockk<StoryArchiveVectorDao>(relaxed = true)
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
            storyChapterMaterializer = mockk(relaxed = true),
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
    }

    private fun temperatureSentForNextChapter(setting: Double): Double? {
        every { settingsRepository.appSettings } returns flowOf(AppSettings(storyCreationTemperature = setting))
        val tempSlot = slot<Double?>()
        every {
            llmClient.streamChat(any(), any(), captureNullable(tempSlot), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 标题\n\n正文写到这里就结尾了。"))
        runBlocking { service.generateNextChapter(story, nowMillis = 1_000L) }
        return tempSlot.captured
    }

    @Test
    fun `续章创作温度取设置快照_不再是硬编码0点7`() {
        assertEquals(1.0, temperatureSentForNextChapter(1.0)!!, 0.0)
    }

    @Test
    fun `改设置即改创作温度`() {
        assertEquals(0.3, temperatureSentForNextChapter(0.3)!!, 0.0)
        assertEquals(1.8, temperatureSentForNextChapter(1.8)!!, 0.0)
    }

    @Test
    fun `脏设置值走sanitized_绝不把NaN或越界值发给模型`() {
        assertEquals(1.0, temperatureSentForNextChapter(Double.NaN)!!, 0.0)
        assertEquals(2.0, temperatureSentForNextChapter(9.0)!!, 0.0)
    }

    @Test
    fun `首章创作温度同样取设置快照`() {
        every { settingsRepository.appSettings } returns flowOf(AppSettings(storyCreationTemperature = 0.6))
        val tempSlot = slot<Double?>()
        every {
            llmClient.streamChat(any(), any(), captureNullable(tempSlot), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 初见\n\n第一章写到这里就结尾了。"))
        runBlocking {
            service.generateFirstChapter(
                story.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0),
                nowMillis = 1_000L,
            )
        }
        assertEquals(0.6, tempSlot.captured!!, 0.0)
    }
}
