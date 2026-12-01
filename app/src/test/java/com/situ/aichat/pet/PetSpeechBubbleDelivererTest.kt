package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.util.DateFormatters
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

/**
 * T1-1：聊天 `[PET:...]` 宠物插话投递协同器单测。
 */
class PetSpeechBubbleDelivererTest {

    private lateinit var messageRepo: MessageRepository
    private lateinit var conversationRepo: ConversationRepository
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_764_576_000_000L

    @Before
    fun setUp() {
        messageRepo = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
    }

    @Test
    fun 正常宠物插话_落库isPetMessage且时间戳严格晚于角色末泡并刷新预览() = runBlocking {
        val startOfDay = DateFormatters.startOfDayMillis(now, zone)
        coEvery { messageRepo.countPetMessagesSince("conv-1", startOfDay) } returns 0
        val captured = slot<MessageEntity>()

        val result = PetSpeechBubbleDeliverer.deliverIfEligible(
            speech = " 喵~ 蹭蹭你 ",
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            lastAssistantTimestamp = now + 500L,
            now = now,
            zone = zone,
        )

        assertNotNull(result)
        coVerify(exactly = 1) { messageRepo.upsert(capture(captured)) }
        assertTrue(captured.captured.isPetMessage)
        assertEquals("assistant", captured.captured.roleRaw)
        assertEquals("喵~ 蹭蹭你", captured.captured.content)
        assertEquals(now + 501L, captured.captured.timestamp)
        coVerify(exactly = 1) {
            conversationRepo.recordLastMessage("conv-1", "喵~ 蹭蹭你", "assistant", now + 501L)
        }
    }

    @Test
    fun 空白或超30字_拒绝落库() = runBlocking {
        val blankRes = PetSpeechBubbleDeliverer.deliverIfEligible(
            speech = "   ",
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            lastAssistantTimestamp = now,
            now = now,
            zone = zone,
        )
        val tooLongRes = PetSpeechBubbleDeliverer.deliverIfEligible(
            speech = "喵".repeat(31),
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            lastAssistantTimestamp = now,
            now = now,
            zone = zone,
        )

        assertNull(blankRes)
        assertNull(tooLongRes)
        coVerify(exactly = 0) { messageRepo.upsert(any()) }
        coVerify(exactly = 0) { conversationRepo.recordLastMessage(any(), any(), any(), any()) }
    }

    @Test
    fun 当日已达4条上限_第5条静默截断() = runBlocking {
        val startOfDay = DateFormatters.startOfDayMillis(now, zone)
        coEvery { messageRepo.countPetMessagesSince("conv-1", startOfDay) } returns PetSpeechBubbleDeliverer.SPEECH_DAILY_LIMIT

        val result = PetSpeechBubbleDeliverer.deliverIfEligible(
            speech = "喵呜~",
            conversationUuid = "conv-1",
            messageRepo = messageRepo,
            conversationRepo = conversationRepo,
            lastAssistantTimestamp = now,
            now = now,
            zone = zone,
        )

        assertNull(result)
        coVerify(exactly = 0) { messageRepo.upsert(any()) }
        coVerify(exactly = 0) { conversationRepo.recordLastMessage(any(), any(), any(), any()) }
    }
}
