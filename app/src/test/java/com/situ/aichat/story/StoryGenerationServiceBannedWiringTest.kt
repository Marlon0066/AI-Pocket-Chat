package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 全局文字忌口的接线命门测试（v2 管线迁移版，三态单源保持不变）。
 */
class StoryGenerationServiceBannedWiringTest {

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

    private fun promptSentToLlm(setting: String?, firstChapter: Boolean): String {
        every { settingsRepository.appSettings } returns flowOf(AppSettings(storyBannedExpressions = setting))
        val messagesSlot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(messagesSlot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 标题\n\n正文写到这里就结尾了。"))
        runBlocking {
            if (firstChapter) {
                service.generateFirstChapter(
                    story.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0),
                    nowMillis = 1_000L,
                )
            } else {
                service.generateNextChapter(story, nowMillis = 1_000L)
            }
        }
        return messagesSlot.captured.joinToString("\n") { it.content.orEmpty() }
    }

    @Test
    fun `全局忌口真的被送进续章创作请求`() {
        assertTrue(promptSentToLlm("SENTINEL_XYZ", firstChapter = false).contains("SENTINEL_XYZ"))
    }

    @Test
    fun `全局忌口真的被送进首章创作请求`() {
        assertTrue(promptSentToLlm("SENTINEL_XYZ", firstChapter = true).contains("SENTINEL_XYZ"))
    }

    @Test
    fun `未设置全局时送下去的是内置默认`() {
        val prompt = promptSentToLlm(null, firstChapter = false)
        assertTrue(prompt.contains("### 别写出 AI 味"))
        assertFalse(prompt.contains("SENTINEL_XYZ"))
    }

    @Test
    fun `全局清空后请求里没有忌口段`() {
        val prompt = promptSentToLlm("", firstChapter = false)
        assertFalse(prompt.contains("### 别写出 AI 味"))
        assertFalse(prompt.contains("映入眼帘"))
    }
}
