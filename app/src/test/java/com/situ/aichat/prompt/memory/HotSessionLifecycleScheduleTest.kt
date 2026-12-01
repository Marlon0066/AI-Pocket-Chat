package com.situ.aichat.prompt.memory

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.work.BackgroundScheduler
import com.situ.aichat.work.HotSessionCompactionWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import java.time.Duration

/**
 * T2-7（热聊缓存冻结与闲时无损收口 §7 · E13）：
 * 验证 `HotSessionCompactionCoordinator` 四层调度：
 * - `onAppBackground` 按 OpenRouter Claude 8min / DeepSeek 20min 排入 `UNIQUE_DELAYED`（`REPLACE`）；
 * - `onAppForeground` 立即同步取消 `UNIQUE_DELAYED`（防切微信误杀）并触发抢跑收口；
 * - `schedulePeriodicSweep` 注册 6 小时低频周期兜底（`KEEP`）。
 */
class HotSessionLifecycleScheduleTest {

    private val compactionService = mockk<HotSessionCompactionService>(relaxed = true)
    private val conversationRepo = mockk<ConversationRepository>()
    private val apiConfigRepo = mockk<ApiConfigRepository>()
    private val settingsRepo = mockk<SettingsRepository>()
    private val backgroundScheduler = mockk<BackgroundScheduler>(relaxed = true)
    private lateinit var coordinator: HotSessionCompactionCoordinator

    private val claudeConfig = ApiConfigValues(
        providerType = ApiProviderType.OPENROUTER,
        baseUrl = "https://openrouter.ai/api/v1",
        apiKey = "k",
        modelName = "anthropic/claude-sonnet-4",
    )
    private val deepSeekConfig = ApiConfigValues(
        providerType = ApiProviderType.DEEPSEEK,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "k",
        modelName = "deepseek-chat",
    )

    @Before
    fun setUp() {
        coordinator = HotSessionCompactionCoordinator(
            appScope = CoroutineScope(Dispatchers.Unconfined),
            compactionService = compactionService,
            conversationRepo = conversationRepo,
            apiConfigRepo = apiConfigRepo,
            settingsRepo = settingsRepo,
            backgroundScheduler = backgroundScheduler,
        )
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10)
    }

    @Test
    fun `onAppBackground按服务商TTL排入UNIQUE_DELAYED_Claude8分_DeepSeek20分`() {
        val pendingConv = ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = 10_000L,
        )
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(pendingConv)

        // OpenRouter Claude → 8 分钟
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns claudeConfig
        coordinator.onAppBackground()
        verify(exactly = 1) {
            backgroundScheduler.scheduleOneShot(
                uniqueName = HotSessionCompactionWorker.UNIQUE_DELAYED,
                workerClass = HotSessionCompactionWorker::class.java,
                initialDelay = Duration.ofMinutes(8),
                requireNetwork = true,
                existingPolicy = ExistingWorkPolicy.REPLACE,
                inputData = null,
            )
        }

        // DeepSeek → 20 分钟
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns deepSeekConfig
        coordinator.onAppBackground()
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
    fun `onAppForeground立即取消延迟任务并抢跑已达闲置阈值的遗留会话`() = runBlocking {
        val now = System.currentTimeMillis()
        val staleConv = ConversationEntity(
            uuid = "conv-stale", title = "林晚", characterUuid = "c1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 30L * 60 * 1000,
        )
        val freshConv = ConversationEntity(
            uuid = "conv-fresh", title = "夏晴子", characterUuid = "c2", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 2L * 60 * 1000,
        )
        coEvery { conversationRepo.conversationsWithPendingCompaction() } returns listOf(staleConv, freshConv)
        coEvery { apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) } returns deepSeekConfig
        coEvery { compactionService.compactConversation(any(), any(), any(), any(), any()) } returns CompactionOutcome.COMPLETED

        coordinator.onAppForeground()

        verify(exactly = 1) { backgroundScheduler.cancel(HotSessionCompactionWorker.UNIQUE_DELAYED) }
        coVerify(exactly = 1) { compactionService.compactConversation("conv-stale", any(), false, any(), any()) }
        coVerify(exactly = 0) { compactionService.compactConversation("conv-fresh", any(), any(), any(), any()) }
    }

    @Test
    fun `schedulePeriodicSweep注册6小时低频兜底`() {
        coordinator.schedulePeriodicSweep()
        verify(exactly = 1) {
            backgroundScheduler.schedulePeriodic(
                uniqueName = HotSessionCompactionWorker.UNIQUE_PERIODIC,
                workerClass = HotSessionCompactionWorker::class.java,
                repeatInterval = Duration.ofHours(6),
                requireNetwork = true,
                flexInterval = null,
                existingPolicy = ExistingPeriodicWorkPolicy.KEEP,
                inputData = null,
            )
        }
    }
}
