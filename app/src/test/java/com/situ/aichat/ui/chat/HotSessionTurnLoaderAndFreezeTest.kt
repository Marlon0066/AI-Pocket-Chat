package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.GrowthAnalysisMetadata
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.StructuredMemoryMetadata
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.CharacterWriteLock
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.prompt.growth.AffectKernel
import com.situ.aichat.prompt.growth.GrowthAnalysisCoordinator
import com.situ.aichat.prompt.growth.GrowthAnalysisResult
import com.situ.aichat.prompt.growth.IntentKernel
import com.situ.aichat.prompt.growth.RelationshipAnalysisCoordinator
import com.situ.aichat.prompt.memory.CompactionPhase
import com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator
import com.situ.aichat.prompt.memory.MemoryDigestCoordinator
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.StructuredMemoryCoordinator
import com.situ.aichat.prompt.saver.HotSessionPolicy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-1（热聊缓存冻结与闲时无损收口 §7 · E2/E4）：
 * 验证 `HotSessionTurnLoader` 首轮落锚、续轮走 `recentSinceChronological(1200)`、关开关/线下回退原路，
 * 以及热聊期 `deferPrefixWrite=true` 跳过中途摘要/结构化/成长 LLM 调用但 `affectKernel`/`intentKernel` tick 与计数必调。
 */
class HotSessionTurnLoaderAndFreezeTest {

    private val messageRepo = mockk<MessageRepository>()
    private val conversationRepo = mockk<ConversationRepository>(relaxed = true)
    private val coordinator = mockk<HotSessionCompactionCoordinator>(relaxed = true)
    private val loader = HotSessionTurnLoader(messageRepo, conversationRepo, coordinator)

    private val chatConfig = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "k",
        modelName = "deepseek-chat",
    )
    private val enabledSettings = AppSettings(
        cacheSaverEnabled = true,
        autoSummarizeInterval = 10,
        shortTermMemoryLength = 5,
        growthSystemEnabled = true,
        structuredMemoryInterval = 1,
        growthAnalysisInterval = 1,
    )

    private fun buildHistory(rounds: Int): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = 1_000L
        for (i in 1..rounds) {
            list += MessageEntity(messageUUID = "u$i", conversationUuid = "conv1", roleRaw = "user", content = "问$i", timestamp = ts)
            ts += 100L
            list += MessageEntity(messageUUID = "a$i", conversationUuid = "conv1", roleRaw = "assistant", content = "答$i", timestamp = ts)
            ts += 100L
        }
        return list
    }

    @Test
    fun `首轮原子落锚_续轮走recentSinceChronological1200_关开关与线下退回原路`() = runBlocking {
        every { coordinator.currentPhase("conv1") } returns CompactionPhase.IDLE
        val initialHistory = buildHistory(8)
        val unpinnedConvo = ConversationEntity(uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L)
        coEvery { conversationRepo.get("conv1") } returns unpinnedConvo
        coEvery { messageRepo.recentChronological("conv1", 500) } returns initialHistory

        // 首轮：落锚 pinWindowStartIfNull
        val first = loader.loadForTurn(unpinnedConvo, enabledSettings, chatConfig)
        assertTrue(first.hotSessionActive)
        assertNotNull(first.pinnedWindowStartTs)
        coVerify(exactly = 1) { conversationRepo.pinWindowStartIfNull("conv1", first.pinnedWindowStartTs!!) }

        // 续轮：已有锚点 → 走 recentSinceChronological(1200)
        val pinnedConvo = unpinnedConvo.copy(pinnedWindowStartTs = first.pinnedWindowStartTs)
        val grownHistory = buildHistory(15)
        coEvery { conversationRepo.get("conv1") } returns pinnedConvo
        coEvery { messageRepo.recentSinceChronological("conv1", first.pinnedWindowStartTs!!, HotSessionPolicy.MAX_HOT_SESSION_MESSAGES) } returns grownHistory

        val second = loader.loadForTurn(pinnedConvo, enabledSettings, chatConfig)
        assertTrue(second.hotSessionActive)
        assertEquals(first.pinnedWindowStartTs, second.pinnedWindowStartTs)
        assertEquals(grownHistory, second.history)
        coVerify(exactly = 1) { messageRepo.recentSinceChronological("conv1", first.pinnedWindowStartTs!!, 1_200) }

        // 关闭开关或线下模式：不启用热聊冻结、退回 recentChronological(500)
        val offRes = loader.loadForTurn(pinnedConvo, enabledSettings.copy(cacheSaverEnabled = false), chatConfig)
        assertFalse(offRes.hotSessionActive)
        assertNull(offRes.pinnedWindowStartTs)

        val offlineRes = loader.loadForTurn(pinnedConvo.copy(isInOfflineMode = true), enabledSettings, chatConfig)
        assertFalse(offlineRes.hotSessionActive)
        assertNull(offlineRes.pinnedWindowStartTs)
    }

    @Test
    fun `首次起锚窗外存在未总结轮时动态扩展零真空_收口后已总结则精准落回基准窗`() = runBlocking {
        every { coordinator.currentPhase("conv1") } returns CompactionPhase.IDLE
        val history8 = buildHistory(8) // shortTermMemoryLength = 5 → 窗外 3 轮（u1..u3）
        coEvery { messageRepo.recentChronological("conv1", 500) } returns history8

        // 1. 从未总结（lastSummarizedMessageDate = null）：起锚应扩至 5 + 3 = 8 轮，首条锚在 u1，零记忆真空
        val unsummarizedConvo = ConversationEntity(uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L)
        coEvery { conversationRepo.get("conv1") } returns unsummarizedConvo
        val firstPin = loader.loadForTurn(unsummarizedConvo, enabledSettings, chatConfig)
        assertEquals("窗外 3 轮未总结时首次起锚必须覆盖到 u1，绝不制造记忆真空", history8.first().timestamp, firstPin.pinnedWindowStartTs)

        // 2. 已总结到窗前（lastSummarizedMessageDate = a3.timestamp）：窗外未总结 = 0，精准落回 5 轮基准窗（a3）
        val a3Ts = history8.first { it.messageUUID == "a3" }.timestamp
        val summarizedConvo = unsummarizedConvo.copy(lastSummarizedMessageDate = a3Ts)
        coEvery { conversationRepo.get("conv1") } returns summarizedConvo
        val postCompactPin = loader.loadForTurn(summarizedConvo, enabledSettings, chatConfig)
        assertEquals("收口后窗外未总结为 0，应精准落回 5 轮基准窗起点 a3", a3Ts, postCompactPin.pinnedWindowStartTs)
    }

    @Test
    fun `COMMITTING等待完成时标记stateRefreshed并返回最新会话快照`() = runBlocking {
        val oldConvo = ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastSummarizedMessageDate = null,
        )
        val afterCommitConvo = oldConvo.copy(pinnedWindowStartTs = null, lastSummarizedMessageDate = 5_000L)
        val slimHistory = buildHistory(5)

        every { coordinator.currentPhase("conv1") } returns CompactionPhase.COMMITTING
        coEvery { coordinator.awaitCommittingIfNeeded("conv1", HotSessionPolicy.FINALIZING_YIELD_WAIT_MS) } returns com.situ.aichat.prompt.memory.CompactionOutcome.COMPLETED
        coEvery { conversationRepo.get("conv1") } returns afterCommitConvo
        coEvery { messageRepo.recentChronological("conv1", 500) } returns slimHistory

        val loaded = loader.loadForTurn(oldConvo, enabledSettings, chatConfig)
        assertTrue("COMMITTING 完成后必须标记 stateRefreshed 通知引擎重读最新记忆", loaded.stateRefreshed)
        assertEquals(afterCommitConvo, loaded.refreshedConversation)
    }

    @Test
    fun `热聊期deferPrefixWrite跳过中途摘要与结构化成长LLM_但内核tick与计数必执行_关闭后恢复触发`() = runBlocking {
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val writeLock = mockk<CharacterWriteLock>()
        val memoryService = mockk<MemoryService>(relaxed = true)
        val digestCoordinator = mockk<MemoryDigestCoordinator>(relaxed = true)
        val structuredCoordinator = mockk<StructuredMemoryCoordinator>(relaxed = true)
        val apiConfigRepo = mockk<ApiConfigRepository>(relaxed = true)
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        val userProfileDao = mockk<UserProfileDao>(relaxed = true)
        val growthCoordinator = mockk<GrowthAnalysisCoordinator>()
        val relationshipCoordinator = mockk<RelationshipAnalysisCoordinator>(relaxed = true)
        val affectKernel = mockk<AffectKernel>(relaxed = true)
        val intentKernel = mockk<IntentKernel>(relaxed = true)

        coEvery { writeLock.withCharacterLock<Any?>(any(), any()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }
        coEvery { characterRepo.get("c1") } returns CharacterEntity(
            uuid = "c1", name = "林晚", creationDate = 0L,
            structuredMemoryMetadataJSON = StructuredMemoryMetadata(roundsSinceLastExtraction = 5).encode(),
            growthMetadataJSON = GrowthJson.encode(GrowthAnalysisMetadata(roundsSinceLastAnalysis = 5)),
        )
        coEvery { growthCoordinator.analyzeAndPersist(any(), any(), any(), any()) } returns GrowthAnalysisResult(
            emptyMap(), emptyMap(), emptyList(), emptyMap(), emptyList(), "",
        )

        val memTrigger = MemoryAnalysisTrigger(
            scope = CoroutineScope(Dispatchers.Unconfined),
            conversationUuid = "conv1",
            characterRepo = characterRepo,
            conversationRepo = conversationRepo,
            characterWriteLock = writeLock,
            memoryService = memoryService,
            digestCoordinator = digestCoordinator,
            structuredCoordinator = structuredCoordinator,
            apiConfigRepo = apiConfigRepo,
            settingsRepo = settingsRepo,
            userProfileDao = userProfileDao,
            onStructuredMemoryExtracted = {},
        )
        val relTrigger = RelationshipAnalysisTrigger(
            scope = CoroutineScope(Dispatchers.Unconfined),
            characterRepo = characterRepo,
            characterWriteLock = writeLock,
            apiConfigRepo = apiConfigRepo,
            growthCoordinator = growthCoordinator,
            relationshipCoordinator = relationshipCoordinator,
            affectKernel = affectKernel,
            intentKernel = intentKernel,
        )

        // 1. deferPrefixWrite = true：摘要零执行；结构化与成长只递增计数 + 跑两内核 tick，跳过 LLM
        memTrigger.checkAndTriggerMemorySummary("c1", chatConfig, enabledSettings, "阿远", deferPrefixWrite = true)
        memTrigger.incrementStructuredMemoryRoundAndCheck("c1", chatConfig, enabledSettings, "阿远", deferPrefixWrite = true)
        relTrigger.incrementGrowthRoundAndCheck("c1", chatConfig, enabledSettings, "阿远", userText = "晚安", deferPrefixWrite = true)

        coVerify(exactly = 0) { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { structuredCoordinator.extractAndPersist(any(), any(), any(), any()) }
        coVerify(exactly = 0) { growthCoordinator.analyzeAndPersist(any(), any(), any(), any()) }
        coVerify(exactly = 1) { characterRepo.updateStructuredMemoryMetadata("c1", any()) }
        coVerify(exactly = 1) { characterRepo.updateGrowthMetadata("c1", any()) }
        coVerify(exactly = 1) { affectKernel.tick("c1", any()) }
        coVerify(exactly = 1) { intentKernel.tick("c1", any(), "晚安") }

        // 2. deferPrefixWrite = false：恢复正常触发 LLM
        memTrigger.incrementStructuredMemoryRoundAndCheck("c1", chatConfig, enabledSettings, "阿远", deferPrefixWrite = false)
        relTrigger.incrementGrowthRoundAndCheck("c1", chatConfig, enabledSettings, "阿远", userText = "早安", deferPrefixWrite = false)
        coVerify(exactly = 1) { structuredCoordinator.extractAndPersist("c1", chatConfig, "阿远", "") }
        coVerify(exactly = 1) { growthCoordinator.analyzeAndPersist("c1", chatConfig, "阿远", enabledSettings) }

        // 3. T2-2：关系分析 deferPrefixWrite = true 时仅递增 relationshipMessageCount，不中途调 LLM；关闭后恢复触发保底关系评估
        val relSettings = enabledSettings.copy(relationshipAutoAdvanceEnabled = true)
        coEvery { apiConfigRepo.resolveConfigValues(com.situ.aichat.data.model.ApiFunction.RELATIONSHIP_ANALYSIS) } returns chatConfig
        coEvery { characterRepo.get("c1") } returns CharacterEntity(
            uuid = "c1", name = "林晚", creationDate = 0L,
            relationshipMessageCount = 120,
            lastRelationshipAnalysisDate = 0L,
        )
        relTrigger.incrementRelationshipRoundAndCheck("c1", relSettings, "阿远", deferPrefixWrite = true)
        coVerify(exactly = 1) { characterRepo.updateRelationshipMessageCount("c1", 121) }
        coVerify(exactly = 0) { relationshipCoordinator.analyzeAndPersist(any(), any(), any(), any()) }

        relTrigger.incrementRelationshipRoundAndCheck("c1", relSettings, "阿远", deferPrefixWrite = false)
        coVerify(exactly = 2) { characterRepo.updateRelationshipMessageCount("c1", 121) }
        coVerify(exactly = 1) { relationshipCoordinator.analyzeAndPersist("c1", chatConfig, "阿远", "aiAutomatic") }
    }
}
