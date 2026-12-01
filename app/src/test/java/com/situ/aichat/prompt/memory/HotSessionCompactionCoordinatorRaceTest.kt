package com.situ.aichat.prompt.memory

import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.work.BackgroundScheduler
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-5（热聊缓存冻结与闲时无损收口 §7 · E10/E11/E14）：
 * 用可控 `CompletableDeferred` 门控验证并发撞车协议：
 * 1. `MAP_CHUNKING` 撞上用户发消息：0 阻塞放行，当前块写完草稿后 `shouldYield()` 返回 true 优雅 `YIELDED`，下次断点续传；
 * 2. `COMMITTING` 撞车（快速完成 vs 超 1.5s 超时）：500ms 内完成拿 `COMPLETED` 瘦身窗；超时放行旧窗且阶段 2 检测代次变更放弃覆写。
 */
class HotSessionCompactionCoordinatorRaceTest {

    private lateinit var scope: CoroutineScope
    private val compactionService = mockk<HotSessionCompactionService>()
    private val conversationRepo = mockk<ConversationRepository>(relaxed = true)
    private val apiConfigRepo = mockk<ApiConfigRepository>(relaxed = true)
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val backgroundScheduler = mockk<BackgroundScheduler>(relaxed = true)
    private lateinit var coordinator: HotSessionCompactionCoordinator

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        coordinator = HotSessionCompactionCoordinator(
            appScope = scope,
            compactionService = compactionService,
            conversationRepo = conversationRepo,
            apiConfigRepo = apiConfigRepo,
            settingsRepo = settingsRepo,
            backgroundScheduler = backgroundScheduler,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `MAP_CHUNKING撞上发消息_0阻塞立即放行_块完即YIELDED_下次续传`() = runBlocking {
        val enteredChunk1 = CompletableDeferred<Unit>()
        val releaseChunk1 = CompletableDeferred<Unit>()
        var draftPersisted = false
        var yieldObserved = false

        coEvery {
            compactionService.compactConversation("conv1", any(), false, any(), any())
        } coAnswers {
            val shouldYield = arg<() -> Boolean>(3)
            val onPhase = arg<(CompactionPhase) -> Unit>(4)
            onPhase(CompactionPhase.MAP_CHUNKING)
            enteredChunk1.complete(Unit)
            releaseChunk1.await()
            draftPersisted = true
            yieldObserved = shouldYield()
            onPhase(CompactionPhase.IDLE)
            if (yieldObserved) CompactionOutcome.YIELDED else CompactionOutcome.COMPLETED
        }

        val job = coordinator.launchOrJoinSingleFlight("conv1", force = false)
        enteredChunk1.await()
        assertEquals(CompactionPhase.MAP_CHUNKING, coordinator.currentPhase("conv1"))

        // 用户发消息：MAP_CHUNKING 下 0 阻塞立即返回 null
        val t0 = System.nanoTime()
        val waited = coordinator.awaitCommittingIfNeeded("conv1", maxWaitMs = 1_500L)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertNull("MAP_CHUNKING 不得阻塞发消息", waited)
        assertTrue("MAP_CHUNKING 放行耗时应接近 0ms（实测 ${elapsedMs}ms）", elapsedMs < 200L)

        // 递增活跃代次 → 放行当前块结束 → 后台看到 shouldYield()==true 优雅 YIELDED
        coordinator.notifyUserTurnStarting("conv1")
        releaseChunk1.complete(Unit)
        assertEquals(CompactionOutcome.YIELDED, job.await())
        assertTrue("当前块草稿已完成落盘", draftPersisted)
        assertTrue("后台检测到代次递增", yieldObserved)
    }

    @Test
    fun `COMMITTING撞车_快速完成拿到COMPLETED瘦身窗`() = runBlocking {
        val enteredCommit = CompletableDeferred<Unit>()
        val releaseCommit = CompletableDeferred<Unit>()

        coEvery {
            compactionService.compactConversation("conv1", any(), false, any(), any())
        } coAnswers {
            val shouldYield = arg<() -> Boolean>(3)
            val onPhase = arg<(CompactionPhase) -> Unit>(4)
            onPhase(CompactionPhase.COMMITTING)
            enteredCommit.complete(Unit)
            releaseCommit.await()
            onPhase(CompactionPhase.IDLE)
            if (shouldYield()) CompactionOutcome.YIELDED else CompactionOutcome.COMPLETED
        }

        val job = coordinator.launchOrJoinSingleFlight("conv1", force = false)
        enteredCommit.await()
        assertEquals(CompactionPhase.COMMITTING, coordinator.currentPhase("conv1"))

        // 30ms 后完成落盘（在 1.5s 预算内）→ awaitCommittingIfNeeded 真在 COMMITTING 期间等待并拿到 COMPLETED
        val releaser = async(Dispatchers.Default) {
            delay(30L)
            releaseCommit.complete(Unit)
        }
        val outcome = coordinator.awaitCommittingIfNeeded("conv1", maxWaitMs = 1_500L)
        releaser.await()
        assertEquals(CompactionOutcome.COMPLETED, outcome)
        assertEquals(CompactionOutcome.COMPLETED, job.await())
    }

    @Test
    fun `COMMITTING撞车超1_5s超时_放行旧窗且阶段2落盘前检测到代次变化放弃覆写`() = runBlocking {
        val enteredCommit = CompletableDeferred<Unit>()
        val releaseSlowCommit = CompletableDeferred<Unit>()

        coEvery {
            compactionService.compactConversation("conv1", any(), false, any(), any())
        } coAnswers {
            val shouldYield = arg<() -> Boolean>(3)
            val onPhase = arg<(CompactionPhase) -> Unit>(4)
            onPhase(CompactionPhase.COMMITTING)
            enteredCommit.complete(Unit)
            releaseSlowCommit.await()
            val aborted = shouldYield()
            onPhase(CompactionPhase.IDLE)
            if (aborted) CompactionOutcome.YIELDED else CompactionOutcome.COMPLETED
        }

        val job = coordinator.launchOrJoinSingleFlight("conv1", force = false)
        enteredCommit.await()

        // 模拟超时（用 100ms 窗口验证超时机制）→ 放行旧窗 → 递增代次 → 慢提交随后完成时发现代次已变放弃覆写返回 YIELDED
        val timedOut = coordinator.awaitCommittingIfNeeded("conv1", maxWaitMs = 100L)
        assertNull("超时必须立即返回 null 放行旧窗", timedOut)
        coordinator.notifyUserTurnStarting("conv1")

        releaseSlowCommit.complete(Unit)
        assertEquals("超时后用户已发消息，慢提交必须放弃覆写返回 YIELDED", CompactionOutcome.YIELDED, job.await())
    }

    @Test
    fun `回前台抢跑不跳过当前停留聊天屏的闲置会话`() = runBlocking {
        val now = 50_000_000L
        val idleConv = com.situ.aichat.data.local.entity.ConversationEntity(
            uuid = "conv-open", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 30L * 60 * 1000,
        )
        coEvery { settingsRepo.getAppSettings() } returns com.situ.aichat.data.model.AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10)
        coEvery { apiConfigRepo.resolveConfigValues(com.situ.aichat.data.model.ApiFunction.CHAT) } returns null
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(idleConv)
        coEvery { compactionService.compactConversation("conv-open", now, false, any(), any()) } returns CompactionOutcome.COMPLETED

        // 用户切走前停留在 conv-open，数小时回前台时 ChatScreen 先置 activeChatScreenUuid = conv-open
        coordinator.setActiveChatScreen("conv-open", visible = true)
        coordinator.runForegroundCatchUp(nowMillis = now)

        io.mockk.coVerify(exactly = 1) { compactionService.compactConversation("conv-open", now, false, any(), any()) }
    }

    @Test
    fun `硬护栏等待在途任务超时时不吞CancellationException也不误启第二趟force任务`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val neverFinish = CompletableDeferred<Unit>()
        var callCount = 0
        coEvery { compactionService.compactConversation("conv-cap", any(), any(), any(), any()) } coAnswers {
            callCount++
            entered.complete(Unit)
            neverFinish.await()
            CompactionOutcome.COMPLETED
        }

        val bg = coordinator.launchOrJoinSingleFlight("conv-cap", force = false)
        entered.await()

        val outcome = coordinator.forceCompactNowForHardCap("conv-cap", timeoutMs = 80L)
        assertNull("超时应返回 null 走安全降级", outcome)
        delay(50L)
        assertEquals("绝不可因 runCatching 吞超时异常而误启动第二趟 force 收口", 1, callCount)
        bg.cancel()
    }

    @Test
    fun `离屏定时连续触发两次后再切回前台_旧任务finally不误删新定时且新定时被正确取消`() = runBlocking {
        val conv = com.situ.aichat.data.local.entity.ConversationEntity(
            uuid = "conv-timer", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = 10_000L,
        )
        coEvery { settingsRepo.getAppSettings() } returns com.situ.aichat.data.model.AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10)
        coEvery { conversationRepo.get("conv-timer") } returns conv
        coEvery { apiConfigRepo.resolveConfigValues(com.situ.aichat.data.model.ApiFunction.CHAT) } returns null

        // 连续两次排定时（setViewVisible(false) 紧跟 notifyTurnFinished），旧 job1 取消的 finally 绝不可误删 job2
        coordinator.setActiveChatScreen("conv-timer", visible = false)
        coordinator.notifyTurnFinished("conv-timer")
        delay(30L)
        // 用户切回前台后应能干净取消 job2（不泄漏/不触发收口）
        coordinator.setActiveChatScreen("conv-timer", visible = true)
        delay(30L)
        io.mockk.coVerify(exactly = 0) { compactionService.compactConversation("conv-timer", any(), any(), any(), any()) }
    }
}
