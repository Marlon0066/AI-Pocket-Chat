package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryChapterEntity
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
 * 故事二期三态写法覆写接线命门测试（v2 管线迁移版）：
 * 保留 `globalSceneBeats` 与 `globalTasteProfile` 三态单源接线；
 * 已退役的 `pendingChapterBeats`、`userRating`（章末快评）与 `directiveLedger` 确认零注入。
 */
class StoryGenerationServiceNarrativeWiringTest {

    private lateinit var llmClient: LlmClient
    private lateinit var storyRepository: StoryRepository
    private lateinit var archiveDao: StoryArchiveVectorDao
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
        pendingChapterBeats = "已废弃的AI预排方向",
        pendingBeatsUserEdited = true,
    )

    @Before
    fun setUp() {
        llmClient = mockk()
        storyRepository = mockk(relaxed = true)
        archiveDao = mockk(relaxed = true)
        settingsRepository = mockk()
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

    private fun promptSentToLlm(
        settings: AppSettings,
        firstChapter: Boolean,
        storyOverride: StoryEntity = story,
        chapters: List<StoryChapterEntity> = emptyList(),
    ): String {
        every { settingsRepository.appSettings } returns flowOf(settings)
        coEvery { archiveDao.getHotWindowChapters("s1", any()) } returns chapters
        coEvery { storyRepository.getLatestChapter("s1") } returns chapters.lastOrNull()
        val messagesSlot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(messagesSlot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 标题\n\n正文写到这里就结尾了。"))
        runBlocking {
            if (firstChapter) {
                service.generateFirstChapter(
                    storyOverride.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0),
                    nowMillis = 1_000L,
                )
            } else {
                service.generateNextChapter(storyOverride, nowMillis = 1_000L)
            }
        }
        return messagesSlot.captured.joinToString("\n") { it.content.orEmpty() }
    }

    @Test
    fun `全局场面节拍真的被送进首章与续章静态底座`() {
        val settings = AppSettings(storySceneBeats = "SENTINEL_BEATS_XYZ")
        assertTrue(promptSentToLlm(settings, firstChapter = true).contains("SENTINEL_BEATS_XYZ"))
        assertTrue(promptSentToLlm(settings, firstChapter = false).contains("SENTINEL_BEATS_XYZ"))
    }

    @Test
    fun `全局未设置时送下去的是出厂默认主节拍`() {
        val prompt = promptSentToLlm(AppSettings(), firstChapter = false)
        assertTrue(prompt.contains(StoryCraftSections.SCENE_BEATS_DEFAULT))
        assertFalse(prompt.contains("SENTINEL_BEATS_XYZ"))
    }

    @Test
    fun `全局清空后请求里没有主节拍段`() {
        val prompt = promptSentToLlm(AppSettings(storySceneBeats = ""), firstChapter = false)
        assertFalse(prompt.contains(StoryCraftSections.SCENE_BEATS_DEFAULT))
        assertFalse(prompt.contains("## 场面节拍"))
    }

    @Test
    fun `全局口味画像真的被送进首章与续章静态底座`() {
        val settings = AppSettings(storyTasteProfile = "SENTINEL_TASTE_XYZ")
        assertTrue(promptSentToLlm(settings, firstChapter = true).contains("SENTINEL_TASTE_XYZ"))
        assertTrue(promptSentToLlm(settings, firstChapter = false).contains("SENTINEL_TASTE_XYZ"))
    }

    @Test
    fun `画像没填时请求里没有画像段`() {
        assertFalse(promptSentToLlm(AppSettings(), firstChapter = false).contains(StoryCraftSections.TASTE_PROFILE_HEADER))
    }

    @Test
    fun `v2不再注入已废弃的章末快评、旧节拍与方向账本`() {
        val rated = StoryChapterEntity(
            id = "c5",
            storyId = "s1",
            chapterNumber = 5,
            title = "第五章",
            content = "上一章正文",
            userRating = 1,
        )
        val prompt = promptSentToLlm(AppSettings(), firstChapter = false, chapters = listOf(rated))
        assertFalse(prompt.contains(StoryCraftSections.READER_FEEDBACK_HEADER))
        assertFalse(prompt.contains(StoryCraftSections.USER_BEATS_HEADER))
        assertFalse(prompt.contains(StoryCraftSections.DRAFT_HEADER))
        assertFalse(prompt.contains(StoryCraftSections.DIRECTIVE_LEDGER_HEADER))
    }
}
