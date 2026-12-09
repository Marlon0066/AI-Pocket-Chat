package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity

/**
 * 聊天进页首帧只读快照（卷一 §3.2）：仅用于进页 Frame 0 立即渲染标题、头像、壁纸路径、日程副标题与最新可见消息窗，
 * 绝不作为任何写库、LLM 提示词拼装、`markRead`、`onChatAppear` 或离线恢复的真理源；Room 首次发射立即覆盖。
 *
 * 纯轻量数据（零 Bitmap、零 embedding），LRU 最多缓存 [MAX_ENTRIES] 个近期会话，全读写同步锁保护。
 */
internal data class ChatEntrySnapshot(
    val conversation: ConversationEntity,
    val chatWallpaperPath: String?,
    val character: CharacterEntity?,
    val hasCharacter: Boolean = character != null,
    val headerName: String,
    val headerAvatarPath: String?,
    val visibleMessages: List<MessageEntity>?,
    val messagesLastMessageDate: Long?,
    val scheduleStatus: String?,
)

internal object ChatEntrySnapshotCache {

    internal const val MAX_ENTRIES = 6
    private const val MAX_MESSAGES = 50

    private val lock = Any()
    private fun <V> lruMap(): LinkedHashMap<String, V> = object : LinkedHashMap<String, V>(MAX_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean = size > MAX_ENTRIES
    }
    private val cache = lruMap<ChatEntrySnapshot>()
    private val pendingMessages = lruMap<Pair<List<MessageEntity>, Long?>>()

    /**
     * 点击聊天列表行时在导航前同步写入。
     * 若已有旧快照且角色一致，保留 `character`；仅当 `lastMessageDate` 完全一致时保留 `visibleMessages`，
     * 后台到达新消息致 `lastMessageDate` 变更时主动丢弃旧消息窗交 Room 实时加载，绝不展示过期消息。
     */
    fun seedFromListRow(row: ChatListViewModel.Row, scheduleStatus: String?) {
        val conv = row.conversation
        synchronized(lock) {
            val old = cache.get(conv.uuid)
            val keepChar = old?.character?.takeIf { it.uuid == conv.characterUuid }
            val keepMsgs = old?.visibleMessages?.takeIf {
                old.messagesLastMessageDate != null && old.messagesLastMessageDate == conv.lastMessageDate
            }
            cache.put(
                conv.uuid,
                ChatEntrySnapshot(
                    conversation = conv,
                    chatWallpaperPath = if (row.character != null) row.character.chatWallpaperPath else keepChar?.chatWallpaperPath,
                    character = keepChar,
                    hasCharacter = row.character != null || keepChar != null,
                    headerName = row.displayName,
                    headerAvatarPath = if (row.character != null) row.character.avatarPath else keepChar?.avatarPath,
                    visibleMessages = keepMsgs,
                    messagesLastMessageDate = if (keepMsgs != null) old.messagesLastMessageDate else null,
                    scheduleStatus = scheduleStatus,
                ),
            )
        }
    }

    /** `ChatViewModel` 收到 Room 合并头信息发射时更新纯数据快照（零 IO）。 */
    fun recordObservedHeader(conversation: ConversationEntity, character: CharacterEntity?) {
        synchronized(lock) {
            val old = cache.get(conversation.uuid)
            val pending = pendingMessages.remove(conversation.uuid)
            val headerName = character?.name?.takeIf { it.isNotBlank() } ?: conversation.title
            val headerAvatarPath = character?.avatarPath ?: if (character == null) old?.headerAvatarPath else null
            val chatWallpaperPath = character?.chatWallpaperPath ?: if (character == null) old?.chatWallpaperPath else null
            cache.put(
                conversation.uuid,
                ChatEntrySnapshot(
                    conversation = conversation,
                    chatWallpaperPath = chatWallpaperPath,
                    character = character,
                    hasCharacter = character != null,
                    headerName = headerName,
                    headerAvatarPath = headerAvatarPath,
                    visibleMessages = old?.visibleMessages ?: pending?.first,
                    messagesLastMessageDate = old?.messagesLastMessageDate ?: pending?.second,
                    scheduleStatus = old?.scheduleStatus,
                ),
            )
        }
    }

    /** `ChatViewModel` 收到 Room 可见消息窗发射时记录最新 50 条（已剥离 embedding）。 */
    fun recordObservedMessages(
        conversationUuid: String,
        messages: List<MessageEntity>,
        lastMessageDate: Long?,
    ) {
        synchronized(lock) {
            val old = cache.get(conversationUuid)
            val trimmed = if (messages.size <= MAX_MESSAGES) messages else messages.takeLast(MAX_MESSAGES)
            val effectiveLastDate = trimmed.lastOrNull()?.timestamp ?: lastMessageDate ?: old?.conversation?.lastMessageDate
            if (old == null) {
                pendingMessages.put(conversationUuid, trimmed to effectiveLastDate)
                return
            }
            cache.put(
                conversationUuid,
                old.copy(
                    visibleMessages = trimmed,
                    messagesLastMessageDate = effectiveLastDate,
                ),
            )
        }
    }

    fun peek(conversationUuid: String): ChatEntrySnapshot? = synchronized(lock) {
        cache.get(conversationUuid)
    }

    /** 删会话失效钩子。 */
    fun evictConversation(conversationUuid: String) {
        synchronized(lock) {
            cache.remove(conversationUuid)
            pendingMessages.remove(conversationUuid)
        }
    }

    /** 删角色或编辑角色保存成功后失效钩子。 */
    fun evictCharacter(characterUuid: String) {
        synchronized(lock) {
            val iter = cache.entries.iterator()
            while (iter.hasNext()) {
                val snap = iter.next().value
                if (snap.conversation.characterUuid == characterUuid || snap.character?.uuid == characterUuid) {
                    iter.remove()
                }
            }
            pendingMessages.clear()
        }
    }

    /** 删单条消息失效钩子：仅清空最多 6 条缓存的消息窗、保留头信息，零额外 SQL、绝不闪现已删消息。 */
    fun evictAllMessages() {
        synchronized(lock) {
            for (entry in cache.entries) {
                val snap = entry.value
                if (snap.visibleMessages != null) {
                    entry.setValue(snap.copy(visibleMessages = null, messagesLastMessageDate = null))
                }
            }
            pendingMessages.clear()
        }
    }

    /** 备份导入成功后全清失效钩子。 */
    fun evictAll() {
        synchronized(lock) {
            cache.clear()
            pendingMessages.clear()
        }
    }

    /** 系统内存压力收缩（与 `trimForMemoryLevel` 同口径：UI_HIDDEN 保留，BACKGROUND/RUNNING_LOW 减半，MODERATE/RUNNING_CRITICAL 全清）。 */
    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        synchronized(lock) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    cache.clear()
                    pendingMessages.clear()
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    val target = MAX_ENTRIES / 2
                    val iter = cache.entries.iterator()
                    while (cache.size > target && iter.hasNext()) {
                        iter.next()
                        iter.remove()
                    }
                    pendingMessages.clear()
                }
            }
        }
    }

    internal fun clearForTest() = evictAll()
}
