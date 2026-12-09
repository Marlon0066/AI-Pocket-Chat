package com.situ.aichat.ui.chat

import android.content.Context
import com.situ.aichat.content.ContentFilterRule
import com.situ.aichat.content.ContentFilterService
import com.situ.aichat.content.FilterMode
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.offline.OfflineMeetingService
import com.situ.aichat.prompt.ReplyParser
import com.situ.aichat.tts.TtsService
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/**
 * 性能卷一 · T2-2（E1, E6）：
 * 验证 [ChatReplyDeliverer.deliverAssistantReply] 中内容过滤与回复清洗不在调用方线程执行，
 * 且启用灾难性回溯正则时在 `< 500ms` 内原文落库不冻结线程。
 */
class ChatReplyDelivererOffMainTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var stickerRepo: StickerRepository
    private lateinit var deliverer: ChatReplyDeliverer

    private val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        stickerRepo = mockk(relaxed = true)
        val appContext = mockk<Context>(relaxed = true)
        coEvery { stickerRepo.getAllForPrompt() } returns emptyList()
        coEvery { conversationRepo.get("conv-1") } returns ConversationEntity(
            uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        )
        deliverer = ChatReplyDeliverer(
            appContext = appContext,
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = mockk<CharacterRepository>(relaxed = true),
            stickerRepo = stickerRepo,
            ttsService = mockk<TtsService>(relaxed = true),
            offlineMeetingService = mockk<OfflineMeetingService>(relaxed = true),
            calendarHandler = mockk<ChatCalendarActionHandler>(relaxed = true),
            errorFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            pendingAssistantSlot = MutableStateFlow(null),
            isViewVisible = MutableStateFlow(false),
        )
    }

    @Test
    fun `内容过滤与清洗不在调用方线程执行`() = runBlocking {
        val callerThread = Thread.currentThread()
        val filterThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val sanitizeThreads = Collections.synchronizedList(mutableListOf<Thread>())

        mockkObject(ContentFilterService)
        mockkObject(ReplyParser)
        try {
            every { ContentFilterService.applyFilters(any(), any()) } answers {
                filterThreads.add(Thread.currentThread())
                callOriginal()
            }
            every { ReplyParser.sanitizeAssistantResponse(any(), any(), any(), any()) } answers {
                sanitizeThreads.add(Thread.currentThread())
                callOriginal()
            }

            val result = deliverer.deliverAssistantReply(
                raw = "今天天气很好呀",
                character = character,
                settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1),
                dotsAppearMillis = 0L,
                immediate = false,
                voicePlan = null,
            )

            assertEquals(1, result.messages.size)
            assertEquals("今天天气很好呀", result.messages[0].content)
            assertTrue("applyFilters 应至少执行 1 次", filterThreads.isNotEmpty())
            assertTrue("applyFilters 不得在调用方线程执行：$filterThreads", filterThreads.none { it === callerThread })
            assertTrue("sanitizeAssistantResponse 应至少执行 1 次", sanitizeThreads.isNotEmpty())
            assertTrue("sanitizeAssistantResponse 不得在调用方线程执行：$sanitizeThreads", sanitizeThreads.none { it === callerThread })
        } finally {
            unmockkObject(ContentFilterService)
            unmockkObject(ReplyParser)
        }
    }

    @Test
    fun `启用灾难回溯正则时投递在 500ms 内原文落库不冻结`() = runBlocking {
        val evilRule = ContentFilterRule(
            id = "evil-backtrack",
            name = "灾难正则",
            pattern = "^(.*a){20}b$",
            isEnabled = true,
            isPreset = false,
            mode = FilterMode.REMOVE,
            replacement = "",
        )
        val rulesJson = ContentFilterService.encodeRules(listOf(evilRule))
        val evilInput = "a".repeat(30) + "!"
        val stored = mutableListOf<MessageEntity>()
        coEvery { messageRepo.upsert(capture(stored)) } just Runs

        val startMs = System.nanoTime() / 1_000_000L
        val result = deliverer.deliverAssistantReply(
            raw = evilInput,
            character = character,
            settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1, contentFilterRulesJSON = rulesJson),
            dotsAppearMillis = 0L,
            immediate = false,
            voicePlan = null,
        )
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs

        assertEquals(1, result.messages.size)
        assertEquals(evilInput, stored.single().content)
        assertTrue("灾难正则投递应在 500ms 内完成，实际=${elapsedMs}ms", elapsedMs < 500L)
    }
}
