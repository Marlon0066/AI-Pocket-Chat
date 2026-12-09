package com.situ.aichat.tooling.agent

import com.situ.aichat.chat.image.ImageDualSummaryParser
import com.situ.aichat.chat.image.ImageShortId
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.MomentDao
import com.situ.aichat.data.local.dao.OfflineMeetingMemoryDao
import com.situ.aichat.data.local.dao.OurDayDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.offline.OfflineContentParser
import com.situ.aichat.prompt.DirtyMessageDetector
import com.situ.aichat.prompt.memory.MessageEmbeddingMemoryPool
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.prompt.messageLlmSafeText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `search_past_chat` 本地 3 合 1 混合检索执行器（图纸 §2.1 / §3.3 / §9）：
 * - 严格按当前会话 `characterUuid` 隔离，绝不跨角色读取；
 * - 聊天候选与 ±4 条邻居强经命名参数 `messageLlmSafeText(msg, userName = ..., charName = ...)` 脱敏，
 *   对图片行自动附卷一永久短编号 `#img_<6位>` 供衔接 `view_image`；
 * - 本地 ONNX 嵌入不可用时无缝退化为纯关键词 + 日期硬过滤，绝不抛异常。
 */
@Singleton
class AgentChatSearchService @Inject constructor(
    private val messageDao: MessageDao,
    private val offlineMeetingMemoryDao: OfflineMeetingMemoryDao,
    private val momentDao: MomentDao,
    private val ourDayDao: OurDayDao,
    private val vectorMemoryService: VectorMemoryService,
    private val embeddingPool: MessageEmbeddingMemoryPool,
) {
    internal constructor(
        messageDao: MessageDao,
        offlineMeetingMemoryDao: OfflineMeetingMemoryDao,
        momentDao: MomentDao,
        ourDayDao: OurDayDao,
        vectorMemoryService: VectorMemoryService,
    ) : this(messageDao, offlineMeetingMemoryDao, momentDao, ourDayDao, vectorMemoryService, MessageEmbeddingMemoryPool.noop())
    private sealed interface Hit {
        val score: Double
        val timestamp: Long
        data class Chat(val message: MessageEntity, override val score: Double) : Hit {
            override val timestamp: Long get() = message.timestamp
        }
        data class TextRecord(val header: String, val body: String, override val score: Double, override val timestamp: Long) : Hit
    }

    internal suspend fun search(
        characterUuid: String,
        userName: String,
        characterName: String,
        args: SearchPastChatArgs,
        activeWindowUuids: Set<String> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateRange = AgentQueryTokenizer.parseDateRange(args.dateFrom, args.dateTo, zone)
        if (args.query.isBlank() && dateRange == null) return NO_MATCH_GUIDANCE
        val queryVec = if (args.query.isNotBlank()) runCatching { vectorMemoryService.generateEmbedding(args.query) }.getOrNull() else null
        val hits = ArrayList<Hit>()
        if (args.scope == AgentSearchScope.ALL || args.scope == AgentSearchScope.CHAT) {
            collectChatHits(characterUuid, userName, characterName, args.query, dateRange, queryVec, activeWindowUuids, hits)
        }
        if (args.scope == AgentSearchScope.ALL || args.scope == AgentSearchScope.MEETING) {
            collectMeetingHits(characterUuid, args.query, dateRange, queryVec, zone, hits)
        }
        if (args.scope == AgentSearchScope.ALL || args.scope == AgentSearchScope.MOMENTS) {
            collectMomentHits(characterUuid, userName, characterName, args.query, dateRange, zone, hits)
        }
        if (args.scope == AgentSearchScope.ALL || args.scope == AgentSearchScope.OUR_DAYS) {
            collectOurDayHits(characterUuid, args.query, args.dateFrom, args.dateTo, queryVec, zone, hits)
        }
        if (hits.isEmpty()) return NO_MATCH_GUIDANCE

        val topHits = hits.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.timestamp }).take(args.limit)
        val blocks = renderHits(topHits, userName, characterName, activeWindowUuids, zone)
        return if (blocks.isEmpty()) NO_MATCH_GUIDANCE else formatWithCap(blocks)
    }

    private suspend fun collectChatHits(
        characterUuid: String, userName: String, characterName: String,
        query: String, dateRange: Pair<Long, Long>?, queryVec: FloatArray?,
        activeWindowUuids: Set<String>, out: MutableList<Hit>,
    ) {
        val warm = if (queryVec != null) {
            embeddingPool.warmChatSearchSnapshot(characterUuid, dateRange, CHAT_SCAN_LIMIT)
        } else null
        if (warm != null) {
            for (m in warm.rows) {
                if (!isEligibleChatRow(m, activeWindowUuids)) continue
                val safe = renderSafeChatText(m, userName = userName, characterName = characterName) ?: continue
                val score = scoreCandidateWithVector(query, safe, queryVec, warm.vectorsByUuid[m.messageUUID]) ?: continue
                out.add(Hit.Chat(m, score))
            }
            return
        }
        val rows = if (dateRange != null) {
            messageDao.messagesForCharacterInRange(characterUuid, dateRange.first, dateRange.second, CHAT_SCAN_LIMIT)
        } else {
            messageDao.recentForCharacterAnalysis(characterUuid, CHAT_SCAN_LIMIT)
        }
        for (m in rows) {
            if (!isEligibleChatRow(m, activeWindowUuids)) continue
            val safe = renderSafeChatText(m, userName = userName, characterName = characterName) ?: continue
            val score = scoreCandidate(query, safe, queryVec, m.embedding) ?: continue
            out.add(Hit.Chat(m, score))
        }
    }

    private suspend fun collectMeetingHits(
        characterUuid: String, query: String, dateRange: Pair<Long, Long>?,
        queryVec: FloatArray?, zone: ZoneId, out: MutableList<Hit>,
    ) {
        for (row in offlineMeetingMemoryDao.byCharacter(characterUuid)) {
            if (dateRange != null && (row.startedAtMillis < dateRange.first || row.startedAtMillis >= dateRange.second)) continue
            val text = listOf(row.location, row.activity, row.summary).filter { it.isNotBlank() }.joinToString(" · ")
            if (text.isBlank()) continue
            val score = scoreCandidate(query, text, queryVec, row.embedding) ?: continue
            val timeLabel = if (row.startedAtMillis > 0L) formatDateTime(row.startedAtMillis, zone) else "历史回忆"
            out.add(Hit.TextRecord("[见面回忆 · $timeLabel]", text, score, row.startedAtMillis))
        }
    }

    private suspend fun collectMomentHits(
        characterUuid: String, userName: String, characterName: String,
        query: String, dateRange: Pair<Long, Long>?, zone: ZoneId, out: MutableList<Hit>,
    ) {
        val posts = momentDao.searchablePostsForCharacter(
            characterUuid, dateRange?.first ?: 0L, dateRange?.second ?: Long.MAX_VALUE, MOMENTS_SCAN_LIMIT,
        )
        for (post in posts) {
            if (post.isSoftDeleted || post.content.isBlank()) continue
            if (post.authorTypeRaw == "character" && post.characterUuid != characterUuid) continue
            val score = scoreCandidate(query, post.content, queryVec = null, embeddingBytes = null) ?: continue
            val author = if (post.authorTypeRaw == "user") userName else characterName
            out.add(Hit.TextRecord("[朋友圈 · ${formatDateTime(post.timestamp, zone)} · $author]", post.content.trim(), score, post.timestamp))
        }
    }

    private suspend fun collectOurDayHits(
        characterUuid: String, query: String, dateFrom: String?, dateTo: String?,
        queryVec: FloatArray?, zone: ZoneId, out: MutableList<Hit>,
    ) {
        val fromKey = AgentQueryTokenizer.parseIsoDate(dateFrom)?.toString() ?: "0000-01-01"
        val toKey = AgentQueryTokenizer.parseIsoDate(dateTo)?.toString() ?: "9999-12-31"
        for (row in ourDayDao.daysInRange(characterUuid, fromKey, toKey)) {
            if (row.deleted || row.hiddenFromMemory) continue
            val body = listOf(row.factLine, row.note).filter { it.isNotBlank() }.joinToString("；")
            if (body.isBlank()) continue
            val score = scoreCandidate(query, "${row.dayKey} $body", queryVec, row.embedding) ?: continue
            val ts = AgentQueryTokenizer.parseIsoDate(row.dayKey)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
                ?: row.updatedAtMillis
            out.add(Hit.TextRecord("[我们的日子 · ${row.dayKey}]", body, score, ts))
        }
    }

    private suspend fun renderHits(
        topHits: List<Hit>, userName: String, characterName: String,
        activeWindowUuids: Set<String>, zone: ZoneId,
    ): List<String> {
        val chatSnippets = ArrayList<MutableList<MessageEntity>>()
        val otherBlocks = ArrayList<String>()
        for (hit in topHits) {
            when (hit) {
                is Hit.Chat -> {
                    val before = messageDao.contextBefore(hit.message.conversationUuid, hit.message.timestamp, CONTEXT_NEIGHBOR_COUNT).asReversed()
                    val after = messageDao.contextAfter(hit.message.conversationUuid, hit.message.timestamp, CONTEXT_NEIGHBOR_COUNT)
                    val window = (before + hit.message + after).filter { isEligibleChatRow(it, activeWindowUuids) }
                    if (window.isEmpty()) continue
                    val ids = window.mapTo(HashSet()) { it.messageUUID }
                    val overlapping = chatSnippets.filter { list ->
                        list.first().conversationUuid == hit.message.conversationUuid && list.any { it.messageUUID in ids }
                    }
                    if (overlapping.isNotEmpty()) {
                        val merged = LinkedHashMap<String, MessageEntity>()
                        (overlapping.flatten() + window).sortedWith(compareBy<MessageEntity> { it.timestamp }.thenBy { it.messageUUID })
                            .forEach { merged[it.messageUUID] = it }
                        chatSnippets.removeAll(overlapping.toSet())
                        chatSnippets.add(merged.values.toMutableList())
                    } else {
                        chatSnippets.add(window.toMutableList())
                    }
                }
                is Hit.TextRecord -> otherBlocks.add("${hit.header}\n${hit.body}")
            }
        }
        val renderedChats = chatSnippets.mapNotNull { list ->
            val lines = list.mapNotNull { m ->
                val text = renderSafeChatText(m, userName = userName, characterName = characterName) ?: return@mapNotNull null
                val speaker = if (m.roleRaw == "user") userName else characterName
                val timeTag = if (m.isOfflineMode) "${formatDateTime(m.timestamp, zone)} · 线下见面" else formatDateTime(m.timestamp, zone)
                "[$timeTag] $speaker：$text"
            }
            if (lines.isEmpty()) null else "[聊天片段]\n" + lines.joinToString("\n")
        }
        return renderedChats + otherBlocks
    }

    private fun scoreCandidateWithVector(query: String, text: String, queryVec: FloatArray?, vector: FloatArray?): Double? {
        if (query.isBlank()) return 1.0
        val kw = AgentQueryTokenizer.keywordScore(query, text)
        val vecSim = if (queryVec != null && vector != null) VectorMemoryService.cosineSimilarity(queryVec, vector) else null
        val score = AgentQueryTokenizer.hybridScore(kw, vecSim)
        return if (AgentQueryTokenizer.passesThreshold(score, hasVector = vecSim != null)) score else null
    }

    private fun scoreCandidate(query: String, text: String, queryVec: FloatArray?, embeddingBytes: ByteArray?): Double? {
        if (query.isBlank()) return 1.0
        val kw = AgentQueryTokenizer.keywordScore(query, text)
        val vecSim = if (queryVec != null && embeddingBytes != null) {
            vectorMemoryService.deserializeEmbedding(embeddingBytes)?.let { vectorMemoryService.cosineSimilarity(queryVec, it) }
        } else null
        val score = AgentQueryTokenizer.hybridScore(kw, vecSim)
        return if (AgentQueryTokenizer.passesThreshold(score, hasVector = vecSim != null)) score else null
    }

    private fun isEligibleChatRow(m: MessageEntity, activeWindowUuids: Set<String>): Boolean {
        if (m.roleRaw == "system" || m.isHeldForDelivery || m.messageUUID in activeWindowUuids) return false
        val kind = MessageKind.fromRaw(m.messageKindRaw)
        return kind != MessageKind.SYSTEM_HINT && !DirtyMessageDetector.isDirty(m.content, kind)
    }

    private fun renderSafeChatText(msg: MessageEntity, userName: String, characterName: String): String? {
        val rawSafe = messageLlmSafeText(msg, userName = userName, charName = characterName) ?: return null
        val safe = (if (msg.isOfflineMode) OfflineContentParser.stripAllTags(rawSafe) else rawSafe).trim().ifEmpty { null } ?: return null
        if (!ImageDualSummaryParser.isImageMessageRow(msg)) return safe
        val shortId = ImageShortId.of(msg.messageUUID)
        return if (safe.contains(shortId)) safe else "$safe ($shortId)"
    }

    private fun formatWithCap(blocks: List<String>): String {
        val joined = blocks.joinToString("\n\n")
        if (joined.length <= MAX_SEARCH_OUTPUT_CHARS) return joined
        val suffix = "\n…（已截断，可缩小关键词或时间范围再查）"
        return joined.take((MAX_SEARCH_OUTPUT_CHARS - suffix.length).coerceAtLeast(0)).trimEnd() + suffix
    }

    private fun formatDateTime(millis: Long, zone: ZoneId): String =
        DATE_TIME_FMT.withZone(zone).format(Instant.ofEpochMilli(millis))

    companion object {
        const val CHAT_SCAN_LIMIT = 800
        const val MOMENTS_SCAN_LIMIT = 200
        const val CONTEXT_NEIGHBOR_COUNT = 4
        const val MAX_SEARCH_OUTPUT_CHARS = 3_500
        const val SEARCH_TIMEOUT_MS = 3_000L
        const val NO_MATCH_GUIDANCE =
            "未找到匹配记录。可尝试更换近义词或放宽时间范围再查一次；若仍无记录，请自然表示记不太清，绝不要编造细节。"

        private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
    }
}
