package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.diagnostics.BgStoppedWorkerItem
import com.situ.aichat.diagnostics.BgWorkHealthSnapshot
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.prompt.memory.TextEmbedder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * T1-4（状态与日志重构·卷一 §7 · E1/E11/E12）：
 * 系统体检 GOOD / ATTENTION / ACTION_NEEDED 边界、深层记忆三态被动只读、首装无配置与快照读取失败降级。
 */
class LogHealthModelTest {

    private val now = 1_764_662_400_000L

    @Test
    fun allHealthy_withIdleDeepMemory_reportsGood() {
        val state = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(),
            embedderLoadState = TextEmbedder.LoadState.NOT_ATTEMPTED,
            activeConfigLabel = "DeepSeek · deepseek-chat",
            cacheSaverEnabled = true,
            recentRows = emptyList(),
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 0,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.GOOD, state.overallGrade)
        assertEquals(LogHealthGrade.GOOD, state.phoneSurvival.grade)
        assertEquals("NOT_ATTEMPTED 待命态绝不误报红", LogHealthGrade.GOOD, state.deepMemory.grade)
        assertEquals(LogHealthGrade.GOOD, state.aiService.grade)
        assertNull(state.aiService.successRatePercent24h)
    }

    @Test
    fun coldStartWithoutAiConfig_reportsActionNeededButDeepMemoryStaysGood() {
        val state = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(),
            embedderLoadState = TextEmbedder.LoadState.NOT_ATTEMPTED,
            activeConfigLabel = null,
            cacheSaverEnabled = false,
            recentRows = emptyList(),
            detailEnabled = false,
            retentionCount = 100,
            currentStoredCount = 0,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ACTION_NEEDED, state.overallGrade)
        assertEquals(LogHealthGrade.ACTION_NEEDED, state.aiService.grade)
        assertEquals(LogHealthGrade.GOOD, state.deepMemory.grade)
    }

    @Test
    fun deepMemoryFailed_triggersActionNeeded() {
        val state = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(),
            embedderLoadState = TextEmbedder.LoadState.FAILED,
            activeConfigLabel = "OpenAI · gpt-4o",
            cacheSaverEnabled = true,
            recentRows = emptyList(),
            detailEnabled = true,
            retentionCount = 200,
            currentStoredCount = 12,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ACTION_NEEDED, state.overallGrade)
        assertEquals(LogHealthGrade.ACTION_NEEDED, state.deepMemory.grade)
    }

    @Test
    fun batteryRestrictedWithStoppedWorkers_triggersActionNeeded_whileExemptOnlyAttention() {
        val stopped = BgWorkHealthSnapshot(
            stoppedWorkers = listOf(BgStoppedWorkerItem("ScheduleWorker", "ENQUEUED", "后台被限制", 2)),
        )
        val restricted = buildLogHealth(
            isBatteryExempt = false,
            notificationsGranted = true,
            bgWork = stopped,
            embedderLoadState = TextEmbedder.LoadState.LOADED,
            activeConfigLabel = "DeepSeek",
            cacheSaverEnabled = true,
            recentRows = emptyList(),
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 0,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ACTION_NEEDED, restricted.overallGrade)
        assertEquals(LogHealthGrade.ACTION_NEEDED, restricted.phoneSurvival.grade)

        val exemptWithStopped = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = stopped,
            embedderLoadState = TextEmbedder.LoadState.LOADED,
            activeConfigLabel = "DeepSeek",
            cacheSaverEnabled = true,
            recentRows = emptyList(),
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 0,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ATTENTION, exemptWithStopped.overallGrade)
        assertEquals(LogHealthGrade.ATTENTION, exemptWithStopped.phoneSurvival.grade)
    }

    @Test
    fun lowCacheOrSingleFailure_triggersAttention_andThreeFailuresTriggerAlertActionNeeded() {
        val lowCacheRow = LogListRow(
            id = 1,
            timestampMillis = now - 10_000,
            source = LogSource.CHAT,
            isSuccess = true,
            durationMillis = 2000L,
            cacheHitTokens = 30,
            cacheMissTokens = 70,
        )
        val lowCacheState = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(),
            embedderLoadState = TextEmbedder.LoadState.LOADED,
            activeConfigLabel = "DeepSeek",
            cacheSaverEnabled = true,
            recentRows = listOf(lowCacheRow),
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 1,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ATTENTION, lowCacheState.overallGrade)
        assertEquals(30, lowCacheState.aiService.chatCacheRatePercent24h)

        val threeFails = (1L..3L).map { idx ->
            LogListRow(id = idx, timestampMillis = now - idx * 1000, source = LogSource.CHAT, isSuccess = false)
        }
        val alertState = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(),
            embedderLoadState = TextEmbedder.LoadState.LOADED,
            activeConfigLabel = "DeepSeek",
            cacheSaverEnabled = true,
            recentRows = threeFails,
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 3,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ACTION_NEEDED, alertState.overallGrade)
        assertEquals(1, alertState.aiService.alerts.size)
    }

    @Test
    fun failedToInspectBgWork_degradesPhoneCardGracefully() {
        val state = buildLogHealth(
            isBatteryExempt = true,
            notificationsGranted = true,
            bgWork = BgWorkHealthSnapshot(failedToInspect = true),
            embedderLoadState = TextEmbedder.LoadState.LOADED,
            activeConfigLabel = "DeepSeek",
            cacheSaverEnabled = true,
            recentRows = emptyList(),
            detailEnabled = false,
            retentionCount = 200,
            currentStoredCount = 0,
            nowMillis = now,
        )
        assertEquals(LogHealthGrade.ATTENTION, state.phoneSurvival.grade)
        assertEquals(LogHealthGrade.ATTENTION, state.overallGrade)
    }
}
