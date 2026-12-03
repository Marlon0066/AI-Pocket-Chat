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
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-1（故事重构卷一 §7 · E8 / E9）：[StoryGenerationService] v2 完整接线测试——
 * 唯一走 `STORY_CREATION`、传 `sessionKey` 与 `cacheControlMode`、世界书蓝灯进 `messages[0]` 动态进末条 `user`、
 * 零聊天参考/零大纲/零 `hasChoice = true`、拒答与空响应守卫不落库。
 */
class StoryGenerationServiceV2WiringTest {

    private lateinit var llmClient: LlmClient
    private lateinit var storyRepository: StoryRepository
    private lateinit var archiveDao: StoryArchiveVectorDao
    private lateinit var apiConfigRepository: ApiConfigRepository
    private lateinit var materializer: StoryChapterMaterializer
    private lateinit var worldInfoService: StoryWorldInfoService
    private lateinit var vectorService: StoryChapterVectorService
    private lateinit var archiveCoordinator: StoryArchiveCoordinator
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var service: StoryGenerationService

    private val openRouterClaude = ApiConfigValues(
        providerType = ApiProviderType.OPENROUTER,
        apiKey = "k",
        baseUrl = "https://openrouter.ai/api/v1",
        modelName = "anthropic/claude-sonnet-4",
    )

    private val story = StoryEntity(
        id = "story-v2",
        title = "雾港",
        genre = "悬疑",
        cachedLatestChapterNumber = 2,
        cachedLatestChapterCreatedAt = 10_000L,
        cachedChapterCount = 2,
    )

    @Before
    fun setUp() {
        llmClient = mockk()
        storyRepository = mockk(relaxed = true)
        archiveDao = mockk(relaxed = true)
        apiConfigRepository = mockk()
        materializer = mockk(relaxed = true)
        worldInfoService = mockk()
        vectorService = mockk()
        archiveCoordinator = mockk(relaxed = true)
        settingsRepository = mockk()

        val collector = mockk<StoryCharacterDataCollector>(relaxed = true).also {
            coEvery { it.collectCharacterData(any(), any()) } returns emptyMap()
            coEvery { it.collectVoiceCharacterData(any()) } returns emptyMap()
            coEvery { it.collectProtagonistDynamicState(any()) } returns (null to null)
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
            storyArchiveCoordinator = archiveCoordinator,
            settingsRepository = settingsRepository,
        )

        coEvery { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) } returns openRouterClaude
        coEvery { settingsRepository.appSettings } returns flowOf(AppSettings(storyClaudeCacheTtl = "auto"))
        coEvery { storyRepository.getStory("story-v2") } returns story
        coEvery { storyRepository.getRoles("story-v2") } returns emptyList()
        coEvery { archiveDao.getHotWindowChapters("story-v2", 1) } returns listOf(
            StoryChapterEntity(id = "c1", storyId = "story-v2", chapterNumber = 1, title = "起雾", content = "第一章。", sentUserPrompt = "首章尾针"),
            StoryChapterEntity(id = "c2", storyId = "story-v2", chapterNumber = 2, title = "渡口", content = "第二章。", sentUserPrompt = "二章尾针", userChoice = "查明钟塔暗门"),
        )
        coEvery { worldInfoService.buildSplitWorldInfo(any(), any(), any(), any()) } returns StoryWorldInfoSplit(
            staticConstant = "STATIC_WB_SENTINEL",
            dynamicTriggered = "DYNAMIC_WB_SENTINEL",
        )
        coEvery { vectorService.recallOutsideHotWindow(any(), any(), any(), any(), any()) } returns emptyList()
        coEvery {
            materializer.materializePureProseChapter(any(), any(), any(), any(), any(), any())
        } returns StoryChapterEntity(id = "c3", storyId = "story-v2", chapterNumber = 3, title = "暗门", content = "第三章正文。")
    }

    @Test
    fun generateNextChapter_wiresSessionKeyCacheModeAndSplitWorldInfo() = runBlocking {
        val msgsSlot = slot<List<ChatMessageDto>>()
        val sessionSlot = slot<String?>()
        val cacheModeSlot = slot<OpenRouterCacheControlMode>()
        every {
            llmClient.streamChat(
                messages = capture(msgsSlot),
                config = openRouterClaude,
                temperature = any(),
                maxTokens = any(),
                responseFormat = null,
                tools = null,
                idleTimeoutSec = any(),
                onUsage = any(),
                onFinishReason = any(),
                onSseLine = null,
                sessionKey = captureNullable(sessionSlot),
                cacheControlMode = capture(cacheModeSlot),
            )
        } returns flowOf(StreamToken.Content("# 暗门\n\n他们推开了厚重的铁门。"))

        // 距离上章仅 5 分钟（<= 60 min）→ auto 档命中 EPHEMERAL_1H
        service.generateNextChapter(story, nowMillis = 10_000L + 300_000L)

        coVerify(exactly = 1) { apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION) }
        assertEquals("story-story-v2", sessionSlot.captured)
        assertEquals(OpenRouterCacheControlMode.EPHEMERAL_1H, cacheModeSlot.captured)

        val msgs = msgsSlot.captured
        assertTrue("蓝灯常驻世界书在 messages[0]", msgs[0].content!!.contains("STATIC_WB_SENTINEL"))
        assertFalse("动态世界书严禁污染 messages[0]", msgs[0].content!!.contains("DYNAMIC_WB_SENTINEL"))
        assertTrue("动态世界书在末条 user 尾针", msgs.last().content!!.contains("DYNAMIC_WB_SENTINEL"))
        assertFalse("尾针不含聊天影响", msgs.last().content!!.contains("聊天影响"))
        assertFalse("尾针不含章末选项", msgs.last().content!!.contains("hasChoice"))
        assertTrue("尾针落实用户走向", msgs.last().content!!.contains("查明钟塔暗门"))
    }

    @Test
    fun refusalAndEmptyResponse_throwWithoutMaterializing() {
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("抱歉，我不能创作此类内容。"))

        assertThrows(StoryGenerationError.RefusalDetected::class.java) {
            runBlocking { service.generateNextChapter(story, nowMillis = 20_000L) }
        }

        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("<think>仅思考无正文</think>"))

        assertThrows(StoryGenerationError.EmptyResponse::class.java) {
            runBlocking { service.generateNextChapter(story, nowMillis = 20_000L) }
        }

        coVerify(exactly = 0) {
            materializer.materializePureProseChapter(any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun prepareRewrite_whenMaterializerFails_doesNotRollbackArchiveOrConsumeSnapshot() {
        val ch10 = StoryChapterEntity(id = "c10", storyId = "story-v2", chapterNumber = 10, title = "十", content = "正文")
        val storyAt10 = story.copy(lastArchiveChapter = 10, storyMasterArchive = "新总档")
        coEvery { storyRepository.getStory("story-v2") } returns storyAt10
        coEvery { materializer.prepareRewrite(any(), any(), any(), any()) } throws IllegalStateException("disk full")

        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.prepareRewrite(storyAt10, ch10, "重写", 30_000L) }
        }

        coVerify(exactly = 1) { archiveCoordinator.joinMaintenance("story-v2") }
        coVerify(exactly = 0) { archiveCoordinator.popRollbackSnapshotForChapter(any(), any()) }
        coVerify(exactly = 0) { archiveDao.updateMasterArchive(any(), any(), any()) }
        coVerify(exactly = 0) { archiveDao.rollbackArchiveWatermark(any(), any()) }
    }
}
