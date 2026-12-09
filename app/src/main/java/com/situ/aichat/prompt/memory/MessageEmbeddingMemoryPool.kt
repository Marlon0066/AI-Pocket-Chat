package com.situ.aichat.prompt.memory

import android.content.ComponentCallbacks2
import androidx.room.InvalidationTracker
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.dao.EmbeddedMessageRow
import com.situ.aichat.data.local.dao.MessageEmbeddingDao
import com.situ.aichat.data.local.dao.MessageTableFingerprint
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.prompt.DirtyMessageDetector
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PooledMessageEmbedding(
    val messageUUID: String, val conversationUuid: String, val timestamp: Long,
    val roleRaw: String, val content: String, val mediaMemorySummary: String,
    val hasImageAttachment: Boolean, val isOfflineMode: Boolean, val offlineSessionId: String?,
    val messageKindRaw: String, val embedding: FloatArray, // 100% 无损 float32，绝不量化
)

internal data class WarmChatSearchSnapshot(val rows: List<MessageEntity>, val vectorsByUuid: Map<String, FloatArray>)

/**
 * 100% 无损 `float32` 聊天消息向量内存池（硬上限 2 角色 / 25,000 条 ≈ 50 MB）。
 * 双轨零幽灵协议：轨一覆盖索引指纹防级联删与合并通知；轨二后台惰性 `InvalidationTracker` + 1-bit 热写标志。
 */
@Singleton
class MessageEmbeddingMemoryPool internal constructor(
    private val appDatabase: AppDatabase?,
    private val messageEmbeddingDao: MessageEmbeddingDao?,
    private val conversationDao: ConversationDao?,
    private val maxCachedCharacters: Int,
    private val maxTotalEntries: Int,
) {
    @Inject
    constructor(appDatabase: AppDatabase, messageEmbeddingDao: MessageEmbeddingDao, conversationDao: ConversationDao) :
        this(appDatabase, messageEmbeddingDao, conversationDao, MAX_CACHED_CHARACTERS, MAX_TOTAL_ENTRIES)

    private class CharacterPoolEntry(
        val characterUuid: String, val conversationUuids: List<String>,
        val entriesByUuid: LinkedHashMap<String, PooledMessageEmbedding>,
        var expectedFingerprint: MessageTableFingerprint, var dirty: Boolean = false,
        var cachedVectorMap: Map<String, FloatArray>? = null,
    )

    private val stateLock = Any()
    private val loadMutex = Mutex()
    private val cache = LinkedHashMap<String, CharacterPoolEntry>(4, 0.75f, true)
    private var totalEntries = 0
    private var pendingHotInvalidation = false
    private val invalidationEpoch = AtomicLong(0L)
    private val observerRegistered = AtomicBoolean(false)
    internal val fullLoadCount = AtomicInteger(0)

    private val tableObserver = object : InvalidationTracker.Observer(arrayOf("messages")) {
        override fun onInvalidated(tables: Set<String>) = onMessagesTableInvalidated()
    }
    private fun ensureObserverRegistered() {
        val db = appDatabase ?: return
        if (observerRegistered.compareAndSet(false, true)) db.invalidationTracker.addObserver(tableObserver)
    }
    private fun onMessagesTableInvalidated() = synchronized(stateLock) {
        if (pendingHotInvalidation) { pendingHotInvalidation = false; return@synchronized }
        invalidationEpoch.incrementAndGet()
        cache.values.forEach { it.dirty = true }
    }

    internal suspend fun getOrLoad(characterUuid: String, conversationUuids: List<String>): List<PooledMessageEmbedding>? {
        val dao = messageEmbeddingDao ?: return null
        if (appDatabase == null || conversationUuids.isEmpty() || maxCachedCharacters <= 0 || maxTotalEntries <= 0) return null
        ensureObserverRegistered()
        return loadMutex.withLock {
            val candidate = synchronized(stateLock) {
                cache[characterUuid]?.takeIf { !it.dirty && it.conversationUuids == conversationUuids }?.let { it to it.expectedFingerprint }
            }
            if (candidate != null && readFingerprintChunked(dao, conversationUuids) == candidate.second) {
                synchronized(stateLock) {
                    val cur = cache[characterUuid]
                    if (cur === candidate.first && !cur.dirty) cur.entriesByUuid.values.toList() else null
                }?.let { return@withLock it }
            }
            val startEpoch = invalidationEpoch.get()
            val preFp = readFingerprintChunked(dao, conversationUuids)
            fullLoadCount.incrementAndGet()
            val loadedMap = LinkedHashMap<String, PooledMessageEmbedding>()
            for (convUuid in conversationUuids) {
                var exceeded = false
                forEachCursorPageWhile(convUuid, PAGE_SIZE) { page ->
                    for (row in page) {
                        val kind = MessageKind.fromRaw(row.messageKindRaw)
                        if (kind.isStructuredCard || kind == MessageKind.SYSTEM_HINT || DirtyMessageDetector.isDirty(row.content, kind)) continue
                        val vec = VectorMemoryService.deserializeEmbedding(row.embedding) ?: continue
                        loadedMap[row.messageUUID] = PooledMessageEmbedding(
                            row.messageUUID, row.conversationUuid, row.timestamp, row.roleRaw, row.content,
                            row.mediaMemorySummary, row.imageRelativePath != null, row.isOfflineMode,
                            row.offlineSessionId, row.messageKindRaw, vec,
                        )
                        if (loadedMap.size > maxTotalEntries) { exceeded = true; return@forEachCursorPageWhile false }
                    }
                    true
                }
                if (exceeded) { synchronized(stateLock) { removeEntryLocked(characterUuid) }; return@withLock null }
            }
            val postFp = readFingerprintChunked(dao, conversationUuids)
            synchronized(stateLock) {
                removeEntryLocked(characterUuid)
                if (invalidationEpoch.get() == startEpoch && postFp == preFp) {
                    pendingHotInvalidation = false
                    evictForNewEntryLocked(loadedMap.size)
                    cache[characterUuid] = CharacterPoolEntry(characterUuid, conversationUuids.toList(), loadedMap, postFp)
                    totalEntries += loadedMap.size
                }
            }
            loadedMap.values.toList()
        }
    }

    internal suspend fun forEachCursorPage(
        conversationUuid: String, pageSize: Int = PAGE_SIZE, onPage: (List<EmbeddedMessageRow>) -> Unit,
    ) = forEachCursorPageWhile(conversationUuid, pageSize) { onPage(it); true }

    private suspend fun forEachCursorPageWhile(
        conversationUuid: String, pageSize: Int = PAGE_SIZE, onPage: (List<EmbeddedMessageRow>) -> Boolean,
    ) {
        val dao = messageEmbeddingDao ?: return
        var page = dao.getEmbeddedPageFirst(conversationUuid, pageSize)
        while (page.isNotEmpty()) {
            if (!onPage(page) || page.size < pageSize) break
            val last = page.last()
            page = dao.getEmbeddedPageAfter(conversationUuid, last.timestamp, last.messageUUID, pageSize)
        }
    }

    internal suspend fun warmChatSearchSnapshot(
        characterUuid: String, dateRange: Pair<Long, Long>?, limit: Int,
    ): WarmChatSearchSnapshot? {
        val dao = messageEmbeddingDao ?: return null
        val convDao = conversationDao ?: return null
        if (appDatabase == null) return null
        val cached = synchronized(stateLock) {
            cache[characterUuid]?.takeIf { !it.dirty }?.let { Triple(it, it.conversationUuids, it.expectedFingerprint) }
        } ?: return null
        val liveConvUuids = convDao.getByCharacter(characterUuid).map { it.uuid }
        if (liveConvUuids != cached.second || readFingerprintChunked(dao, cached.second) != cached.third) {
            synchronized(stateLock) { if (cache[characterUuid] === cached.first) cached.first.dirty = true }
            return null
        }
        val rows = if (dateRange != null) dao.messagesForCharacterInRangeNoEmbedding(characterUuid, dateRange.first, dateRange.second, limit)
        else dao.recentForCharacterSearchNoEmbedding(characterUuid, limit)
        val vectorMap = synchronized(stateLock) {
            val cur = cache[characterUuid]
            if (cur !== cached.first || cur.dirty) return@synchronized null
            cur.cachedVectorMap ?: HashMap<String, FloatArray>(cur.entriesByUuid.size).also { map ->
                for ((uuid, pooled) in cur.entriesByUuid) map[uuid] = pooled.embedding
                cur.cachedVectorMap = map
            }
        } ?: return null
        return WarmChatSearchSnapshot(rows, vectorMap)
    }

    /** 仅碰纯内存 `stateLock`（绝不持 `loadMutex` 或嵌套事务），零死锁适配 `MessageRepository.upsert`。 */
    suspend fun runRepositoryUpsert(message: MessageEntity, doUpsert: suspend () -> Unit) {
        if (!tracksConversation(message.conversationUuid)) {
            val notifyOther = hasAnyCachedCharacter() && message.embedding == null
            if (notifyOther) notePendingHotWrite()
            try { doUpsert() } catch (t: Throwable) { if (notifyOther) invalidateAll(); throw t }
            if (!notifyOther && hasAnyCachedCharacter()) invalidateAll()
            return
        }
        if (message.embedding != null || containsMessage(message.messageUUID)) {
            invalidateAll(); try { doUpsert() } finally { invalidateAll() }; return
        }
        val preRowId = messageEmbeddingDao?.rowIdByUuid(message.messageUUID)
        notePendingHotWrite()
        try { doUpsert() } catch (t: Throwable) { invalidateAll(); throw t }
        if (preRowId == null) {
            val postRowId = messageEmbeddingDao?.rowIdByUuid(message.messageUUID)
            if (postRowId != null) noteKnownUnembeddedInsert(message.conversationUuid, postRowId) else invalidateAll()
        }
    }
    internal suspend fun runEmbeddingWrite(message: MessageEntity, vector: FloatArray, doWrite: suspend () -> Unit) {
        val dao = messageEmbeddingDao
        if (dao != null && dao.rowIdByUuid(message.messageUUID) == null) { doWrite(); return }
        val hadCache = hasAnyCachedCharacter()
        if (hadCache) notePendingHotWrite()
        try { doWrite() } catch (t: Throwable) { if (hadCache) invalidateAll(); throw t }
        if (dao != null && dao.rowIdByUuid(message.messageUUID) == null) { invalidateAll(); return }
        appendEntryInternal(message, vector, setPendingFlag = false)
    }
    fun appendEmbeddedMessage(message: MessageEntity, vector: FloatArray) = appendEntryInternal(message, vector, setPendingFlag = true)
    fun invalidateAll() = synchronized(stateLock) { invalidationEpoch.incrementAndGet(); pendingHotInvalidation = false; cache.clear(); totalEntries = 0 }

    fun onTrimMemory(level: Int) = when (trimActionForLevel(level)) {
        TrimAction.CLEAR_ALL -> invalidateAll()
        TrimAction.KEEP_ONE -> synchronized(stateLock) {
            val it = cache.entries.iterator()
            while (cache.size > 1 && it.hasNext()) {
                val removed = it.next().value; it.remove(); totalEntries -= removed.entriesByUuid.size
            }
        }
        TrimAction.NONE -> Unit
    }

    internal fun cachedCharacterCount(): Int = synchronized(stateLock) { cache.size }
    internal fun isCharacterCached(characterUuid: String): Boolean = synchronized(stateLock) { cache[characterUuid]?.dirty == false }

    private fun appendEntryInternal(message: MessageEntity, vector: FloatArray, setPendingFlag: Boolean) = synchronized(stateLock) {
        if (setPendingFlag && cache.isNotEmpty()) pendingHotInvalidation = true
        val entry = cache.values.firstOrNull { !it.dirty && message.conversationUuid in it.conversationUuids } ?: return@synchronized
        if (message.roleRaw == "system" || message.content.isEmpty()) return@synchronized
        val kind = MessageKind.fromRaw(message.messageKindRaw)
        if (kind.isStructuredCard || kind == MessageKind.SYSTEM_HINT || DirtyMessageDetector.isDirty(message.content, kind)) return@synchronized

        val pooled = PooledMessageEmbedding(
            message.messageUUID, message.conversationUuid, message.timestamp, message.roleRaw, message.content,
            message.mediaMemorySummary, message.imageRelativePath != null, message.isOfflineMode,
            message.offlineSessionId, message.messageKindRaw, vector.copyOf(),
        )
        if (message.messageUUID in entry.entriesByUuid) {
            entry.entriesByUuid[message.messageUUID] = pooled; entry.cachedVectorMap = null; return@synchronized
        }
        if (totalEntries + 1 > maxTotalEntries) {
            val it = cache.entries.iterator()
            while (totalEntries + 1 > maxTotalEntries && it.hasNext()) {
                val other = it.next().value
                if (other.characterUuid != entry.characterUuid) { it.remove(); totalEntries -= other.entriesByUuid.size }
            }
            if (totalEntries + 1 > maxTotalEntries) { removeEntryLocked(entry.characterUuid); return@synchronized }
        }
        entry.entriesByUuid[message.messageUUID] = pooled; totalEntries += 1; entry.cachedVectorMap = null
    }

    private fun tracksConversation(convUuid: String) = synchronized(stateLock) { cache.values.any { !it.dirty && convUuid in it.conversationUuids } }
    private fun containsMessage(uuid: String) = synchronized(stateLock) { cache.values.any { !it.dirty && uuid in it.entriesByUuid } }
    private fun hasAnyCachedCharacter() = synchronized(stateLock) { cache.isNotEmpty() }
    private fun notePendingHotWrite() = synchronized(stateLock) { if (cache.isNotEmpty()) pendingHotInvalidation = true }

    private fun noteKnownUnembeddedInsert(convUuid: String, rowId: Long) = synchronized(stateLock) {
        for (e in cache.values) if (!e.dirty && convUuid in e.conversationUuids) {
            val fp = e.expectedFingerprint
            e.expectedFingerprint = MessageTableFingerprint(fp.rowCount + 1L, maxOf(fp.maxRowId, rowId), fp.sumRowId + rowId)
        }
    }

    private fun removeEntryLocked(characterUuid: String) {
        cache.remove(characterUuid)?.let { totalEntries -= it.entriesByUuid.size }
        if (cache.isEmpty()) pendingHotInvalidation = false
    }
    private fun evictForNewEntryLocked(incomingSize: Int) {
        val it = cache.entries.iterator()
        while (it.hasNext() && (cache.size >= maxCachedCharacters || totalEntries + incomingSize > maxTotalEntries)) {
            val evicted = it.next().value; it.remove(); totalEntries -= evicted.entriesByUuid.size
        }
    }

    internal suspend fun readFingerprintChunked(dao: MessageEmbeddingDao, conversationUuids: List<String>): MessageTableFingerprint {
        if (conversationUuids.isEmpty()) return MessageTableFingerprint(0L, 0L, 0L)
        if (conversationUuids.size <= FINGERPRINT_IN_CHUNK_SIZE) return dao.tableFingerprint(conversationUuids)
        var rowCount = 0L; var maxRowId = 0L; var sumRowId = 0L
        for (chunk in conversationUuids.chunked(FINGERPRINT_IN_CHUNK_SIZE)) {
            val fp = dao.tableFingerprint(chunk)
            rowCount += fp.rowCount; if (fp.maxRowId > maxRowId) maxRowId = fp.maxRowId; sumRowId += fp.sumRowId
        }
        return MessageTableFingerprint(rowCount, maxRowId, sumRowId)
    }

    internal enum class TrimAction { NONE, KEEP_ONE, CLEAR_ALL }
    companion object {
        const val MAX_CACHED_CHARACTERS = 2
        const val MAX_TOTAL_ENTRIES = 25_000
        internal const val PAGE_SIZE = 500
        internal const val FINGERPRINT_IN_CHUNK_SIZE = 500
        fun noop() = MessageEmbeddingMemoryPool(null, null, null, 0, 0)
        internal fun cursorOnly(dao: MessageEmbeddingDao) = MessageEmbeddingMemoryPool(null, dao, null, 0, 0)
        @Suppress("DEPRECATION")
        internal fun trimActionForLevel(level: Int): TrimAction = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> TrimAction.CLEAR_ALL
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> TrimAction.KEEP_ONE
            else -> TrimAction.NONE
        }
    }
}
