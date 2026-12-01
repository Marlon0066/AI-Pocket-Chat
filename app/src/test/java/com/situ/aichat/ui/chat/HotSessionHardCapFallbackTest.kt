package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.prompt.memory.CompactionOutcome
import com.situ.aichat.prompt.memory.CompactionPhase
import com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator
import com.situ.aichat.prompt.saver.HotSessionPolicy
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-6（热聊缓存冻结与闲时无损收口 §7 · E12）：
 * 验证触顶 80K tokens 或 1,200 条消息硬护栏时触发大跨步收口并重置锚点；
 * 断网 / 超时 / 失败时降级返回 `pinnedWindowStartTs = null`（按安全基准窗发出不卡死），且不清空库内原锚点。
 */
class HotSessionHardCapFallbackTest {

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
    private val settings = AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 5)
    private val pinnedConvo = ConversationEntity(
        uuid = "conv1", title = "林晚", characterUuid = "c1", creationDate = 0L,
        pinnedWindowStartTs = 1_000L,
    )

    private fun hugeHistory(): List<MessageEntity> =
        List(1_200) { i ->
            MessageEntity(
                messageUUID = "m$i",
                conversationUuid = "conv1",
                roleRaw = if (i % 2 == 0) "user" else "assistant",
                content = "消息$i",
                timestamp = 1_000L + i * 10L,
            )
        }

    private fun slimHistory(): List<MessageEntity> =
        List(10) { i ->
            MessageEntity(
                messageUUID = "s$i",
                conversationUuid = "conv1",
                roleRaw = if (i % 2 == 0) "user" else "assistant",
                content = "瘦身后$i",
                timestamp = 20_000L + i * 10L,
            )
        }

    @Test
    fun `触顶1200条且联网收口成功_重置基准锚点并返回瘦身历史`() = runBlocking {
        every { coordinator.currentPhase("conv1") } returns CompactionPhase.IDLE
        coEvery { conversationRepo.get("conv1") } returns pinnedConvo
        coEvery { messageRepo.recentSinceChronological("conv1", 1_000L, 1_200) } returns hugeHistory()
        coEvery { coordinator.forceCompactNowForHardCap("conv1", HotSessionPolicy.HARD_CAP_WAIT_TIMEOUT_MS) } returns CompactionOutcome.COMPLETED
        val refreshed = slimHistory()
        coEvery { messageRepo.recentChronological("conv1", 500) } returns refreshed

        val loaded = loader.loadForTurn(pinnedConvo, settings, chatConfig)

        assertTrue(loaded.hotSessionActive)
        assertTrue("硬护栏收口成功后必须标记 stateRefreshed 触发引擎重读最新记忆", loaded.stateRefreshed)
        assertEquals(refreshed, loaded.history)
        assertNotNull("收口成功后应重置为新基准窗口锚点", loaded.pinnedWindowStartTs)
        coVerify(exactly = 1) { conversationRepo.updatePinnedWindowStart("conv1", loaded.pinnedWindowStartTs!!) }
    }

    @Test
    fun `触顶时断网或12s超时_降级返回null锚点按安全基准窗发且保留原锚点`() = runBlocking {
        every { coordinator.currentPhase("conv1") } returns CompactionPhase.IDLE
        coEvery { conversationRepo.get("conv1") } returns pinnedConvo
        val overCap = hugeHistory()
        coEvery { messageRepo.recentSinceChronological("conv1", 1_000L, 1_200) } returns overCap
        coEvery { coordinator.forceCompactNowForHardCap("conv1", HotSessionPolicy.HARD_CAP_WAIT_TIMEOUT_MS) } returns null

        val loaded = loader.loadForTurn(pinnedConvo, settings, chatConfig)

        assertTrue(loaded.hotSessionActive)
        assertNull("超时降级返回 null 锚点让 PromptBuilderWindow 本轮按安全基准窗截断", loaded.pinnedWindowStartTs)
        assertEquals(overCap, loaded.history)
        coVerify(exactly = 0) { conversationRepo.clearWindowAnchorAndDraft(any()) }
        coVerify(exactly = 0) { conversationRepo.updatePinnedWindowStart(any(), any()) }
    }
}
