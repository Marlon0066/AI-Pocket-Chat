package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.diagnostics.BgWorkHealthSnapshot
import com.situ.aichat.diagnostics.CallLogRecord
import com.situ.aichat.diagnostics.FailureRateAlert
import com.situ.aichat.diagnostics.FailureRateAudit
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.prompt.memory.TextEmbedder
import kotlin.math.roundToInt

/** 体检总体与单卡健康三档。 */
enum class LogHealthGrade { GOOD, ATTENTION, ACTION_NEEDED }

/** 体检卡 1：手机后台保活与系统排班。 */
data class PhoneSurvivalHealth(
    val isBatteryExempt: Boolean,
    val notificationsGranted: Boolean,
    val pendingJobCount: Int,
    val stoppedWorkerCount: Int,
    val bgSnapshot: BgWorkHealthSnapshot,
    val grade: LogHealthGrade,
)

/** 体检卡 2：深层记忆引擎（严格被动只读枚举，绝不触发 23MB 模型懒加载）。 */
data class DeepMemoryHealth(
    val loadState: TextEmbedder.LoadState,
    val grade: LogHealthGrade,
)

/** 体检卡 3：AI 服务与智能缓存稳定度（24h 窗口）。 */
data class AiServiceHealth(
    val activeConfigLabel: String?,
    val calls24h: Int,
    val failures24h: Int,
    val successRatePercent24h: Int?,
    val avgLatencyMillis24h: Long?,
    val cacheSaverEnabled: Boolean,
    val chatCacheRatePercent24h: Int?,
    val alerts: List<FailureRateAlert>,
    val grade: LogHealthGrade,
)

/** 体检卡 4：本地日志存储与隐私设置概况。 */
data class LogStorageHealth(
    val detailEnabled: Boolean,
    val retentionCount: Int,
    val currentStoredCount: Int,
)

data class LogHealthState(
    val overallGrade: LogHealthGrade,
    val phoneSurvival: PhoneSurvivalHealth,
    val deepMemory: DeepMemoryHealth,
    val aiService: AiServiceHealth,
    val storage: LogStorageHealth,
)

/**
 * 统一系统体检纯装配（卷一 §3.5 锁定）。
 * 不持有 [TextEmbedder] 实例，只接收外部传入的 [TextEmbedder.LoadState] 枚举值。
 */
fun buildLogHealth(
    isBatteryExempt: Boolean,
    notificationsGranted: Boolean,
    bgWork: BgWorkHealthSnapshot,
    embedderLoadState: TextEmbedder.LoadState,
    activeConfigLabel: String?,
    cacheSaverEnabled: Boolean,
    recentRows: List<LogListRow>,
    detailEnabled: Boolean,
    retentionCount: Int,
    currentStoredCount: Int,
    nowMillis: Long,
    failureAlertsOverride: List<FailureRateAlert>? = null,
): LogHealthState {
    val cutoff = nowMillis - FailureRateAudit.WINDOW_MILLIS
    val rows24h = recentRows.filter { it.timestampMillis >= cutoff }
    val calls24h = rows24h.size
    val failures24h = rows24h.count { !it.isSuccess }
    val successRate24h = if (calls24h == 0) null else ((calls24h - failures24h) * 100.0 / calls24h).roundToInt()

    val latencies = rows24h.mapNotNull { it.durationMillis }
    val avgLatency24h = if (latencies.isEmpty()) null else latencies.sum() / latencies.size

    val chatCached = rows24h.filter {
        it.isSuccess &&
            it.source in LogSceneGroup.CHAT_AND_VOICE.sources &&
            it.cacheHitTokens + it.cacheMissTokens > 0
    }
    val chatCacheRate24h = LogFormat.cacheRate(
        hit = chatCached.sumOf { it.cacheHitTokens.toLong() },
        miss = chatCached.sumOf { it.cacheMissTokens.toLong() },
    )

    val failureAlerts = failureAlertsOverride ?: FailureRateAudit.computeFailureRateAlerts(
        entries = rows24h.map { CallLogRecord(it.source, it.isSuccess, it.timestampMillis) },
        nowMillis = nowMillis,
    )

    val hasStoppedWorkers = bgWork.stoppedWorkers.isNotEmpty()
    val phoneGrade = when {
        !isBatteryExempt && hasStoppedWorkers -> LogHealthGrade.ACTION_NEEDED
        !isBatteryExempt || !notificationsGranted || hasStoppedWorkers || bgWork.failedToInspect ->
            LogHealthGrade.ATTENTION
        else -> LogHealthGrade.GOOD
    }

    val memGrade = when (embedderLoadState) {
        TextEmbedder.LoadState.LOADED,
        TextEmbedder.LoadState.NOT_ATTEMPTED,
        -> LogHealthGrade.GOOD
        TextEmbedder.LoadState.FAILED -> LogHealthGrade.ACTION_NEEDED
    }

    val lowCache24h = chatCacheRate24h != null && chatCacheRate24h < LOW_CACHE_THRESHOLD_PERCENT
    val aiGrade = when {
        activeConfigLabel == null || failureAlerts.isNotEmpty() -> LogHealthGrade.ACTION_NEEDED
        failures24h >= 1 || lowCache24h -> LogHealthGrade.ATTENTION
        else -> LogHealthGrade.GOOD
    }

    val overallGrade = maxOf(phoneGrade, memGrade, aiGrade)

    return LogHealthState(
        overallGrade = overallGrade,
        phoneSurvival = PhoneSurvivalHealth(
            isBatteryExempt = isBatteryExempt,
            notificationsGranted = notificationsGranted,
            pendingJobCount = bgWork.pendingJobs.size,
            stoppedWorkerCount = bgWork.stoppedWorkers.size,
            bgSnapshot = bgWork,
            grade = phoneGrade,
        ),
        deepMemory = DeepMemoryHealth(
            loadState = embedderLoadState,
            grade = memGrade,
        ),
        aiService = AiServiceHealth(
            activeConfigLabel = activeConfigLabel,
            calls24h = calls24h,
            failures24h = failures24h,
            successRatePercent24h = successRate24h,
            avgLatencyMillis24h = avgLatency24h,
            cacheSaverEnabled = cacheSaverEnabled,
            chatCacheRatePercent24h = chatCacheRate24h,
            alerts = failureAlerts,
            grade = aiGrade,
        ),
        storage = LogStorageHealth(
            detailEnabled = detailEnabled,
            retentionCount = retentionCount,
            currentStoredCount = currentStoredCount,
        ),
    )
}
