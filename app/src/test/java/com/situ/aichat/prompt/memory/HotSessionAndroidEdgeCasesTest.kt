package com.situ.aichat.prompt.memory

import android.content.Context
import androidx.work.ExistingWorkPolicy
import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.CharacterWriteLock
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.prompt.growth.GrowthAnalysisCoordinator
import com.situ.aichat.prompt.growth.RelationshipAnalysisCoordinator
import com.situ.aichat.prompt.saver.HotSessionPolicy
import com.situ.aichat.ui.chat.HotSessionTurnLoader
import com.situ.aichat.ui.chat.MemoryAnalysisTrigger
import com.situ.aichat.work.BackgroundScheduler
import com.situ.aichat.work.HotSessionCompactionWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Duration

/**
 * 极端边界与安卓生命周期回归锁（发完秒划后台 / 杀进程恢复 / 合并窗让路 / 并发立即整理 / 狂删消息悬空锚点 / 退出见面清锚 / 弱网重试）。
 */
class HotSessionAndroidEdgeCasesTest {

    private lateinit var scope: CoroutineScope
    private val deepSeekConfig = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "k",
        modelName = "deepseek-v4.1-flash",
    )
    private val enabledSettings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 5)

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `发完一句话秒划后台_onAppBackground尚无锚点_后台回合落锚完结后补排UNIQUE_DELAYED`() {
        val compactionService = mockk<HotSessionCompactionService>(relaxed = true)
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val apiConfigRepo = mockk<ApiConfigRepository>()
        val settingsRepo = mockk<SettingsRepository>()
        val backgroundScheduler = mockk<BackgroundScheduler>(relaxed = true)
        val coordinator = HotSessionCompactionCoordinator(scope, compactionService, conversationRepo, apiConfigRepo, settingsRepo, backgroundScheduler)

        coEvery { settingsRepo.getAppSettings() } returns enabledSettings
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns deepSeekConfig

        // 1. t=0.0s 前台发送进入 1.8s 合并窗，t=0.3s 秒划后台：此时尚无锚点，onAppBackground 不会排 Worker
        coordinator.onAppForeground()
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns emptyList()
        coordinator.onAppBackground()
        verify(exactly = 0) {
            backgroundScheduler.scheduleOneShot(
                uniqueName = HotSessionCompactionWorker.UNIQUE_DELAYED,
                workerClass = HotSessionCompactionWorker::class.java,
                initialDelay = any(),
                requireNetwork = any(),
                existingPolicy = any(),
                inputData = any(),
            )
        }

        // 2. t=1.8s 后台回合起锚并答完调用 notifyTurnFinished：检测到 App 已在后台且现已有锚点，立刻补排延迟 Worker
        val pinnedConv = ConversationEntity(uuid = "c1", title = "林晚", characterUuid = "ch1", creationDate = 0L, pinnedWindowStartTs = 1_000L)
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(pinnedConv)
        coEvery { conversationRepo.get("c1") } returns pinnedConv
        coordinator.notifyTurnFinished("c1")

        verify(exactly = 1) {
            backgroundScheduler.scheduleOneShot(
                uniqueName = HotSessionCompactionWorker.UNIQUE_DELAYED,
                workerClass = HotSessionCompactionWorker::class.java,
                initialDelay = Duration.ofMinutes(20),
                requireNetwork = true,
                existingPolicy = ExistingWorkPolicy.REPLACE,
                inputData = null,
            )
        }
    }

    @Test
    fun `合并等待窗notifyUserMessageQueued_对MAP_CHUNKING提前叫停_对COMMITTING不打断借窗落盘`() = runBlocking {
        val defaultScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val compactionService = mockk<HotSessionCompactionService>()
            val coordinator = HotSessionCompactionCoordinator(
                defaultScope, compactionService, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            )
            val enteredMap = CompletableDeferred<Unit>()
            val releaseMap = CompletableDeferred<Unit>()
            coEvery { compactionService.compactConversation("c-map", any(), false, any(), any()) } coAnswers {
                val shouldYield = arg<() -> Boolean>(3)
                arg<(CompactionPhase) -> Unit>(4).invoke(CompactionPhase.MAP_CHUNKING)
                enteredMap.complete(Unit)
                releaseMap.await()
                if (shouldYield()) CompactionOutcome.YIELDED else CompactionOutcome.COMPLETED
            }
            val mapJob = coordinator.launchOrJoinSingleFlight("c-map", force = false)
            enteredMap.await()
            coordinator.notifyUserMessageQueued("c-map")
            releaseMap.complete(Unit)
            assertEquals("MAP_CHUNKING 应在合并窗期间被提前叫停", CompactionOutcome.YIELDED, mapJob.await())

            val enteredCommit = CompletableDeferred<Unit>()
            val releaseCommit = CompletableDeferred<Unit>()
            coEvery { compactionService.compactConversation("c-commit", any(), false, any(), any()) } coAnswers {
                val shouldYield = arg<() -> Boolean>(3)
                arg<(CompactionPhase) -> Unit>(4).invoke(CompactionPhase.COMMITTING)
                enteredCommit.complete(Unit)
                releaseCommit.await()
                if (shouldYield()) CompactionOutcome.YIELDED else CompactionOutcome.COMPLETED
            }
            val commitJob = coordinator.launchOrJoinSingleFlight("c-commit", force = false)
            enteredCommit.await()
            coordinator.notifyUserMessageQueued("c-commit")
            releaseCommit.complete(Unit)
            assertEquals("COMMITTING 不得在合并窗期被打断，借 1.8s 免费落盘", CompactionOutcome.COMPLETED, commitJob.await())
        } finally {
            defaultScope.cancel()
        }
    }

    @Test
    fun `后台分块整理期间用户点了立即整理推进游标_后台不回写旧草稿也不重复合并`() = runBlocking {
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>()
        val messageRepo = mockk<MessageRepository>()
        val settingsRepo = mockk<SettingsRepository>()
        val apiConfigRepo = mockk<ApiConfigRepository>()
        val userProfileDao = mockk<UserProfileDao>()
        val memoryService = mockk<MemoryService>()
        val digestCoordinator = mockk<MemoryDigestCoordinator>(relaxed = true)
        val contextLog = mockk<ContextLogService>()

        val service = HotSessionCompactionService(
            mockk<Context>(relaxed = true), conversationRepo, characterRepo, messageRepo, settingsRepo,
            apiConfigRepo, userProfileDao, memoryService, digestCoordinator,
            mockk(relaxed = true), mockk<GrowthAnalysisCoordinator>(relaxed = true),
            mockk<RelationshipAnalysisCoordinator>(relaxed = true), contextLog,
        )
        val now = 50_000_000L
        val beforeConvo = ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastSummarizedMessageDate = null, lastMessageDate = now - 30L * 60 * 1000,
        )
        val afterManualConvo = beforeConvo.copy(pinnedWindowStartTs = null, lastSummarizedMessageDate = 90_000L)
        var cursorAdvanced = false
        coEvery { conversationRepo.get("conv1") } answers { if (cursorAdvanced) afterManualConvo else beforeConvo }
        coEvery { characterRepo.get("char1") } returns CharacterEntity(uuid = "char1", name = "林晚", creationDate = 0L)
        coEvery { settingsRepo.getAppSettings() } returns enabledSettings
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns deepSeekConfig
        coEvery { userProfileDao.get() } returns UserProfileEntity(nickname = "阿远")
        coEvery { conversationRepo.getByCharacter("char1") } returns emptyList()
        coEvery { memoryService.shortTermWindowCutoffMillis("conv1", 5) } returns 100_000L
        val outside40 = (1..40).flatMap { i ->
            listOf(
                MessageEntity(messageUUID = "u$i", conversationUuid = "conv1", roleRaw = "user", content = "问$i", timestamp = i * 200L),
                MessageEntity(messageUUID = "a$i", conversationUuid = "conv1", roleRaw = "assistant", content = "答$i", timestamp = i * 200L + 100L),
            )
        }
        coEvery { messageRepo.summarizableRange("conv1", null, 100_000L, 500) } returns outside40
        coEvery { messageRepo.windowHeadOnlineMessages("conv1", 100_000L, 40) } returns emptyList()
        coEvery { contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            // 模拟块 1 跑 LLM 期间用户点了「立即整理」把游标推到了 90_000L
            cursorAdvanced = true
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            "[2026-12-01] 块1笔记"
        }

        val outcome = service.compactConversation("conv1", nowMillis = now)
        assertEquals(CompactionOutcome.YIELDED, outcome)
        coVerify(exactly = 0) { conversationRepo.updateCompactionDraft(any(), any(), any(), any()) }
        coVerify(exactly = 0) { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `关开关清理残留僵尸锚点_狂删锚点后消息悬空自动重锚自愈`() = runBlocking {
        val messageRepo = mockk<MessageRepository>()
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val coordinator = mockk<HotSessionCompactionCoordinator>(relaxed = true)
        val loader = HotSessionTurnLoader(messageRepo, conversationRepo, coordinator)

        // 1. 用户关闭缓存优化：清掉旧僵尸锚点与草稿
        val zombieConvo = ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 5_000L, compactionDraftNotes = "旧草稿",
        )
        coEvery { messageRepo.recentChronological("conv1", 500) } returns emptyList()
        val offLoaded = loader.loadForTurn(zombieConvo, enabledSettings.copy(cacheSaverEnabled = false), deepSeekConfig)
        assertFalse(offLoaded.hotSessionActive)
        coVerify(exactly = 1) { conversationRepo.clearWindowAnchorAndDraft("conv1") }

        // 2. 用户狂删锚点后的大批消息，导致 recentSince 只剩刚发的新消息 1 条，但更早还有 4 轮老消息 → 自动重锚自愈
        val strandedConvo = ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 9_000L,
        )
        val olderAndNew = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv1", roleRaw = "user", content = "早1", timestamp = 1_000L),
            MessageEntity(messageUUID = "a1", conversationUuid = "conv1", roleRaw = "assistant", content = "答1", timestamp = 1_100L),
            MessageEntity(messageUUID = "u2", conversationUuid = "conv1", roleRaw = "user", content = "早2", timestamp = 2_000L),
            MessageEntity(messageUUID = "a2", conversationUuid = "conv1", roleRaw = "assistant", content = "答2", timestamp = 2_100L),
            MessageEntity(messageUUID = "u-new", conversationUuid = "conv1", roleRaw = "user", content = "新发的", timestamp = 10_000L),
        )
        every { coordinator.currentPhase("conv1") } returns CompactionPhase.IDLE
        coEvery { conversationRepo.get("conv1") } returns strandedConvo
        coEvery { messageRepo.recentSinceChronological("conv1", 9_000L, HotSessionPolicy.MAX_HOT_SESSION_MESSAGES) } returns listOf(olderAndNew.last())
        coEvery { messageRepo.recentChronological("conv1", 500) } returns olderAndNew

        val healed = loader.loadForTurn(strandedConvo, enabledSettings, deepSeekConfig)
        assertEquals("悬空锚点自愈后必须找回早先消息不隐身", olderAndNew, healed.history)
        assertNotNull(healed.pinnedWindowStartTs)
        assertEquals(1_000L, healed.pinnedWindowStartTs)
        coVerify(exactly = 1) { conversationRepo.updatePinnedWindowStart("conv1", 1_000L) }
    }

    @Test
    fun `退出线下触发常规摘要成功后同步清锚点_Worker扫到失败返回hadFailure驱动退避重试`() = runBlocking {
        // 1. MemoryAnalysisTrigger 常规摘要成功后清热聊锚点与草稿（保护退出线下见面路径）
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>()
        val memoryService = mockk<MemoryService>()
        val digestCoordinator = mockk<MemoryDigestCoordinator>()
        val trigger = MemoryAnalysisTrigger(
            scope = scope,
            conversationUuid = "conv1",
            characterRepo = characterRepo,
            conversationRepo = conversationRepo,
            characterWriteLock = mockk<CharacterWriteLock>(relaxed = true),
            memoryService = memoryService,
            digestCoordinator = digestCoordinator,
            structuredCoordinator = mockk(relaxed = true),
            apiConfigRepo = mockk(relaxed = true),
            settingsRepo = mockk(relaxed = true),
            userProfileDao = mockk(relaxed = true),
            onStructuredMemoryExtracted = {},
        )
        val msgs = (1..12).map { i ->
            MessageEntity(messageUUID = "u$i", conversationUuid = "conv1", roleRaw = "user", content = "句$i", timestamp = i * 100L)
        }
        coEvery { characterRepo.get("c1") } returns CharacterEntity(uuid = "c1", name = "林晚", creationDate = 0L)
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 100L,
        )
        coEvery { memoryService.collectMessagesOutsideWindow("c1", "conv1", 5) } returns msgs
        coEvery { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "摘要"

        trigger.checkAndTriggerMemorySummary("c1", deepSeekConfig, enabledSettings, "阿远", deferPrefixWrite = false)
        coVerify(exactly = 1) { conversationRepo.clearWindowAnchorAndDraft("conv1") }

        // 2. runBackgroundSweep 遇 FAILED 返回 true 供 Worker 触发 Result.retry()
        val compactionService = mockk<HotSessionCompactionService>()
        val coord = HotSessionCompactionCoordinator(scope, compactionService, conversationRepo, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(
            ConversationEntity(uuid = "c-fail", title = "林晚", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 1_000L),
        )
        coEvery { compactionService.compactConversation("c-fail", any(), false, any(), any()) } returns CompactionOutcome.FAILED
        assertTrue("存在 FAILED 会话应返回 true 供 Worker 有限退避重试", coord.runBackgroundSweep())
    }

    @Test
    fun `Doze并发唤醒_在途补回复进行中时后台收口自动让路_回合结束释放后再扫可正常执行`() = runBlocking {
        val compactionService = mockk<HotSessionCompactionService>()
        val conversationRepo = mockk<ConversationRepository>(relaxed = true)
        val coord = HotSessionCompactionCoordinator(scope, compactionService, conversationRepo, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
        val pendingConv = ConversationEntity(uuid = "c-doze", title = "林晚", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 1_000L, lastMessageDate = 10_000L)
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(pendingConv)
        coEvery { compactionService.compactConversation("c-doze", any(), false, any(), any()) } returns CompactionOutcome.COMPLETED

        // 1. RecoveryWorker 先起回合调用 notifyUserTurnStarting → 此时 Doze 同时唤醒 CompactionWorker
        coord.notifyUserTurnStarting("c-doze")
        assertFalse("在途回合让路是 YIELDED 而非 FAILED", coord.runBackgroundSweep())
        coVerify(exactly = 0) { compactionService.compactConversation("c-doze", any(), false, any(), any()) }

        // 2. 回合完成调用 notifyTurnFinished 释放护栏 → 下次扫库正常收口
        coord.notifyTurnFinished("c-doze")
        assertFalse(coord.runBackgroundSweep())
        coVerify(exactly = 1) { compactionService.compactConversation("c-doze", any(), false, any(), any()) }
    }
}
