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
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-2（故事重构卷一 §7 · E5 / E11）：
 * 1. 场景 6 热前缀流式续写（`finish_reason = "length"` / `"max_tokens"` 或句末断句触发，最多 1 次；续写失败保留首段正文落库）；
 * 2. 未知小窗中转站返回 HTTP 400 上下文超长错时，自动半窗无损缩窗重发 1 次成功并带 `forceArchiveNow = true` 调度后台整理。
 */
class StoryGenerationServiceTruncationGuardTest {

    private lateinit var llmClient: LlmClient
    private lateinit var materializer: StoryChapterMaterializer
    private lateinit var archiveCoordinator: StoryArchiveCoordinator
    private lateinit var service: StoryGenerationService

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENROUTER,
        apiKey = "k",
        baseUrl = "https://openrouter.ai/api/v1",
        modelName = "anthropic/claude-sonnet-4",
    )

    private val story = StoryEntity(id = "s1", title = "雾港", genre = "悬疑")

    @Before
    fun setUp() {
        llmClient = mockk()
        materializer = mockk(relaxed = true)
        archiveCoordinator = mockk(relaxed = true)
        val storyRepository = mockk<StoryRepository>(relaxed = true)
        val archiveDao = mockk<StoryArchiveVectorDao>(relaxed = true)
        val apiConfigRepository = mockk<ApiConfigRepository>()
        val settingsRepository = mockk<SettingsRepository>()

        service = StoryGenerationService(
            llmClient = llmClient,
            contextLog = mockk(relaxed = true),
            storyRepository = storyRepository,
            archiveDao = archiveDao,
            apiConfigRepository = apiConfigRepository,
            storyCharacterDataCollector = mockk(relaxed = true),
            storyChapterMaterializer = materializer,
            storyWorldInfoService = mockk(relaxed = true),
            storyChapterVectorService = mockk(relaxed = true),
            storyArchiveCoordinator = archiveCoordinator,
            settingsRepository = settingsRepository,
        )
        coEvery { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) } returns config
        every { settingsRepository.appSettings } returns flowOf(AppSettings())
        coEvery {
            materializer.materializePureProseChapter(any(), any(), any(), any(), any(), any())
        } answers {
            StoryChapterEntity(
                id = "saved",
                storyId = story.id,
                chapterNumber = arg(3),
                title = arg(0),
                content = arg(1),
            )
        }
    }

    private fun baseMessages() = listOf(
        ChatMessageDto(role = "system", content = "静止底座"),
        ChatMessageDto(role = "user", content = "写第 3 章"),
    )

    @Test
    fun lengthTruncated_triggersHotPrefixContinuationOnce_andMergesBody() = runBlocking {
        val capturedCalls = mutableListOf<List<ChatMessageDto>>()
        var callCount = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedCalls += firstArg<List<ChatMessageDto>>()
            callCount++
            if (callCount == 1) {
                arg<((String?) -> Unit)?>(8)?.invoke("length")
                flowOf(StreamToken.Content("# 潮声\n\n他缓缓推开铁门，看到"))
            } else {
                arg<((String?) -> Unit)?>(8)?.invoke("stop")
                flowOf(StreamToken.Content("桌上的旧怀表仍在滴答作响。"))
            }
        }

        service.generateChapterV2(
            story = story,
            chapterNumber = 3,
            staticBase = "静止底座",
            hotWindowChapters = emptyList(),
            tailUserPrompt = "写第 3 章",
            messages = baseMessages(),
            maxTokens = 10_000,
            temperature = 0.9,
            cacheControlMode = OpenRouterCacheControlMode.EPHEMERAL_5M,
            creationConfig = config,
            nowMillis = 1_000L,
        )

        assertEquals("应发生 1 次首调 + 1 次热前缀续写", 2, capturedCalls.size)
        assertEquals(StoryTailDirectiveBuilder.HOT_CONTINUATION_USER_PROMPT, capturedCalls[1].last().content)
        coVerify(exactly = 1) {
            materializer.materializePureProseChapter(
                rawTitle = "潮声",
                rawBody = "他缓缓推开铁门，看到桌上的旧怀表仍在滴答作响。",
                sentUserPrompt = "写第 3 章",
                chapterNumber = 3,
                story = story,
                nowMillis = 1_000L,
            )
        }
    }

    @Test
    fun maxTokensTruncated_andContinuationFailure_keepsFirstSegmentBody() = runBlocking {
        var callCount = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            callCount++
            if (callCount == 1) {
                arg<((String?) -> Unit)?>(8)?.invoke("max_tokens")
                flowOf(StreamToken.Content("# 潮声\n\n首段正文已经写出。"))
            } else {
                flow { throw IllegalStateException("续写网络波动") }
            }
        }

        service.generateChapterV2(
            story = story,
            chapterNumber = 3,
            staticBase = "静止底座",
            hotWindowChapters = emptyList(),
            tailUserPrompt = "写第 3 章",
            messages = baseMessages(),
            maxTokens = 10_000,
            temperature = 0.9,
            cacheControlMode = OpenRouterCacheControlMode.EPHEMERAL_5M,
            creationConfig = config,
            nowMillis = 1_000L,
        )

        assertEquals(2, callCount)
        coVerify(exactly = 1) {
            materializer.materializePureProseChapter(
                rawTitle = "潮声",
                rawBody = "首段正文已经写出。",
                sentUserPrompt = "写第 3 章",
                chapterNumber = 3,
                story = story,
                nowMillis = 1_000L,
            )
        }
    }

    @Test
    fun normalStopWithSentencePunctuation_doesNotContinue() = runBlocking {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            flowOf(StreamToken.Content("# 潮声\n\n完整句末收尾。"))
        }

        service.generateChapterV2(
            story = story,
            chapterNumber = 3,
            staticBase = "静止底座",
            hotWindowChapters = emptyList(),
            tailUserPrompt = "写第 3 章",
            messages = baseMessages(),
            maxTokens = 10_000,
            temperature = 0.9,
            cacheControlMode = OpenRouterCacheControlMode.EPHEMERAL_5M,
            creationConfig = config,
            nowMillis = 1_000L,
        )

        verify(exactly = 1) {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun http400ContextOverflow_autoShrinksWindowOnceAndForcesArchiveNow() = runBlocking {
        val hotChapters = (1..6).map { n ->
            StoryChapterEntity(
                id = "c$n",
                storyId = "s1",
                chapterNumber = n,
                title = "第${n}章",
                content = "正".repeat(4_000),
                sentUserPrompt = "尾针$n",
            )
        }
        val initialMessages = StoryPromptAssembler.assembleCreationMessages(
            staticBase = "静止底座",
            story = story,
            hotWindowChapters = hotChapters,
            tailUserPrompt = "写第 7 章",
        )
        val capturedCalls = mutableListOf<List<ChatMessageDto>>()
        var attempt = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedCalls += firstArg<List<ChatMessageDto>>()
            attempt++
            if (attempt == 1) {
                flow { throw LlmError.Http(400, """{"error":{"code":"context_length_exceeded"}}""") }
            } else {
                arg<((String?) -> Unit)?>(8)?.invoke("stop")
                flowOf(StreamToken.Content("# 第七章自愈\n\n缩窗后成功写完。"))
            }
        }

        service.generateChapterV2(
            story = story,
            chapterNumber = 7,
            staticBase = "静止底座",
            hotWindowChapters = hotChapters,
            tailUserPrompt = "写第 7 章",
            messages = initialMessages,
            maxTokens = 10_000,
            temperature = 1.0,
            cacheControlMode = OpenRouterCacheControlMode.EPHEMERAL_5M,
            creationConfig = config,
            nowMillis = 2_000L,
        )

        assertEquals("遇 400 超长应自动半窗缩窗重发 1 次", 2, capturedCalls.size)
        assertTrue("重发消息数必须严格少于原热窗", capturedCalls[1].size < capturedCalls[0].size)
        assertTrue("缩窗重发必须保留最新第 6 章完整正文", capturedCalls[1].any { it.role == "assistant" && it.content!!.contains("# 第6章") })
        verify(exactly = 1) {
            archiveCoordinator.scheduleAfterChapter(
                story = story,
                currentChapter = 7,
                hotWindowTokens = any(),
                forceArchiveNow = true,
                creationConfigProvider = any(),
            )
        }
    }
}
