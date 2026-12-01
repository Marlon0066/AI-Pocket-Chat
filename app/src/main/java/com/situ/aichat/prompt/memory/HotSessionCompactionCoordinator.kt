package com.situ.aichat.prompt.memory

import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.di.ChatTurnScope
import com.situ.aichat.prompt.saver.HotSessionPolicy
import com.situ.aichat.work.BackgroundScheduler
import com.situ.aichat.work.HotSessionCompactionWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 热聊闲时收口全局编排器（图纸 §3.6）：
 * 统一管理活跃会话代次与让路信号、四层漏斗（离屏定时 / 退后台延迟 Worker / 回前台抢跑 / 6h 周期兜底）、
 * 单飞去重与触顶 80K/1200 条大跨步收口。绝不直接拼提示词或写 `memorySummary`。
 */
@Singleton
class HotSessionCompactionCoordinator @Inject constructor(
    @ChatTurnScope private val appScope: CoroutineScope,
    private val compactionService: HotSessionCompactionService,
    private val conversationRepo: ConversationRepository,
    private val apiConfigRepo: ApiConfigRepository,
    private val settingsRepo: SettingsRepository,
    private val backgroundScheduler: BackgroundScheduler,
) {
    private val turnGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val phases = ConcurrentHashMap<String, CompactionPhase>()
    private val inFlightJobs = ConcurrentHashMap<String, Deferred<CompactionOutcome>>()
    private val activeChatScreenUuid = AtomicReference<String?>(null)
    private val idleTimerJobs = ConcurrentHashMap<String, Job>()
    /** 进行中回合的有界护栏截止时间戳（防 Android Doze 并发唤醒 RecoveryWorker + CompactionWorker 撞车；自动过期防泄漏）。 */
    private val activeTurnDeadlineMs = ConcurrentHashMap<String, Long>()
    /** 默认 true：进程由通知直回/后台恢复静默拉起时未经过 onAppForeground，收尾可自动补排延迟 Worker。 */
    private val isAppInBackground = AtomicBoolean(true)

    fun currentGeneration(conversationUuid: String): Long = turnGenerations[conversationUuid]?.get() ?: 0L

    fun currentPhase(conversationUuid: String): CompactionPhase = phases[conversationUuid] ?: CompactionPhase.IDLE

    /** 用户刚把消息落库进入 1.8s 合并等待窗：立即取消离屏定时；若后台在 MAP_CHUNKING 则提前让路（保留 COMMITTING 借 1.8s 免费落盘）。 */
    fun notifyUserMessageQueued(conversationUuid: String) {
        idleTimerJobs.remove(conversationUuid)?.cancel()
        if (currentPhase(conversationUuid) == CompactionPhase.MAP_CHUNKING) {
            turnGenerations.computeIfAbsent(conversationUuid) { AtomicLong(0L) }.incrementAndGet()
        }
    }

    /** 用户开始发消息：单调递增该会话活跃代次、登记在途回合护栏并取消离屏定时器，让后台 MAP_CHUNKING 写完当前块即优雅让路。 */
    fun notifyUserTurnStarting(conversationUuid: String): Long {
        idleTimerJobs.remove(conversationUuid)?.cancel()
        activeTurnDeadlineMs[conversationUuid] = System.currentTimeMillis() + ACTIVE_TURN_GUARD_MS
        return turnGenerations.computeIfAbsent(conversationUuid) { AtomicLong(0L) }.incrementAndGet()
    }

    /** 若处于阶段 2 最后落盘态（COMMITTING）最多等 [maxWaitMs]（默认 1.5s）；其余态 0 阻塞返 null。 */
    suspend fun awaitCommittingIfNeeded(conversationUuid: String, maxWaitMs: Long = HotSessionPolicy.FINALIZING_YIELD_WAIT_MS): CompactionOutcome? {
        if (currentPhase(conversationUuid) != CompactionPhase.COMMITTING) return null
        val job = inFlightJobs[conversationUuid] ?: return null
        return try { withTimeoutOrNull(maxWaitMs) { job.await() } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** 触顶 80K tokens 或 1,200 条消息硬护栏时触发强制大跨步收口（上限 [timeoutMs] = 12s），超时/失败返 null 降级。 */
    suspend fun forceCompactNowForHardCap(conversationUuid: String, timeoutMs: Long = HotSessionPolicy.HARD_CAP_WAIT_TIMEOUT_MS): CompactionOutcome? = try {
        withTimeoutOrNull(timeoutMs) {
            val existing = inFlightJobs[conversationUuid]
            if (existing != null) {
                val prev = try { existing.await() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                if (prev == CompactionOutcome.COMPLETED) return@withTimeoutOrNull prev
            }
            launchOrJoinSingleFlight(conversationUuid, force = true).await()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "触顶强制收口失败 conv=${conversationUuid.take(8)} err=${e.javaClass.simpleName}")
        null
    }

    /** 层 1：聊天屏可见态变更。进入聊天屏立即取消离屏定时；离开聊天屏后启动闲置定时协程。 */
    fun setActiveChatScreen(conversationUuid: String, visible: Boolean) {
        if (visible) {
            activeChatScreenUuid.set(conversationUuid)
            idleTimerJobs.remove(conversationUuid)?.cancel()
        } else {
            activeChatScreenUuid.compareAndSet(conversationUuid, null)
            scheduleInAppIdleTimer(conversationUuid)
        }
    }

    /** 回合结束通知：释放活跃回合护栏；若已离屏则启层 1 离屏定时；若此时 App 已在后台（如发完秒划后台/通知直回），补排层 2 延迟 Worker。 */
    fun notifyTurnFinished(conversationUuid: String) {
        activeTurnDeadlineMs.remove(conversationUuid)
        if (activeChatScreenUuid.get() != conversationUuid) scheduleInAppIdleTimer(conversationUuid)
        if (isAppInBackground.get()) scheduleDelayedBackgroundWork()
    }

    /** 层 2：App 退后台 → 若启用热聊且存在待收口会话，按服务商 TTL 排入延迟一次性 Worker（REPLACE）。 */
    fun onAppBackground() {
        isAppInBackground.set(true)
        scheduleDelayedBackgroundWork()
    }

    private fun scheduleDelayedBackgroundWork() {
        appScope.launch {
            try {
                if (!HotSessionPolicy.isEnabled(settingsRepo.getAppSettings(), isInOfflineMode = false)) return@launch
                val pending = conversationRepo.conversationsWithPendingCompaction()
                if (pending.isEmpty()) return@launch
                val chatConfig = apiConfigRepo.resolveConfigValues(ApiFunction.CHAT)
                val delayMs = chatConfig?.let { HotSessionPolicy.idleThresholdMillis(it) }
                    ?: HotSessionPolicy.IDLE_THRESHOLD_STANDARD_MS
                backgroundScheduler.scheduleOneShot(
                    uniqueName = HotSessionCompactionWorker.UNIQUE_DELAYED,
                    workerClass = HotSessionCompactionWorker::class.java,
                    initialDelay = Duration.ofMillis(delayMs),
                    requireNetwork = true,
                    existingPolicy = ExistingWorkPolicy.REPLACE,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "退后台排入延迟收口失败: ${e.javaClass.simpleName}")
            }
        }
    }

    /** 层 3：App 回前台 → 立即取消退后台延迟任务（防切微信误杀），并异步抢跑已达闲置阈值的遗留会话。 */
    fun onAppForeground() {
        isAppInBackground.set(false)
        backgroundScheduler.cancel(HotSessionCompactionWorker.UNIQUE_DELAYED)
        appScope.launch { runForegroundCatchUp() }
    }

    /** 层 4：注册 6 小时低频周期兜底 Worker（KEEP + 要求网络）。 */
    fun schedulePeriodicSweep() {
        backgroundScheduler.schedulePeriodic(
            uniqueName = HotSessionCompactionWorker.UNIQUE_PERIODIC,
            workerClass = HotSessionCompactionWorker::class.java,
            repeatInterval = Duration.ofHours(HotSessionPolicy.PERIODIC_SWEEP_HOURS),
            requireNetwork = true,
            existingPolicy = ExistingPeriodicWorkPolicy.KEEP,
        )
    }

    /** 前台抢跑扫描：筛出已达闲置阈值的待收口会话，按最近活跃降序依次执行收口（多会话逐个现取实时钟）。 */
    internal suspend fun runForegroundCatchUp(nowMillis: Long? = null) {
        try {
            val settings = settingsRepo.getAppSettings()
            if (!HotSessionPolicy.isEnabled(settings, isInOfflineMode = false)) return
            val chatConfig = apiConfigRepo.resolveConfigValues(ApiFunction.CHAT)
            val thresholdMs = chatConfig?.let { HotSessionPolicy.idleThresholdMillis(it) }
                ?: HotSessionPolicy.IDLE_THRESHOLD_STANDARD_MS
            val scanNow = nowMillis ?: System.currentTimeMillis()
            val candidates = conversationRepo.conversationsWithPendingCompaction()
                .filter { HotSessionPolicy.isIdleEligible(it.lastMessageDate, scanNow, thresholdMs) }
                .sortedByDescending { it.lastMessageDate ?: 0L }
            for (conv in candidates) {
                // 不因 activeChatScreenUuid 跳过：用户常停留在某聊天屏切走数小时再回前台，candidates 已过闲置门槛，
                // 若用户在收口途中发消息，notifyUserTurnStarting + shouldYield 双缓冲保证 0 阻塞优雅让路。
                launchOrJoinSingleFlight(conv.uuid, force = false, nowMillis = nowMillis ?: System.currentTimeMillis()).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "回前台抢跑收口异常: ${e.javaClass.simpleName}")
        }
    }

    /** Worker 入口：无待收口会话 0 联网秒退；按最近活跃降序串行消化，返回是否出现可重试的瞬态失败。 */
    suspend fun runBackgroundSweep(nowMillis: Long? = null): Boolean {
        val pending = conversationRepo.conversationsWithPendingCompaction()
        if (pending.isEmpty()) return false
        var hadFailure = false
        for (conv in pending.sortedByDescending { it.lastMessageDate ?: 0L }) {
            val outcome = launchOrJoinSingleFlight(conv.uuid, force = false, nowMillis = nowMillis ?: System.currentTimeMillis()).await()
            if (outcome == CompactionOutcome.FAILED) hadFailure = true
        }
        return hadFailure
    }

    /** 同会话单飞启动或复用在途收口协程；记录启动代次以在用户发消息时精准让路。 */
    internal fun launchOrJoinSingleFlight(
        conversationUuid: String,
        force: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ): Deferred<CompactionOutcome> {
        synchronized(inFlightJobs) {
            val existing = inFlightJobs[conversationUuid]
            if (existing != null && existing.isActive) return existing
            if (!force && (activeTurnDeadlineMs[conversationUuid] ?: 0L) > System.currentTimeMillis()) {
                return CompletableDeferred(CompactionOutcome.YIELDED)
            }
            val startGen = currentGeneration(conversationUuid)
            lateinit var deferred: Deferred<CompactionOutcome>
            deferred = appScope.async(start = CoroutineStart.LAZY) {
                try {
                    compactionService.compactConversation(
                        conversationUuid = conversationUuid,
                        nowMillis = nowMillis,
                        forceIgnoreIdleAndMinRounds = force,
                        shouldYield = { !force && currentGeneration(conversationUuid) != startGen },
                        onPhaseChange = { phase ->
                            if (phase == CompactionPhase.IDLE) phases.remove(conversationUuid)
                            else phases[conversationUuid] = phase
                        },
                    )
                } finally {
                    phases.remove(conversationUuid)
                    inFlightJobs.remove(conversationUuid, deferred)
                }
            }
            inFlightJobs[conversationUuid] = deferred
            deferred.start()
            return deferred
        }
    }

    private fun scheduleInAppIdleTimer(conversationUuid: String) {
        lateinit var job: Job
        job = appScope.launch(start = CoroutineStart.LAZY) {
            try {
                val settings = settingsRepo.getAppSettings()
                if (!HotSessionPolicy.isEnabled(settings, isInOfflineMode = false)) return@launch
                val convo = conversationRepo.get(conversationUuid) ?: return@launch
                if (convo.isInOfflineMode || (convo.pinnedWindowStartTs == null && convo.compactionDraftNotes.isBlank())) return@launch
                val chatConfig = apiConfigRepo.resolveConfigValues(ApiFunction.CHAT)
                val delayMs = chatConfig?.let { HotSessionPolicy.idleThresholdMillis(it) }
                    ?: HotSessionPolicy.IDLE_THRESHOLD_STANDARD_MS
                delay(delayMs)
                if (activeChatScreenUuid.get() == conversationUuid) return@launch
                launchOrJoinSingleFlight(conversationUuid, force = false).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "离屏闲置定时收口异常 conv=${conversationUuid.take(8)} err=${e.javaClass.simpleName}")
            } finally {
                idleTimerJobs.remove(conversationUuid, job)
            }
        }
        idleTimerJobs.put(conversationUuid, job)?.cancel()
        job.start()
    }

    private companion object {
        const val TAG = "HotSessionCoordinator"
        const val ACTIVE_TURN_GUARD_MS = 180_000L
    }
}
