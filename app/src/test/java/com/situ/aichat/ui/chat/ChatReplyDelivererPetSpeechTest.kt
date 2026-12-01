package com.situ.aichat.ui.chat

import android.content.Context
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.offline.OfflineMeetingService
import com.situ.aichat.tts.TtsService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-1：`ChatReplyDeliverer` `[PET:...]` 自然插话管道行为测试（独立成类，原 `ChatReplyDelivererTest` 零改）。
 */
class ChatReplyDelivererPetSpeechTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var deliverer: ChatReplyDeliverer

    private val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)

    private fun convo(offline: Boolean = false, sessionId: String? = null) = ConversationEntity(
        uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L,
        isInOfflineMode = offline, currentOfflineSessionId = sessionId,
    )

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val stickerRepo = mockk<StickerRepository>(relaxed = true)
        val ttsService = mockk<TtsService>(relaxed = true)
        val offlineMeetingService = mockk<OfflineMeetingService>(relaxed = true)
        val calendarHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val appContext = mockk<Context>(relaxed = true)
        every { appContext.getString(any<Int>()) } returns "失败"
        coEvery { stickerRepo.getAllForPrompt() } returns emptyList()
        coEvery { conversationRepo.get("conv-1") } returns convo()
        coEvery { messageRepo.countPetMessagesSince(any(), any()) } returns 0

        deliverer = ChatReplyDeliverer(
            appContext = appContext,
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            stickerRepo = stickerRepo,
            ttsService = ttsService,
            offlineMeetingService = offlineMeetingService,
            calendarHandler = calendarHandler,
            errorFlow = MutableStateFlow(null),
            isDelivering = MutableStateFlow(false),
            pendingAssistantSlot = MutableStateFlow(null),
            isViewVisible = MutableStateFlow(false),
        )
    }

    @Test
    fun hasPet为真且正文含PET标记_角色正文剥干净并额外落一条宠物泡() = runBlocking {
        val inserted = mutableListOf<MessageEntity>()
        val settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1, petSystemEnabled = true)

        deliverer.deliverAssistantReply(
            raw = "今天天气真好呀 [PET:蹭蹭~]",
            character = character,
            settings = settings,
            dotsAppearMillis = 0L,
            immediate = false,
            voicePlan = null,
            hasPet = true,
        )

        coVerify { messageRepo.upsert(capture(inserted)) }
        assertEquals(2, inserted.size)
        val charMsg = inserted[0]
        val petMsg = inserted[1]
        assertFalse(charMsg.isPetMessage)
        assertEquals("今天天气真好呀", charMsg.content)
        assertFalse(charMsg.content.contains("[PET:"))
        assertTrue(petMsg.isPetMessage)
        assertEquals("蹭蹭~", petMsg.content)
        assertTrue(petMsg.timestamp > charMsg.timestamp)
    }

    @Test
    fun 无宠物或线下或immediate或系统关_只剥标记不落宠物泡() = runBlocking {
        val cases = listOf(
            Triple(false, false, true), // hasPet = false
            Triple(true, true, true),   // immediate = true
            Triple(true, false, false), // petSystemEnabled = false
        )
        for ((hasPet, immediate, petEnabled) in cases) {
            val inserted = mutableListOf<MessageEntity>()
            val settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1, petSystemEnabled = petEnabled)
            deliverer.deliverAssistantReply(
                raw = "给你带了奶茶 [PET:喵~]",
                character = character,
                settings = settings,
                dotsAppearMillis = 0L,
                immediate = immediate,
                voicePlan = null,
                hasPet = hasPet,
            )
            coVerify(atLeast = 1) { messageRepo.upsert(capture(inserted)) }
            assertTrue("不应落宠物泡 (hasPet=$hasPet immediate=$immediate petEnabled=$petEnabled)", inserted.none { it.isPetMessage })
            assertTrue("角色正文应已剥干净 [PET:]", inserted.all { !it.content.contains("[PET:") })
        }

        // 线下模式单独验
        coEvery { conversationRepo.get("conv-1") } returns convo(offline = true, sessionId = "sess-1")
        val offlineInserted = mutableListOf<MessageEntity>()
        deliverer.deliverAssistantReply(
            raw = "我们在公园散步 [PET:汪~]",
            character = character,
            settings = AppSettings(replySegmentMin = 1, replySegmentMax = 1, petSystemEnabled = true),
            dotsAppearMillis = 0L,
            immediate = false,
            voicePlan = null,
            hasPet = true,
        )
        coVerify(atLeast = 1) { messageRepo.upsert(capture(offlineInserted)) }
        val latestOffline = offlineInserted.last()
        assertFalse(latestOffline.isPetMessage)
        assertFalse(latestOffline.content.contains("[PET:"))
    }
}
