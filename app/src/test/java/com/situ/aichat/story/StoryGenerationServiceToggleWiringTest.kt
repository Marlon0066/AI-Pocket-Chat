package com.situ.aichat.story

import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CustomStoryPrompts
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
 * 故事重构 v2 退役项零注入门禁测试（取代已退役的章末选项开关接线测试 · 卷一 §7 裁决 #5）：
 * 无论老书是否残留 `chapterChoicesEnabled = true` 或 `chatInfluenceWeight = HEAVY`，
 * v2 创作请求恒走极简纯正文协议，永不注入章末选项、方括号标记协议、`---METADATA---` 或聊天参考。
 */
class StoryGenerationServiceToggleWiringTest {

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

    private val legacyStory = StoryEntity(
        id = "s1",
        title = "旧书",
        genre = "言情",
        chatInfluenceWeight = StoryChatInfluenceWeight.HEAVY,
        customPromptsJson = CustomStoryPrompts.encode(CustomStoryPrompts(chapterChoicesEnabled = true)),
        cachedLatestChapterNumber = 5,
        cachedChapterCount = 5,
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
        coEvery { storyRepository.getStory("s1") } returns null
        coEvery { storyRepository.getRoles("s1") } returns emptyList()
        coEvery { archiveDao.getHotWindowChapters("s1", any()) } returns emptyList()
    }

    private fun promptSentToLlm(firstChapter: Boolean): String {
        val messagesSlot = slot<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(capture(messagesSlot), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("# 标题\n\n正文写到这里就结尾了。"))
        runBlocking {
            if (firstChapter) {
                service.generateFirstChapter(legacyStory.copy(cachedLatestChapterNumber = null, cachedChapterCount = 0), 1_000L)
            } else {
                service.generateNextChapter(legacyStory, 1_000L)
            }
        }
        return messagesSlot.captured.joinToString("\n") { it.content.orEmpty() }
    }

    @Test
    fun `旧书即便残留选项开与重度聊天权重_首章与续章均永无选项、旧标记或聊天参考`() {
        for (firstChapter in listOf(true, false)) {
            val prompt = promptSentToLlm(firstChapter)
            assertTrue(prompt.contains(StoryStaticBaseBuilder.PURE_PROSE_OUTPUT_FORMAT))
            assertFalse(prompt.contains("每章结尾必须设置一个选择节点"))
            assertFalse(prompt.contains("## 内容标记（严格遵守以下规则）"))
            assertFalse(prompt.contains("---METADATA---"))
            assertFalse(prompt.contains("重度影响规则"))
        }
    }
}
