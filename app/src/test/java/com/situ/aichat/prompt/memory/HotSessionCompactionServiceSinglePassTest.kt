package com.situ.aichat.prompt.memory

import android.content.Context
import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.GrowthAnalysisMetadata
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.StructuredMemoryMetadata
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.prompt.growth.GrowthAnalysisCoordinator
import com.situ.aichat.prompt.growth.GrowthAnalysisResult
import com.situ.aichat.prompt.growth.RelationshipAnalysisCoordinator
import com.situ.aichat.work.NotificationTemplateWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * T2-3（热聊缓存冻结与闲时无损收口 §7 · E7/E8）：
 * 验证单阶段直通收口：闲置未到 / 失败短冷却 / 超窗 < autoSummarizeInterval 均返回 SKIPPED_NOT_DUE 且不清锚点；
 * 超窗 18 轮（≤35）直通单阶段 `digestAndReconcile`（零阶段 1 笔记调用）、记成功、清锚点并补跑欠账结构化与成长分析。
 */
class HotSessionCompactionServiceSinglePassTest {

    private val appContext = mockk<Context>(relaxed = true)
    private val conversationRepo = mockk<ConversationRepository>(relaxed = true)
    private val characterRepo = mockk<CharacterRepository>()
    private val messageRepo = mockk<MessageRepository>()
    private val settingsRepo = mockk<SettingsRepository>()
    private val apiConfigRepo = mockk<ApiConfigRepository>()
    private val userProfileDao = mockk<UserProfileDao>()
    private val memoryService = mockk<MemoryService>()
    private val digestCoordinator = mockk<MemoryDigestCoordinator>()
    private val structuredCoordinator = mockk<StructuredMemoryCoordinator>()
    private val growthCoordinator = mockk<GrowthAnalysisCoordinator>()
    private val relationshipCoordinator = mockk<RelationshipAnalysisCoordinator>(relaxed = true)
    private val contextLog = mockk<ContextLogService>()

    private lateinit var service: HotSessionCompactionService

    private val deepSeekConfig = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "k",
        modelName = "deepseek-chat",
    )
    private val settings = AppSettings(
        cacheSaverEnabled = true,
        autoSummarizeInterval = 10,
        shortTermMemoryLength = 30,
        growthSystemEnabled = true,
        structuredMemoryInterval = 10,
        growthAnalysisInterval = 10,
    )
    private val now = 10_000_000L

    private fun rounds(n: Int): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = 1_000L
        for (i in 1..n) {
            list += MessageEntity(messageUUID = "u$i", conversationUuid = "conv1", roleRaw = "user", content = "问$i", timestamp = ts)
            ts += 100L
            list += MessageEntity(messageUUID = "a$i", conversationUuid = "conv1", roleRaw = "assistant", content = "答$i", timestamp = ts)
            ts += 100L
        }
        return list
    }

    private fun baseCharacter(structuredRounds: Int = 15, growthRounds: Int = 15) = CharacterEntity(
        uuid = "char1",
        name = "林晚",
        creationDate = 0L,
        structuredMemoryMetadataJSON = StructuredMemoryMetadata(roundsSinceLastExtraction = structuredRounds).encode(),
        growthMetadataJSON = GrowthJson.encode(GrowthAnalysisMetadata(roundsSinceLastAnalysis = growthRounds)),
    )

    @Before
    fun setUp() {
        mockkObject(NotificationTemplateWorker.Companion)
        every { NotificationTemplateWorker.enqueueForCharacter(any(), any()) } just runs

        service = HotSessionCompactionService(
            appContext = appContext,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            messageRepo = messageRepo,
            settingsRepo = settingsRepo,
            apiConfigRepo = apiConfigRepo,
            userProfileDao = userProfileDao,
            memoryService = memoryService,
            digestCoordinator = digestCoordinator,
            structuredCoordinator = structuredCoordinator,
            growthCoordinator = growthCoordinator,
            relationshipCoordinator = relationshipCoordinator,
            contextLog = contextLog,
        )

        coEvery { characterRepo.get("char1") } returns baseCharacter()
        coEvery { settingsRepo.getAppSettings() } returns settings
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns deepSeekConfig
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.MEMORY_SUMMARY) } returns deepSeekConfig
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.GROWTH_ANALYSIS) } returns deepSeekConfig
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.RELATIONSHIP_ANALYSIS) } returns null
        coEvery { userProfileDao.get() } returns UserProfileEntity(nickname = "阿远")
        coEvery { conversationRepo.getByCharacter("char1") } returns emptyList()
        coEvery { memoryService.shortTermWindowCutoffMillis("conv1", 30) } returns 500_000L
    }

    @After
    fun tearDown() {
        unmockkObject(NotificationTemplateWorker.Companion)
    }

    @Test
    fun `闲置未满阈值_失败短冷却_超窗不足最小轮数_均SKIP且不清锚点`() = runBlocking {
        // 1. DeepSeek 19 分 59 秒 → SKIP
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - (20L * 60 * 1000 - 1L),
        )
        assertEquals(CompactionOutcome.SKIPPED_NOT_DUE, service.compactConversation("conv1", nowMillis = now))

        // 2. 满 20 分钟但处于 5 分钟失败短冷却 → SKIP
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 25L * 60 * 1000,
            lastMemorySummaryFailureDate = now - 60_000L,
        )
        assertEquals(CompactionOutcome.SKIPPED_NOT_DUE, service.compactConversation("conv1", nowMillis = now))

        // 3. 超窗仅 6 轮（< autoSummarizeInterval=10）且无草稿 → SKIP，保护轻聊不清锚点
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 25L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", null, 500_000L, 500) } returns rounds(6)
        assertEquals(CompactionOutcome.SKIPPED_NOT_DUE, service.compactConversation("conv1", nowMillis = now))

        coVerify(exactly = 0) { conversationRepo.clearWindowAnchorAndDraft(any()) }
        coVerify(exactly = 0) { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `超窗18轮直通单阶段消化_清锚点并补跑欠账结构化与成长分析`() = runBlocking {
        val outside = rounds(18)
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 25L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", null, 500_000L, 500) } returns outside
        coEvery { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "新摘要"
        coEvery { structuredCoordinator.extractAndPersist("char1", deepSeekConfig, "阿远", "") } returns true
        coEvery { growthCoordinator.analyzeAndPersist("char1", deepSeekConfig, "阿远", settings) } returns GrowthAnalysisResult(
            personalityChanges = emptyMap(),
            relationshipChanges = emptyMap(),
            newInterests = emptyList(),
            interestHeatChanges = emptyMap(),
            events = emptyList(),
            narrative = "",
        )

        val phases = mutableListOf<CompactionPhase>()
        var phaseDuringStructured: CompactionPhase? = null
        coEvery { structuredCoordinator.extractAndPersist("char1", deepSeekConfig, "阿远", "") } coAnswers {
            phaseDuringStructured = phases.lastOrNull()
            true
        }
        val outcome = service.compactConversation("conv1", nowMillis = now, onPhaseChange = { phases += it })

        assertEquals(CompactionOutcome.COMPLETED, outcome)
        assertEquals(listOf(CompactionPhase.COMMITTING, CompactionPhase.IDLE), phases)
        assertEquals("摘要与锚点落盘后须立刻解除 COMMITTING，欠账分析期间不得占着 COMMITTING 挡发消息", CompactionPhase.IDLE, phaseDuringStructured)
        // 直通单阶段不调用阶段 1 笔记提取（contextLog.completion 为 0 次）
        coVerify(exactly = 0) { contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) {
            digestCoordinator.digestAndReconcile(any(), "conv1", outside, deepSeekConfig, settings, "阿远", null, false, any())
        }
        coVerify(exactly = 1) { conversationRepo.recordMemorySummaryResult("conv1", true, now) }
        coVerify(exactly = 1) { conversationRepo.clearWindowAnchorAndDraft("conv1") }
        coVerify(exactly = 1) { structuredCoordinator.extractAndPersist("char1", deepSeekConfig, "阿远", "") }
        verify(exactly = 1) { NotificationTemplateWorker.enqueueForCharacter(appContext, "char1") }
        coVerify(exactly = 1) { growthCoordinator.analyzeAndPersist("char1", deepSeekConfig, "阿远", settings) }
    }

    @Test
    fun `时钟回拨早于上次失败时间戳_不被永久锁死在失败短冷却`() = runBlocking {
        val outside = rounds(12)
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L,
            lastMessageDate = now - 30L * 60 * 1000,
            lastMemorySummaryFailureDate = now + 600_000L, // 模拟设备时钟回拨
        )
        coEvery { messageRepo.summarizableRange("conv1", null, 500_000L, 500) } returns outside
        coEvery { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "新摘要"
        coEvery { structuredCoordinator.extractAndPersist(any(), any(), any(), any()) } returns false
        coEvery { growthCoordinator.analyzeAndPersist(any(), any(), any(), any()) } returns GrowthAnalysisResult(
            emptyMap(), emptyMap(), emptyList(), emptyMap(), emptyList(), "",
        )

        val outcome = service.compactConversation("conv1", nowMillis = now)
        assertEquals(CompactionOutcome.COMPLETED, outcome)
    }

    @Test
    fun `T2-2 成长未到轮次时闲时收口仍补跑保底关系评估`() = runBlocking {
        val outside = rounds(12)
        val relNow = 10L * 86_400_000L // 距 creationDate=0L 已 ≥7 天，命中关系保底
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "t", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = relNow - 30L * 60 * 1000,
        )
        coEvery { characterRepo.get("char1") } returns baseCharacter(structuredRounds = 0, growthRounds = 1).copy(
            relationshipMessageCount = 105,
            lastRelationshipAnalysisDate = 0L,
        )
        coEvery { settingsRepo.getAppSettings() } returns settings.copy(relationshipAutoAdvanceEnabled = true)
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.RELATIONSHIP_ANALYSIS) } returns deepSeekConfig
        coEvery { messageRepo.summarizableRange("conv1", null, 500_000L, 500) } returns outside
        coEvery { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "新摘要"

        val outcome = service.compactConversation("conv1", nowMillis = relNow)
        assertEquals(CompactionOutcome.COMPLETED, outcome)
        coVerify(exactly = 0) { growthCoordinator.analyzeAndPersist(any(), any(), any(), any()) }
        coVerify(exactly = 1) { relationshipCoordinator.analyzeAndPersist("char1", deepSeekConfig, "阿远", "aiAutomatic") }
    }
}
