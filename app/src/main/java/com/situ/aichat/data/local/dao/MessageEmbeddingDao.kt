package com.situ.aichat.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RoomWarnings
import com.situ.aichat.data.local.entity.MessageEntity

/** 向量检索 11 列轻投影（省略无关列，显式 equals/hashCode 适配 ByteArray）。 */
data class EmbeddedMessageRow(
    val messageUUID: String,
    val conversationUuid: String,
    val roleRaw: String,
    val content: String,
    val timestamp: Long,
    val imageRelativePath: String?,
    val mediaMemorySummary: String,
    val embedding: ByteArray,
    val isOfflineMode: Boolean,
    val offlineSessionId: String?,
    val messageKindRaw: String,
) {
    override fun equals(other: Any?): Boolean = this === other || (
        other is EmbeddedMessageRow && messageUUID == other.messageUUID && conversationUuid == other.conversationUuid &&
            roleRaw == other.roleRaw && content == other.content && timestamp == other.timestamp &&
            imageRelativePath == other.imageRelativePath && mediaMemorySummary == other.mediaMemorySummary &&
            embedding.contentEquals(other.embedding) && isOfflineMode == other.isOfflineMode &&
            offlineSessionId == other.offlineSessionId && messageKindRaw == other.messageKindRaw
        )

    override fun hashCode(): Int {
        var r = messageUUID.hashCode()
        r = 31 * r + conversationUuid.hashCode(); r = 31 * r + roleRaw.hashCode()
        r = 31 * r + content.hashCode(); r = 31 * r + timestamp.hashCode()
        r = 31 * r + (imageRelativePath?.hashCode() ?: 0); r = 31 * r + mediaMemorySummary.hashCode()
        r = 31 * r + embedding.contentHashCode(); r = 31 * r + isOfflineMode.hashCode()
        r = 31 * r + (offlineSessionId?.hashCode() ?: 0); r = 31 * r + messageKindRaw.hashCode()
        return r
    }
}

/** 覆盖索引结构指纹（仅扫 `index_messages_conversationUuid_timestamp`，零数据页/零 BLOB 读取）。 */
data class MessageTableFingerprint(val rowCount: Long, val maxRowId: Long, val sumRowId: Long)

/** 长聊向量底座专用同伴 DAO（性能优化卷二 §3.3，零 Schema 变更，对齐 [StoryArchiveVectorDao] 先例）。 */
@Dao
interface MessageEmbeddingDao {

    @Query(
        "SELECT messageUUID, conversationUuid, roleRaw, content, timestamp, imageRelativePath, mediaMemorySummary, " +
            "embedding, isOfflineMode, offlineSessionId, messageKindRaw FROM messages " +
            "WHERE conversationUuid = :conversationUuid AND embedding IS NOT NULL AND length(embedding) > 0 " +
            "AND roleRaw != 'system' AND content != '' AND messageKindRaw != 'system_hint' " +
            "ORDER BY timestamp DESC, messageUUID DESC LIMIT :limit",
    )
    suspend fun getEmbeddedPageFirst(conversationUuid: String, limit: Int): List<EmbeddedMessageRow>

    /** ⚠️ 必须保留前置 `AND timestamp <= :beforeTimestamp` 以命中复合索引范围查找（否则退化全会话 O(n²)）。 */
    @Query(
        "SELECT messageUUID, conversationUuid, roleRaw, content, timestamp, imageRelativePath, mediaMemorySummary, " +
            "embedding, isOfflineMode, offlineSessionId, messageKindRaw FROM messages " +
            "WHERE conversationUuid = :conversationUuid AND embedding IS NOT NULL AND length(embedding) > 0 " +
            "AND roleRaw != 'system' AND content != '' AND messageKindRaw != 'system_hint' " +
            "AND timestamp <= :beforeTimestamp AND (timestamp < :beforeTimestamp OR messageUUID < :beforeMessageUuid) " +
            "ORDER BY timestamp DESC, messageUUID DESC LIMIT :limit",
    )
    suspend fun getEmbeddedPageAfter(
        conversationUuid: String,
        beforeTimestamp: Long,
        beforeMessageUuid: String,
        limit: Int,
    ): List<EmbeddedMessageRow>

    @Query(
        "SELECT COUNT(*) AS rowCount, COALESCE(MAX(rowid), 0) AS maxRowId, COALESCE(SUM(rowid), 0) AS sumRowId " +
            "FROM messages WHERE conversationUuid IN (:conversationUuids)",
    )
    suspend fun tableFingerprint(conversationUuids: List<String>): MessageTableFingerprint

    @Query("SELECT rowid FROM messages WHERE messageUUID = :uuid LIMIT 1")
    suspend fun rowIdByUuid(uuid: String): Long?

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT m.messageUUID, m.conversationUuid, m.roleRaw, m.content, m.timestamp, m.isVoiceMessage, " +
            "m.isPartOfVoiceCall, m.audioRelativePath, m.audioDuration, m.imageRelativePath, " +
            "m.imageThumbnailRelativePath, m.mediaMemorySummary, m.isContentRevealed, m.isHeldForDelivery, " +
            "m.scheduledDeliveryDate, m.quotedMessageUUID, m.quotedContent, m.quotedSenderRole, m.emotionTag, " +
            "m.isPetMessage, m.isOfflineMode, m.offlineSessionId, m.messageKindRaw " +
            "FROM messages AS m INNER JOIN conversations AS c ON m.conversationUuid = c.uuid " +
            "WHERE c.characterUuid = :characterUuid AND m.content != '' AND m.roleRaw != 'system' " +
            "ORDER BY m.timestamp DESC LIMIT :limit",
    )
    suspend fun recentForCharacterSearchNoEmbedding(characterUuid: String, limit: Int): List<MessageEntity>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT m.messageUUID, m.conversationUuid, m.roleRaw, m.content, m.timestamp, m.isVoiceMessage, " +
            "m.isPartOfVoiceCall, m.audioRelativePath, m.audioDuration, m.imageRelativePath, " +
            "m.imageThumbnailRelativePath, m.mediaMemorySummary, m.isContentRevealed, m.isHeldForDelivery, " +
            "m.scheduledDeliveryDate, m.quotedMessageUUID, m.quotedContent, m.quotedSenderRole, m.emotionTag, " +
            "m.isPetMessage, m.isOfflineMode, m.offlineSessionId, m.messageKindRaw " +
            "FROM messages m JOIN conversations c ON m.conversationUuid = c.uuid " +
            "WHERE c.characterUuid = :characterUuid AND m.timestamp >= :start AND m.timestamp < :end " +
            "ORDER BY m.timestamp ASC LIMIT :limit",
    )
    suspend fun messagesForCharacterInRangeNoEmbedding(
        characterUuid: String,
        start: Long,
        end: Long,
        limit: Int,
    ): List<MessageEntity>
}
