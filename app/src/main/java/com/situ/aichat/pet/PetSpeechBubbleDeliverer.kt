package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.util.DateFormatters
import java.time.ZoneId
import java.util.UUID

/**
 * 聊天 `[PET:...]` 自然插话投递协同器：负责长度/空白校验、单日上限节流、单调时间戳落库与会话预览刷新。
 */
object PetSpeechBubbleDeliverer {

    /** 同一会话每天由 AI 回复 [PET:...] 触发的宠物插话上限（按 isPetMessage=1 当日总条数计）。 */
    const val SPEECH_DAILY_LIMIT: Int = 4

    private const val MAX_SPEECH_LENGTH: Int = 30

    suspend fun deliverIfEligible(
        speech: String,
        conversationUuid: String,
        messageRepo: MessageRepository,
        conversationRepo: ConversationRepository,
        lastAssistantTimestamp: Long,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): MessageEntity? {
        val trimmed = speech.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_SPEECH_LENGTH) return null
        val startOfDay = DateFormatters.startOfDayMillis(now, zone)
        if (messageRepo.countPetMessagesSince(conversationUuid, startOfDay) >= SPEECH_DAILY_LIMIT) {
            return null
        }
        val ts = maxOf(now, lastAssistantTimestamp + 1L)
        val entity = MessageEntity(
            messageUUID = UUID.randomUUID().toString(),
            conversationUuid = conversationUuid,
            roleRaw = "assistant",
            content = trimmed,
            timestamp = ts,
            isPetMessage = true,
        )
        messageRepo.upsert(entity)
        conversationRepo.recordLastMessage(conversationUuid, trimmed, "assistant", ts)
        return entity
    }
}
