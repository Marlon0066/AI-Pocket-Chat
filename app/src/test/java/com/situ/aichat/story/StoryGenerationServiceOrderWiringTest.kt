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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * v2 绝对静止底座与严格交替序接线门禁测试（取代已退役的 v1 B 序测试 · 卷一 §7 裁决 #5）：
 * 钉死首章与续章的 `messages[0]` 逐字节 100% 相同、零章号污染，且消息序列严格满足 `S → U ↔ A → U`。
 */
class StoryGenerationServiceOrderWiringTest {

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

    private val story = StoryEntity(
        id = "s1",
        title = "雾港",
        genre = "言情",
        cachedLatestChapterNumber = 2,
        cachedChapterCount = 2,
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
                coEvery { it.buildSplitWorldInfo(any(), any(), any(), any()) } returns StoryWorldInfoSplit(
                    staticConstant = "蓝灯常驻设定",
                    dynamicTriggered = null,
                )
            },
            storyChapterVectorService = mockk<StoryChapterVectorService>().also {
                coEvery { it.recallOutsideHotWindow(any(), any(), any(), any(), any()) } returns emptyList()
            },
            storyArchiveCoordinator = mockk(relaxed = true),
            settingsRepository = settingsRepository,
        )
        coEvery { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) } returns config
        coEvery { storyRepository.getStory("s1") } returns null
        coEvery { storyRepository.getRoles("s1") } returns emptyList()
        coEvery { archiveDao.getHotWindowChapters("s1", 1) } returns listOf(
            StoryChapterEntity(id = "c1", storyId = "s1", chapterNumber = 1, title = "起雾", content = "第一章。", sentUserPrompt = "首章尾针"),
            StoryChapterEntity(id = "c2", storyId = "s1", chapterNumber = 2, title = "渡口", content = "第二章。", sentUserPrompt = "二章尾针"),
        )
    }

    @Test
    fun `首章与续章静止底座逐字节完全一致且消息严格交替`() = runBlocking {
        val firstSlot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(firstSlot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 起雾\n\n第一章正文。"))
        service.generateFirstChapter(story.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0), 1_000L)

        val nextSlot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(nextSlot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 潮声\n\n第三章正文。"))
        service.generateNextChapter(story, 2_000L)

        val firstMsgs = firstSlot.captured
        val nextMsgs = nextSlot.captured

        assertEquals("首章与续章 messages[0] 必须逐字节完全相同以命中缓存", firstMsgs[0].content, nextMsgs[0].content)
        assertFalse("底座不得包含章号", firstMsgs[0].content!!.contains("第 1 章"))
        assertTrue("底座末尾包含极简 3 句纯正文协议", firstMsgs[0].content!!.endsWith(StoryStaticBaseBuilder.PURE_PROSE_OUTPUT_FORMAT))

        assertEquals(listOf("system", "user"), firstMsgs.map { it.role })
        assertEquals(listOf("system", "user", "assistant", "user", "assistant", "user"), nextMsgs.map { it.role })
    }
}
