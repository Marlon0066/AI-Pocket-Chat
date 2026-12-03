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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 尾针用户消息与目标字数接线测试（v2 管线迁移版）：
 * 验证首章 / 普通续章 / 1.5 倍单章大结局的尾针字数区间与纯正文协议（零章末选项与零 system 字数污染）。
 */
class StoryCreationUserMessageWiringTest {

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
        chapterLengthPreference = 1_500,
        cachedLatestChapterNumber = 5,
        cachedChapterCount = 5,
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
        every { settingsRepository.appSettings } returns flowOf(AppSettings())
    }

    private fun messagesForNextChapter(target: StoryEntity): List<ChatMessageDto> {
        val slot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(slot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 标题\n\n正文写到这里就结尾了。"))
        runBlocking { service.generateNextChapter(target, nowMillis = 1_000L) }
        return slot.captured
    }

    private fun wordRangeOf(text: String): String =
        Regex("""目标字数[：\s](\d+-\d+)\s*字""").find(text)?.groupValues?.get(1)
            ?: error("没抓到字数区间：${text.take(120)}")

    @Test
    fun `普通续章_尾针目标字数精确为1500档且无选项指令`() {
        val messages = messagesForNextChapter(story)
        val system = messages[0].content!!
        val userTail = messages.last().content!!
        assertFalse("绝对静止底座不写章级目标字数", system.contains("本章目标字数"))
        assertEquals("1500 档 ±20%", "1200-1800", wordRangeOf(userTail))
        assertTrue(userTail.contains("本章要点（务必落实）："))
        assertFalse(userTail.contains("hasChoice"))
        assertFalse(userTail.contains("选择节点"))
    }

    @Test
    fun `结局章_尾针目标字数为普通上限到1点5倍且无选项指令`() {
        val messages = messagesForNextChapter(story.copy(requestedEndingType = StoryEndingType.AI))
        val userTail = messages.last().content!!
        assertEquals("1500 档大结局 = 1800-2700", "1800-2700", wordRangeOf(userTail))
        assertTrue(userTail.contains("## 这是最终章（大结局）"))
        assertFalse(userTail.contains("选择节点"))
    }

    @Test
    fun `首章_尾针精确走首章模板`() {
        val slot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(slot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 初见\n\n第一章写到这里就结尾了。"))
        runBlocking {
            service.generateFirstChapter(
                story.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0),
                nowMillis = 1_000L,
            )
        }
        val userTail = slot.captured.last().content!!
        assertEquals("1200-1800", wordRangeOf(userTail))
        assertTrue(userTail.contains("请开始创作第 1 章。"))
    }
}
