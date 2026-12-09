package com.situ.aichat.recovery

import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogTrace
import com.situ.aichat.meeting.FutureMeetingTool
import com.situ.aichat.promise.PromiseChatTool
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.currentCoroutineContext
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 未答恢复 / 通知直接回复（共用 [RecoveryReplyGenerator] 无头管线）的暗号标记补剥（2026-09-18 提示词册核对 A 条）。
 *
 * 复现链：本路 `PromptBuilder.buildMessages` 走暗号模式、非通话 → 守卫卡照注 `[future_meeting]{…}` 与 `[promise]{…}`
 * 两条规则；旧实现只走 parseMood / sanitize（ReplyParser 不认这两种标记）→ 模型照规则附的 JSON 原样落库、进列表预览。
 * 本测先钉「规则确实注入了」（复现前提），再钉「落库正文零暗号、正常聊天内容完整」。
 *
 * 手法同 `seam.RecoveryReplyOfflineTagsTest`：Robolectric 真资源装配提示词，协作者 MockK，LLM 出口桩成固定原文。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecoveryReplyMarkerStripTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val conversationRepo = mockk<ConversationRepository>(relaxed = true)
    private val messageRepo = mockk<MessageRepository>(relaxed = true)
    private val contextLog = mockk<ContextLogService>(relaxed = true)
    private val characterRepo = mockk<CharacterRepository>(relaxed = true)
    private val apiConfigRepo = mockk<ApiConfigRepository>(relaxed = true)
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val offlineMemoryRepo = mockk<OfflineMeetingMemoryRepository>(relaxed = true)
    private val hotSessionCoordinator = mockk<com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator>(relaxed = true)
    private val worldChatContextProvider = mockk<com.situ.aichat.world.link.WorldChatContextProvider>(relaxed = true)
    private lateinit var db: AppDatabase
    private lateinit var generator: RecoveryReplyGenerator
    private val sentMessages = slot<List<ChatMessageDto>>()

    /** 模型照规则在末尾附了约见面 + 约定两行暗号，外加一句宠物发言（值里带 `~` / `}` 以考验配平扫描）。 */
    private val rawReply =
        "好呀，那就周六下午一起去看展吧，我已经开始期待了！到时候我去楼下等你，别迟到哦。[PET:喵~]\n" +
            """[future_meeting]{"when_text":"周六下午","location":"美术馆","activity":"看展","invitation":"周六一起去看展吧~}","tension_hint":"","hidden_tension":""}""" + "\n" +
            """[promise]{"action":"record","content":"周六小雨和阿哲一起去看展","due":"","evidence":"那就周六下午一起去看展吧"}"""

    @Before
    fun setUp() {
        mockkStatic("androidx.room.RoomDatabaseKt")
        db = mockk()
        coEvery { db.withTransaction<Unit>(any()) } coAnswers { secondArg<suspend () -> Unit>().invoke() }
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        )
        coEvery { characterRepo.get("c1") } returns CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
        coEvery { messageRepo.recentChronological("conv-1", any()) } returns listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv-1", roleRaw = "user", content = "周六有空吗", timestamp = 1L),
        )
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns mockk<ApiConfigValues>(relaxed = true)
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()
        coEvery { offlineMemoryRepo.renderedForInjection(any(), any()) } returns ""
        coEvery { worldChatContextProvider.forTurn(any(), any(), any()) } returns null
        coEvery {
            contextLog.completion(
                source = any(), characterName = any(), config = any(), messages = capture(sentMessages),
                temperature = any(), maxTokens = any(), responseFormat = any(),
                segments = any(), onFinishReason = any(),
            )
        } returns rawReply
        generator = RecoveryReplyGenerator(
            context = context,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            offlineMeetingMemoryRepository = offlineMemoryRepo,
            apiConfigRepo = apiConfigRepo,
            settingsRepo = settingsRepo,
            userProfileDao = mockk(relaxed = true),
            messageRepo = messageRepo,
            vectorMemory = mockk(relaxed = true),
            memoryService = mockk(relaxed = true),
            scheduleDao = mockk(relaxed = true),
            calendarReader = mockk(relaxed = true),
            momentChatContextService = mockk(relaxed = true),
            stickerRepo = mockk(relaxed = true),
            economicStateService = mockk(relaxed = true),
            giftDao = mockk(relaxed = true),
            contextLog = contextLog,
            db = db,
            worldBookPromptService = mockk(relaxed = true),
            hotSessionCoordinator = hotSessionCoordinator,
            worldChatContextProvider = worldChatContextProvider,
        )
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    @Test
    fun 复现前提_本路提示词确实注入了约见面与约定两条暗号规则() = runBlocking {
        assertTrue(generator.generateAndPersist("conv-1"))
        val system = sentMessages.captured.filter { it.role == "system" }.joinToString("\n") { it.content.orEmpty() }
        assertTrue("本路应注入约见面暗号规则", system.contains(FutureMeetingTool.FALLBACK_MARKER_RULE))
        assertTrue("本路应注入约定暗号规则", system.contains(PromiseChatTool.FALLBACK_MARKER_RULE))
    }

    @Test
    fun 落库正文零暗号_正常聊天内容完整() = runBlocking {
        assertTrue(generator.generateAndPersist("conv-1"))
        val stored = mutableListOf<MessageEntity>()
        coVerify { messageRepo.upsert(capture(stored)) }
        val all = stored.joinToString("\n") { it.content }
        for (leak in listOf("[future_meeting]", "[promise]", "when_text", "\"action\"", "[PET:", "喵~")) {
            assertFalse("落库正文不许出现「$leak」：$all", all.contains(leak))
        }
        // 正向证据：角色真正说的话一个字没丢（防「整条被判脏丢掉」的假绿）。
        assertTrue("正常内容应完整保留：$all", all.contains("那就周六下午一起去看展吧"))
        assertTrue("正常内容应完整保留：$all", all.contains("别迟到哦"))
        // 列表预览同样不许带暗号。
        val preview = slot<String>()
        coVerify { conversationRepo.applyMaterialization("conv-1", capture(preview), any(), any()) }
        assertFalse("列表预览不许带暗号：${preview.captured}", preview.captured.contains("[promise]") || preview.captured.contains("[future_meeting]"))
    }

    @Test
    fun 未答恢复_含情绪标签仅剥离_不写旧心情且emotionTag为空() = runBlocking {
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns "[mood:😊|green|开心] 刚忙完，马上回来找你~\nmood:🥺|yellow|担心"
        assertTrue(generator.generateAndPersist("conv-1"))
        val stored = mutableListOf<MessageEntity>()
        coVerify { messageRepo.upsert(capture(stored)) }
        val all = stored.joinToString("\n") { it.content }
        assertFalse("正文不许留 [mood:：$all", all.contains("[mood:"))
        assertFalse("正文不许留裸 mood 行：$all", all.contains("mood:"))
        assertTrue("正常正文完整保留：$all", all.contains("刚忙完，马上回来找你~"))
        stored.forEach { assertNull(it.emotionTag) }
        coVerify(exactly = 0) { conversationRepo.recordMood(any(), any(), any(), any()) }
        coVerify(exactly = 0) { characterRepo.updateMood(any(), any(), any(), any()) }
        coVerify(exactly = 0) { characterRepo.appendMoodHistory(any(), any(), any()) }
    }

    // ── 时间感知四期·图纸三 T2-6（E14）：补回复自成一轮——completion 执行时上下文里有新 trace ──

    @Test
    fun 图纸三_补回复_completion在新一轮trace里跑_锚点为空() = runBlocking {
        val seen = mutableListOf<LogTrace?>()
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers { seen += currentCoroutineContext()[LogTrace]; rawReply }
        assertTrue(generator.generateAndPersist("conv-1"))
        assertTrue(generator.generateAndPersist("conv-1"))
        val first = seen[0]!!
        assertEquals("conv-1", first.conversationUuid)
        assertEquals("c1", first.characterUuid)
        assertNull("补回复没有用户消息锚点", first.anchorMessageUuid)
        assertNotEquals("每次补回复各自一轮", first.turnId, seen[1]!!.turnId)
    }

    @Test
    fun 热聊补回复_遇COMMITTING等待并重读最新记忆_超预算回退基准窗_结束必调notifyTurnFinished() = runBlocking {
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 2)
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns ApiConfigValues(
            providerType = com.situ.aichat.data.model.ApiProviderType.DEEPSEEK,
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "k",
            modelName = "deepseek-v4.1-flash",
        )
        io.mockk.every { hotSessionCoordinator.currentPhase("conv-1") } returns com.situ.aichat.prompt.memory.CompactionPhase.COMMITTING
        coEvery { hotSessionCoordinator.awaitCommittingIfNeeded("conv-1", any()) } returns com.situ.aichat.prompt.memory.CompactionOutcome.COMPLETED
        val beforeConvo = ConversationEntity(uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 100L)
        val afterConvo = beforeConvo.copy(pinnedWindowStartTs = null, lastSummarizedMessageDate = 500L)
        coEvery { conversationRepo.get("conv-1") } returnsMany listOf(beforeConvo, afterConvo)
        coEvery { characterRepo.get("c1") } returns CharacterEntity(
            uuid = "c1", name = "小雨", creationDate = 0L, memorySummary = "[2026-12-01] 刚落盘的最新长期记忆标记XYZ",
        )
        assertTrue(generator.generateAndPersist("conv-1"))
        coVerify(exactly = 1) { hotSessionCoordinator.awaitCommittingIfNeeded("conv-1", any()) }
        io.mockk.verify(exactly = 1) { hotSessionCoordinator.notifyUserTurnStarting("conv-1") }
        io.mockk.verify(exactly = 1) { hotSessionCoordinator.notifyTurnFinished("conv-1") }
        val system = sentMessages.captured.filter { it.role == "system" }.joinToString("\n") { it.content.orEmpty() }
        assertTrue("重读最新角色记忆必须进提示词", system.contains("刚落盘的最新长期记忆标记XYZ"))
    }

    @Test
    fun `T2_5_补回复透传worldContext与线下inSceneRecap_剥系统记录回声_小窗超预算回退基准窗`() = runBlocking {
        // 1) 入世角色 + 线下快捷回复 → 注入 worldContext 与匹配本场的 inSceneRecap，且剥 [系统记录：…]
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = true, currentOfflineSessionId = "s-off",
            inSceneRecapSessionKey = "s-off", inSceneRecapText = "场内早段提要哨兵_RECAP",
        )
        coEvery { worldChatContextProvider.forTurn(any(), any(), any()) } returns "【世界近况】今天在云泽镇碰到林雾。"
        coEvery {
            contextLog.completion(any(), any(), any(), capture(sentMessages), any(), any(), any(), any(), any())
        } returns "[对话]嗯嗯我们继续聊呀[系统记录：阿哲送出礼物 | 名称=奶茶 | 分量=小礼][/对话]"

        assertTrue(generator.generateAndPersist("conv-1"))
        val allSent = sentMessages.captured.joinToString("\n") { it.content.orEmpty() }
        assertTrue("补回复须透传 worldContext", allSent.contains("今天在云泽镇碰到林雾"))
        assertTrue("线下补回复须透传匹配本场的 inSceneRecap", allSent.contains("场内早段提要哨兵_RECAP"))
        val stored = mutableListOf<MessageEntity>()
        coVerify { messageRepo.upsert(capture(stored)) }
        assertFalse("落库正文不得残留 [系统记录：…]", stored.last().content.contains("[系统记录："))

        // 2) 小窗 16K + 锚定长历史超预算 → 回退基准窗裁掉早期轮
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10, shortTermMemoryLength = 1)
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns ApiConfigValues(
            providerType = com.situ.aichat.data.model.ApiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.example.com/v1", apiKey = "k", modelName = "custom-16k",
        )
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L, pinnedWindowStartTs = 100L,
        )
        val bigPinnedHistory = (1..5).flatMap { i ->
            listOf(
                MessageEntity(messageUUID = "hu$i", conversationUuid = "conv-1", roleRaw = "user", content = "超窗旧消息U$i-" + "汉".repeat(2_000), timestamp = i * 1_000L),
                MessageEntity(messageUUID = "ha$i", conversationUuid = "conv-1", roleRaw = "assistant", content = "回$i", timestamp = i * 1_000L + 500L),
            )
        }
        coEvery { messageRepo.recentSinceChronological("conv-1", 100L, any()) } returns bigPinnedHistory
        coEvery {
            contextLog.completion(any(), any(), any(), capture(sentMessages), any(), any(), any(), any(), any())
        } returns "收到啦"

        assertTrue(generator.generateAndPersist("conv-1"))
        val userSent = sentMessages.captured.filter { it.role == "user" }.joinToString("\n") { it.content.orEmpty() }
        assertFalse("小窗超预算回退基准窗应裁掉早期 U1", userSent.contains("超窗旧消息U1-"))
        assertTrue("最新轮 U5 必须保留", userSent.contains("超窗旧消息U5-"))
    }
}
