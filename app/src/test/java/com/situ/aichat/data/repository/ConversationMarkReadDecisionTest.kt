package com.situ.aichat.data.repository

import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.entity.ConversationEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-3：`ConversationRepository.shouldWriteMarkRead` 纯函数 6 组合与 `markRead` 幂等短路自证（图纸 2026-12-02 §3.4 / §5 E10 / §7）。
 */
class ConversationMarkReadDecisionTest {

    private fun repoWith(dao: ConversationDao = mockk(relaxed = true)) = ConversationRepository(dao)

    @Test
    fun shouldWriteMarkRead_coversAllSixDecisionCombinations() {
        val repo = repoWith()
        // 1) cachedUnreadCount > 0 → 必写库
        assertTrue(repo.shouldWriteMarkRead(cachedUnreadCount = 2, lastReadDate = 2_000L, lastMessageDate = 1_000L))
        // 2) lastReadDate == null（从未标读）→ 必写库
        assertTrue(repo.shouldWriteMarkRead(cachedUnreadCount = 0, lastReadDate = null, lastMessageDate = null))
        // 3) lastMessageDate > lastReadDate（有晚于已读的新消息）→ 必写库
        assertTrue(repo.shouldWriteMarkRead(cachedUnreadCount = 0, lastReadDate = 1_000L, lastMessageDate = 1_001L))
        // 4) 已读完且无消息（lastMessageDate == null）→ 短路不写库
        assertFalse(repo.shouldWriteMarkRead(cachedUnreadCount = 0, lastReadDate = 1_000L, lastMessageDate = null))
        // 5) 已读完且末条消息等于已读时间（严格大于语义下未读 = 0）→ 短路不写库
        assertFalse(repo.shouldWriteMarkRead(cachedUnreadCount = 0, lastReadDate = 1_000L, lastMessageDate = 1_000L))
        // 6) 已读完且末条消息早于已读时间 → 短路不写库
        assertFalse(repo.shouldWriteMarkRead(cachedUnreadCount = 0, lastReadDate = 2_000L, lastMessageDate = 1_500L))
    }

    @Test
    fun markRead_shortCircuitsAlreadyReadConversation_andWritesWhenUnread() = runBlocking {
        val dao = mockk<ConversationDao>(relaxed = true)
        val repo = repoWith(dao)

        val alreadyRead = ConversationEntity(
            uuid = "conv-read",
            characterUuid = "char-1",
            title = "Luna",
            creationDate = 1_000L,
            cachedUnreadCount = 0,
            lastReadDate = 5_000L,
            lastMessageDate = 4_000L,
        )
        coEvery { dao.getByUuid("conv-read") } returns alreadyRead
        repo.markRead("conv-read")
        coVerify(exactly = 0) { dao.upsert(any()) }

        val unread = alreadyRead.copy(uuid = "conv-unread", cachedUnreadCount = 3)
        coEvery { dao.getByUuid("conv-unread") } returns unread
        repo.markRead("conv-unread")
        coVerify(exactly = 1) { dao.upsert(match { it.uuid == "conv-unread" && it.cachedUnreadCount == 0 && it.lastReadDate != null }) }
    }
}
