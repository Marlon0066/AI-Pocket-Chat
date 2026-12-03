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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 单章 1.5 倍大结局吃热缓存测试（取代已退役的终章弧大纲测试 · 卷一 §7 裁决 #5）。
 */
class StoryFinaleArcServiceTest {

    private lateinit var llmClient: LlmClient
    private lateinit var storyRepository: StoryRepository
    private lateinit var archiveDao: StoryArchiveVectorDao
    private lateinit var service: StoryGenerationService

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://example.test",
        modelName = "m",
    )

    @Before
    fun setUp() {
        llmClient = mockk()
        storyRepository = mockk(relaxed = true)
        archiveDao = mockk(relaxed = true)
        val apiConfigRepository = mockk<ApiConfigRepository>()
        val settingsRepository = mockk<SettingsRepository>().also {
            every { it.appSettings } returns flowOf(AppSettings())
        }

        service = StoryGenerationService(
            llmClient = llmClient,
            contextLog = mockk(relaxed = true),
            storyRepository = storyRepository,
            archiveDao = archiveDao,
            apiConfigRepository = apiConfigRepository,
            storyCharacterDataCollector = mockk<StoryCharacterDataCollector>(relaxed = true).also {
                coEvery { it.collectCharacterData(any(), any()) } returns emptyMap()
                coEvery { it.collectVoiceCharacterData(any()) } returns emptyMap()
                coEvery { it.collectProtagonistDynamicState(any()) } returns (null to null)
            },
            storyChapterMaterializer = mockk(relaxed = true),
            storyWorldInfoService = mockk<StoryWorldInfoService>().also {
                coEvery { it.buildSplitWorldInfo(any(), any(), any(), any()) } returns StoryWorldInfoSplit()
            },
            storyChapterVectorService = mockk<StoryChapterVectorService>().also {
                coEvery { it.recallOutsideHotWindow(any(), any(), any(), any(), any()) } returns emptyList()
            },
            storyArchiveCoordinator = mockk(relaxed = true),
            settingsRepository = settingsRepository,
        )
        coEvery { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) } returns config
        coEvery { storyRepository.getRoles("s1") } returns emptyList()
    }

    @Test
    fun `单章大结局完整复用热缓存前缀并按1点5倍字数与输出上限请求`() = runBlocking {
        val story = StoryEntity(
            id = "s1",
            title = "雾港",
            genre = "悬疑",
            chapterLengthPreference = 3_000,
            storyMasterArchive = "【剧情脉络】\n前十章渡口旧案。",
            lastArchiveChapter = 10,
            requestedEndingType = StoryEndingType.OPEN,
            cachedLatestChapterNumber = 11,
            cachedChapterCount = 11,
        )
        val hotChapters = listOf(
            StoryChapterEntity(id = "c10", storyId = "s1", chapterNumber = 10, title = "十", content = "第十章正文。", sentUserPrompt = "十尾针"),
            StoryChapterEntity(id = "c11", storyId = "s1", chapterNumber = 11, title = "十一", content = "第十一章正文。", sentUserPrompt = "十一尾针"),
        )
        coEvery { storyRepository.getStory("s1") } returns story
        coEvery { archiveDao.getHotWindowChapters("s1", 10) } returns hotChapters

        val msgsSlot = slot<List<ChatMessageDto>>()
        val maxTokensSlot = slot<Int?>()
        every {
            llmClient.streamChat(capture(msgsSlot), any(), any(), captureNullable(maxTokensSlot), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 终幕\n\n潮声远去。"))

        service.generateNextChapter(story, nowMillis = 9_000L)

        val msgs = msgsSlot.captured
        assertEquals("系统底座 + 总档桥 + 第10章 + 第11章尾针 + 第11章 + 大结局尾针 = 6 条", 6, msgs.size)
        assertTrue(msgs[1].content!!.contains("前十章渡口旧案。"))
        assertEquals("十一尾针", msgs[3].content)
        assertTrue(msgs.last().content!!.contains("## 这是最终章（大结局）"))
        assertTrue(msgs.last().content!!.contains("3600-5400 字"))
        // 3000 × 1.5 = 4500 → <6000 档 = 20_000
        assertEquals(20_000, maxTokensSlot.captured)
    }
}
