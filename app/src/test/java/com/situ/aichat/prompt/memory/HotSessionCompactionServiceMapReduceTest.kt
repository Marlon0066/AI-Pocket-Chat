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
import com.situ.aichat.data.model.StructuredMemory
import com.situ.aichat.data.model.StructuredMemoryMetadata
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.prompt.growth.GrowthAnalysisCoordinator
import com.situ.aichat.prompt.growth.RelationshipAnalysisCoordinator
import com.situ.aichat.work.NotificationTemplateWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-4（热聊缓存冻结与闲时无损收口 §7 · E9/E14/E15）：
 * 95 轮超长热聊走两阶段 Map-Reduce：
 * - 阶段 1 分 4 块各提笔记（末块含窗口头 4 轮只读衔接）+ 逐块 `reconcileChunk` + 列级写草稿；
 * - 阶段 2 仅调 1 次 `digestAndReconcile(preCondensedConversationText=..., skipReconcile=true)`；
 * - 结构化记忆收到 `extraContextNotes` 且 `StructuredMemoryService` 产出锁定格式；
 * - 空响应/截断重试与校验失败均保草稿不推游标不清锚点；
 * - 游标已推进的残余锚点 0 LLM 自愈清空。
 */
class HotSessionCompactionServiceMapReduceTest {

    private val appContext = mockk<Context>(relaxed = true)
    private val conversationRepo = mockk<ConversationRepository>(relaxed = true)
    private val characterRepo = mockk<CharacterRepository>()
    private val messageRepo = mockk<MessageRepository>()
    private val settingsRepo = mockk<SettingsRepository>()
    private val apiConfigRepo = mockk<ApiConfigRepository>()
    private val userProfileDao = mockk<UserProfileDao>()
    private val memoryService = mockk<MemoryService>()
    private val digestCoordinator = mockk<MemoryDigestCoordinator>(relaxed = true)
    private val structuredCoordinator = mockk<StructuredMemoryCoordinator>()
    private val growthCoordinator = mockk<GrowthAnalysisCoordinator>(relaxed = true)
    private val relationshipCoordinator = mockk<RelationshipAnalysisCoordinator>(relaxed = true)
    private val contextLog = mockk<ContextLogService>()

    private lateinit var service: HotSessionCompactionService

    private val config = ApiConfigValues(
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
        growthAnalysisInterval = 0,
    )
    private val now = 50_000_000L
    private val windowCutoff = 100_000L

    private fun buildRounds(count: Int, startTs: Long = 1_000L, prefix: String = ""): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = startTs
        for (i in 1..count) {
            list += MessageEntity(messageUUID = "${prefix}u$i", conversationUuid = "conv1", roleRaw = "user", content = "${prefix}问$i", timestamp = ts)
            ts += 100L
            list += MessageEntity(messageUUID = "${prefix}a$i", conversationUuid = "conv1", roleRaw = "assistant", content = "${prefix}答$i", timestamp = ts)
            ts += 100L
        }
        return list
    }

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

        coEvery { characterRepo.get("char1") } returns CharacterEntity(
            uuid = "char1", name = "林晚", creationDate = 0L,
            structuredMemoryMetadataJSON = StructuredMemoryMetadata(roundsSinceLastExtraction = 20).encode(),
        )
        coEvery { settingsRepo.getAppSettings() } returns settings
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns config
        coEvery { userProfileDao.get() } returns UserProfileEntity(nickname = "阿远")
        coEvery { conversationRepo.getByCharacter("char1") } returns emptyList()
        coEvery { memoryService.shortTermWindowCutoffMillis("conv1", 30) } returns windowCutoff
    }

    @After
    fun tearDown() {
        unmockkObject(NotificationTemplateWorker.Companion)
    }

    @Test
    fun `95轮超长热聊走4块MapReduce_末块带窗口头4轮衔接_仅1次总合并并传extraContextNotes`() = runBlocking {
        val outside95 = buildRounds(95, startTs = 1_000L)
        val windowHead6 = buildRounds(6, startTs = windowCutoff, prefix = "win_")
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 30L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", null, windowCutoff, 500) } returns outside95
        coEvery { messageRepo.windowHeadOnlineMessages("conv1", windowCutoff, 40) } returns windowHead6

        val capturedPrompts = mutableListOf<List<ChatMessageDto>>()
        var chunkIndex = 0
        coEvery {
            contextLog.completion(LogSource.MEMORY_SUMMARY, "林晚", config, any(), temperature = 0.2, any(), any(), any(), any())
        } coAnswers {
            capturedPrompts += arg<List<ChatMessageDto>>(3)
            arg<((String?) -> Unit)?>(8)?.invoke("stop")
            chunkIndex++
            "[2026-12-01] 块${chunkIndex}事件笔记"
        }

        val mergedSlot = slot<String>()
        coEvery {
            digestCoordinator.digestAndReconcile(
                any(), "conv1", outside95, config, settings, "阿远",
                preCondensedConversationText = capture(mergedSlot),
                skipReconcile = true,
                abortWriteIf = any(),
            )
        } returns "合并后的长期记忆"
        coEvery { structuredCoordinator.extractAndPersist("char1", config, "阿远", any()) } returns false

        val outcome = service.compactConversation("conv1", nowMillis = now)

        assertEquals(CompactionOutcome.COMPLETED, outcome)
        assertEquals("95 轮应切 4 块并各提炼一次笔记", 4, capturedPrompts.size)
        // 验证锁定提示词不含 ≥3 格行首缩进（PITFALLS §1c）
        assertFalse(capturedPrompts[0][0].content.orEmpty().lines().any { it.startsWith("   ") })
        // 块 1 无前情衔接、无后续衔接；块 2..4 有前情衔接；仅末块（块 4）含窗口头前 4 轮后续衔接且不含第 5 轮
        assertFalse(capturedPrompts[0][1].content.orEmpty().contains("【前情衔接"))
        assertFalse(capturedPrompts[0][1].content.orEmpty().contains("【后续衔接"))
        assertTrue(capturedPrompts[1][1].content.orEmpty().contains("【前情衔接（只读背景，勿重复记录）】"))
        assertTrue(capturedPrompts[3][1].content.orEmpty().contains("【后续衔接（只读背景，勿重复记录）】"))
        assertTrue(capturedPrompts[3][1].content.orEmpty().contains("win_问4"))
        assertFalse("后续衔接绝不含第 5 轮", capturedPrompts[3][1].content.orEmpty().contains("win_问5"))

        // 逐块约定对账 4 次 + 逐块列级写草稿 4 次
        coVerify(exactly = 4) { digestCoordinator.reconcileChunk(any(), "conv1", any(), config, "阿远") }
        coVerify(exactly = 4) { conversationRepo.updateCompactionDraft("conv1", any(), any(), windowCutoff) }

        // 阶段 2 仅调 1 次总合并且 skipReconcile=true
        val expectedMerged = (1..4).joinToString("\n\n") { "[2026-12-01] 块${it}事件笔记" }
        assertEquals(expectedMerged, mergedSlot.captured)
        coVerify(exactly = 1) {
            digestCoordinator.digestAndReconcile(any(), "conv1", outside95, config, settings, "阿远", expectedMerged, true, any())
        }
        // 结构化记忆收到合并笔记弥补 200 条盲区
        coVerify(exactly = 1) { structuredCoordinator.extractAndPersist("char1", config, "阿远", expectedMerged) }
        coVerify(exactly = 1) { conversationRepo.clearWindowAnchorAndDraft("conv1") }
    }

    @Test
    fun `阶段1截断双败或阶段2校验失败_保留草稿与锚点并写失败冷却`() = runBlocking {
        val outside40 = buildRounds(40, startTs = 1_000L)
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 30L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", null, windowCutoff, 500) } returns outside40
        coEvery { messageRepo.windowHeadOnlineMessages("conv1", windowCutoff, 40) } returns emptyList()

        // 块 1 成功写草稿，块 2 连续 2 次 finish_reason=length 截断失败
        var callCount = 0
        coEvery {
            contextLog.completion(LogSource.MEMORY_SUMMARY, "林晚", config, any(), temperature = 0.2, any(), any(), any(), any())
        } coAnswers {
            callCount++
            if (callCount == 1) {
                arg<((String?) -> Unit)?>(8)?.invoke("stop")
                "块1成功草稿"
            } else {
                arg<((String?) -> Unit)?>(8)?.invoke("length")
                "半截输出"
            }
        }

        val outcome = service.compactConversation("conv1", nowMillis = now)

        assertEquals(CompactionOutcome.FAILED, outcome)
        assertEquals("块 1 跑 1 次 + 块 2 重试 1 次共 3 次", 3, callCount)
        coVerify(exactly = 1) { conversationRepo.updateCompactionDraft("conv1", "块1成功草稿", any(), windowCutoff) }
        coVerify(exactly = 0) { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { conversationRepo.clearWindowAnchorAndDraft(any()) }
        coVerify(exactly = 1) { conversationRepo.recordMemorySummaryResult("conv1", false, now) }
    }

    @Test
    fun `游标已推进的残余锚点_0次LLM调用自愈清空`() = runBlocking {
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastSummarizedMessageDate = windowCutoff - 1L,
            compactionDraftNotes = "遗留草稿", lastMessageDate = now - 30L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", windowCutoff - 1L, windowCutoff, 500) } returns emptyList()

        val outcome = service.compactConversation("conv1", nowMillis = now)

        assertEquals(CompactionOutcome.COMPLETED, outcome)
        coVerify(exactly = 1) { conversationRepo.clearWindowAnchorAndDraft("conv1") }
        coVerify(exactly = 0) { contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `StructuredMemoryService_extraContextNotes锁定格式与空串字节级不变`() = runBlocking {
        val logMock = mockk<ContextLogService>()
        val svc = StructuredMemoryService(logMock)
        val captured = mutableListOf<List<ChatMessageDto>>()
        coEvery { logMock.completion(LogSource.STRUCTURED_MEMORY, any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            captured += arg<List<ChatMessageDto>>(3)
            """{"inside_joke":"暗号"}"""
        }
        val msgs = listOf(MessageEntity(messageUUID = "m1", conversationUuid = "conv1", roleRaw = "user", content = "你好呀", timestamp = 1_000L))

        svc.extractMemory(msgs, StructuredMemory(), "林晚", config, "阿远", extraContextNotes = "")
        svc.extractMemory(msgs, StructuredMemory(), "林晚", config, "阿远", extraContextNotes = "[2026-12-01] 约定去海边")

        val plainUser = captured[0][1].content.orEmpty()
        assertTrue(plainUser.startsWith("以下是最近的对话记录，请提取关键的关系记忆碎片：\n\n"))

        val withNotesUser = captured[1][1].content.orEmpty()
        assertTrue(
            withNotesUser.startsWith(
                "以下是本场更早对话的要点笔记（供补充提取称呼、内部梗、喜好与重要事件）：\n\n" +
                    "[2026-12-01] 约定去海边\n\n" +
                    "以下是最近的对话记录，请提取关键的关系记忆碎片：\n\n",
            ),
        )
    }

    @Test
    fun `多会话其它会话按targetWindowCutoff限界_且全脱敏空块跳过LLM不报错`() = runBlocking {
        val otherConv = ConversationEntity(
            uuid = "conv-other", title = "旧会话", characterUuid = "char1", creationDate = 0L,
            lastSummarizedMessageDate = 500L,
        )
        coEvery { conversationRepo.getByCharacter("char1") } returns listOf(otherConv)
        // 36 轮全为不可总结的通话记录卡（formatMessages 输出为空串）+ 另一会话在 targetWindowCutoff 内无新增
        val strippedOnly = (1..36).map { i ->
            MessageEntity(
                messageUUID = "call$i", conversationUuid = "conv1", roleRaw = "user",
                content = "{}", timestamp = 1_000L + i * 100L,
                messageKindRaw = com.situ.aichat.data.model.MessageKind.CALL_RECORD_CARD.raw,
            )
        }
        coEvery { conversationRepo.get("conv1") } returns ConversationEntity(
            uuid = "conv1", title = "林晚", characterUuid = "char1", creationDate = 0L,
            pinnedWindowStartTs = 1_000L, lastMessageDate = now - 30L * 60 * 1000,
        )
        coEvery { messageRepo.summarizableRange("conv1", null, windowCutoff, 500) } returns strippedOnly
        coEvery { messageRepo.summarizableRange("conv-other", 500L, windowCutoff, 500) } returns emptyList()
        coEvery { messageRepo.windowHeadOnlineMessages("conv1", windowCutoff, 40) } returns emptyList()
        coEvery { digestCoordinator.digestAndReconcile(any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "保留旧记忆"
        coEvery { structuredCoordinator.extractAndPersist(any(), any(), any(), any()) } returns false

        val outcome = service.compactConversation("conv1", nowMillis = now)

        assertEquals(CompactionOutcome.COMPLETED, outcome)
        coVerify(exactly = 1) { messageRepo.summarizableRange("conv-other", 500L, windowCutoff, 500) }
        coVerify(exactly = 0) { contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }
}
