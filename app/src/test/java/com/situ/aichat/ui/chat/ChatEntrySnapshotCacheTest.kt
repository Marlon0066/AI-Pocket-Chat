package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import com.situ.aichat.data.local.dao.CharacterListItem
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-4（卷一 §3.2 / E7）：验证 [ChatEntrySnapshotCache] 的：
 * 1. `MAX_ENTRIES == 6` 的 LRU 上限；
 * 2. `seedFromListRow` 保留同角色最新头与未过期消息，遇 `lastMessageDate` 变化丢过期消息；
 * 3. 5 处失效钩子（`evictConversation` / `evictCharacter` / `evictAllMessages` / `evictAll` / `onTrimMemory`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatEntrySnapshotCacheTest {

    @Before
    fun setUp() = ChatEntrySnapshotCache.clearForTest()

    @After
    fun tearDown() = ChatEntrySnapshotCache.clearForTest()

    private fun makeRow(
        convUuid: String,
        charUuid: String,
        name: String = "林栀",
        lastMsgDate: Long? = 1_000L,
        avatarPath: String? = "/avatar/$charUuid.jpg",
        wallpaperPath: String? = "/wp/$charUuid.jpg",
    ) = ChatListViewModel.Row(
        conversation = ConversationEntity(
            uuid = convUuid,
            title = name,
            characterUuid = charUuid,
            creationDate = 100L,
            lastMessageDate = lastMsgDate,
        ),
        character = CharacterListItem(
            uuid = charUuid,
            name = name,
            avatarPath = avatarPath,
            personalityDescription = "",
            chatWallpaperPath = wallpaperPath,
        ),
    )

    private fun makeChar(uuid: String, name: String = "林栀") =
        CharacterEntity(uuid = uuid, name = name, creationDate = 100L, avatarPath = "/avatar/$uuid.jpg", chatWallpaperPath = "/wp/$uuid.jpg")

    private fun makeMsg(uuid: String, convUuid: String, ts: Long) =
        MessageEntity(messageUUID = uuid, conversationUuid = convUuid, roleRaw = "assistant", content = "hi $uuid", timestamp = ts)

    @Test
    fun seedFromListRow_keepsFreshMessages_andDropsStaleMessagesOnLastDateChange() {
        val convUuid = "conv-1"
        val charUuid = "char-1"
        val row1 = makeRow(convUuid, charUuid, lastMsgDate = 1_000L)
        ChatEntrySnapshotCache.seedFromListRow(row1, scheduleStatus = "在看书")
        ChatEntrySnapshotCache.recordObservedHeader(row1.conversation, makeChar(charUuid))
        ChatEntrySnapshotCache.recordObservedMessages(convUuid, listOf(makeMsg("m1", convUuid, 1_000L)), lastMessageDate = 1_000L)

        // 同 lastMessageDate 再次点击进入：保留 character 与未过期消息窗
        ChatEntrySnapshotCache.seedFromListRow(row1, scheduleStatus = "在喝茶")
        val kept = ChatEntrySnapshotCache.peek(convUuid)!!
        assertEquals("在喝茶", kept.scheduleStatus)
        assertNotNull(kept.character)
        assertEquals(1, kept.visibleMessages?.size)

        // 后台到达新消息致 lastMessageDate 变化：保留最新头与 character，但必须丢弃过期消息窗
        val row2 = makeRow(convUuid, charUuid, lastMsgDate = 2_000L)
        ChatEntrySnapshotCache.seedFromListRow(row2, scheduleStatus = "散步中")
        val updated = ChatEntrySnapshotCache.peek(convUuid)!!
        assertEquals("散步中", updated.scheduleStatus)
        assertNotNull(updated.character)
        assertNull("lastMessageDate 变更后必须丢弃过期消息窗", updated.visibleMessages)
    }

    @Test
    fun lruCapIsSixAndEvictsOldestEntry() {
        assertEquals(6, ChatEntrySnapshotCache.MAX_ENTRIES)
        for (i in 1..7) {
            ChatEntrySnapshotCache.seedFromListRow(makeRow("c-$i", "ch-$i"), null)
        }
        assertNull("超过 6 槽后最旧条目 c-1 须被逐出", ChatEntrySnapshotCache.peek("c-1"))
        for (i in 2..7) {
            assertNotNull("条目 c-$i 须保留在缓存内", ChatEntrySnapshotCache.peek("c-$i"))
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun allFiveEvictionHooksAndMemoryTrimWorkWithoutResidue() {
        ChatEntrySnapshotCache.seedFromListRow(makeRow("c1", "ch1", lastMsgDate = 100L), "状态1")
        ChatEntrySnapshotCache.recordObservedMessages("c1", listOf(makeMsg("m1", "c1", 100L)), 100L)
        ChatEntrySnapshotCache.seedFromListRow(makeRow("c2", "ch2", lastMsgDate = 200L), "状态2")
        ChatEntrySnapshotCache.recordObservedMessages("c2", listOf(makeMsg("m2", "c2", 200L)), 200L)

        // 1) evictAllMessages 仅清消息，保留头信息
        ChatEntrySnapshotCache.evictAllMessages()
        assertNotNull(ChatEntrySnapshotCache.peek("c1"))
        assertNull(ChatEntrySnapshotCache.peek("c1")!!.visibleMessages)
        assertNull(ChatEntrySnapshotCache.peek("c2")!!.visibleMessages)

        // 2) evictConversation
        ChatEntrySnapshotCache.evictConversation("c1")
        assertNull(ChatEntrySnapshotCache.peek("c1"))
        assertNotNull(ChatEntrySnapshotCache.peek("c2"))

        // 3) evictCharacter
        ChatEntrySnapshotCache.evictCharacter("ch2")
        assertNull(ChatEntrySnapshotCache.peek("c2"))

        // 4) evictAll
        ChatEntrySnapshotCache.seedFromListRow(makeRow("c3", "ch3"), null)
        ChatEntrySnapshotCache.evictAll()
        assertNull(ChatEntrySnapshotCache.peek("c3"))

        // 5) onTrimMemory: UI_HIDDEN 保留，MODERATE & RUNNING_CRITICAL 全清
        ChatEntrySnapshotCache.seedFromListRow(makeRow("c4", "ch4"), null)
        ChatEntrySnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertNotNull("UI_HIDDEN 须保留首帧快照", ChatEntrySnapshotCache.peek("c4"))

        ChatEntrySnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        assertNull("MODERATE 须清空首帧快照", ChatEntrySnapshotCache.peek("c4"))

        ChatEntrySnapshotCache.seedFromListRow(makeRow("c5", "ch5"), null)
        ChatEntrySnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertNull("RUNNING_CRITICAL 须清空首帧快照", ChatEntrySnapshotCache.peek("c5"))
    }

    @Test
    fun recordObservedMessages_prefersLatestMessageTimestampOverStaleConversationDate() {
        val convUuid = "conv-race"
        val charUuid = "char-race"
        val row1 = makeRow(convUuid, charUuid, lastMsgDate = 1_000L)
        ChatEntrySnapshotCache.seedFromListRow(row1, scheduleStatus = null)
        ChatEntrySnapshotCache.recordObservedHeader(row1.conversation, makeChar(charUuid))

        // 模拟发消息后 messagesSnapshot 先于 conversation StateFlow 发射（conversation.lastMessageDate 仍为旧值 1000L）
        val newMsg = makeMsg("m2", convUuid, ts = 2_000L)
        ChatEntrySnapshotCache.recordObservedMessages(convUuid, listOf(newMsg), lastMessageDate = 1_000L)

        // 随后 conversation 更新为 2000L，退回列表再点进聊天时须精确命中消息窗而不白丢缓存
        val row2 = makeRow(convUuid, charUuid, lastMsgDate = 2_000L)
        ChatEntrySnapshotCache.seedFromListRow(row2, scheduleStatus = null)
        val reentered = ChatEntrySnapshotCache.peek(convUuid)!!
        assertEquals(listOf(newMsg), reentered.visibleMessages)
        assertEquals(2_000L, reentered.messagesLastMessageDate)
    }

    @Test
    fun coldEntry_messagesBeforeHeader_mergeCleanly_andRemovedWallpaperIsNotResurrected() {
        val convUuid = "conv-cold-order"
        val charUuid = "char-cold-order"
        val msg = makeMsg("m1", convUuid, ts = 3_000L)
        ChatEntrySnapshotCache.recordObservedMessages(convUuid, listOf(msg), lastMessageDate = null)
        ChatEntrySnapshotCache.recordObservedHeader(
            makeRow(convUuid, charUuid, lastMsgDate = 3_000L).conversation,
            makeChar(charUuid),
        )
        val merged = ChatEntrySnapshotCache.peek(convUuid)!!
        assertEquals(listOf(msg), merged.visibleMessages)
        assertEquals(3_000L, merged.messagesLastMessageDate)

        // 列表行角色已移除壁纸与头像时，seedFromListRow 绝不复活旧快照里的壁纸/头像
        val clearedRow = makeRow(convUuid, charUuid, lastMsgDate = 3_000L, avatarPath = null, wallpaperPath = null)
        ChatEntrySnapshotCache.seedFromListRow(clearedRow, scheduleStatus = null)
        val afterClear = ChatEntrySnapshotCache.peek(convUuid)!!
        assertNull(afterClear.chatWallpaperPath)
        assertNull(afterClear.headerAvatarPath)
        assertEquals(true, afterClear.hasCharacter)
    }
}
