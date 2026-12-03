package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.diagnostics.LlmFailureClassifier
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSearchHitRow
import com.situ.aichat.diagnostics.LogToolInfo
import com.situ.aichat.diagnostics.LogTrend
import kotlinx.serialization.json.Json
import java.time.ZoneId

/** 首页与详情共用最近日志查询条数上限（由退役的 ContextLogViewModel 迁入）。 */
const val RECENT_LIMIT: Int = 500

/** 自动异常提醒阈值（标准档·锁定）：单轮耗时 >= 15s 标为「等得久」。 */
const val SLOW_TURN_THRESHOLD_MILLIS: Long = 15_000L

/** 自动异常提醒阈值（标准档·锁定）：对话类缓存命中率 < 40% 标为「省流偏低」。 */
const val LOW_CACHE_THRESHOLD_PERCENT: Int = 40

/** 全局搜索摘录前后截取半径（锁定 28 字符）。 */
const val SEARCH_SNIPPET_RADIUS: Int = 28

private val FeedToolJson = Json { ignoreUnknownKeys = true }

/** 动态流异常标记（主高亮优先级：FAILED > SLOW > LOW_CACHE）。 */
enum class LogAttentionKind { FAILED, SLOW, LOW_CACHE }

/** 动态流 5 项筛选器。 */
enum class LogFeedFilter { ALL, ATTENTION, CHAT, BACKGROUND, CACHE_LOW }

/** 全局搜索命中区域（按检测优先级排序）。 */
enum class LogSearchMatchArea { RESPONSE, PROMPT, TOOL, ERROR, META }

data class LogFeedSubItem(
    val row: LogListRow,
    val failureKind: LlmFailureKind?,
)

data class LogFeedItem(
    val primaryRow: LogListRow,
    val ownerKey: String,
    val ownerName: String,
    val avatarPath: String?,
    val sceneGroup: LogSceneGroup,
    val cacheRatePercent: Int?,
    val failureKind: LlmFailureKind?,
    val attentionKinds: Set<LogAttentionKind>,
    val primaryAttention: LogAttentionKind?,
    val retryCount: Int,
    val attachedBackgrounds: List<LogFeedSubItem>,
    val failedKidCount: Int,
    val toolNames: List<String>,
    val hasDeepThinking: Boolean,
)

data class LogFeedDayGroup(
    val dayKey: String,
    val dayKind: LogDayKind,
    val items: List<LogFeedItem>,
)

data class LogFeedCharacterChip(
    val key: String,
    val name: String,
    val avatarPath: String?,
    val count: Int,
)

data class LogFeedState(
    val empty: Boolean = true,
    val totalCount: Int = 0,
    val attentionCount: Int = 0,
    val groups: List<LogFeedDayGroup> = emptyList(),
    val characterChips: List<LogFeedCharacterChip> = emptyList(),
)

data class LogSearchResultItem(
    val row: LogSearchHitRow,
    val ownerName: String,
    val matchArea: LogSearchMatchArea,
    val snippet: String,
    val matchStart: Int,
    val matchEnd: Int,
)

/**
 * 统一动态流纯装配（卷一 §3.4 锁定）：
 * 按 `turnId` 归并重试与后台子项 → 独立算 15s/40%/失败异常 → 构造角色筛选条 → 应用筛选与按天分组。
 */
fun buildLogFeed(
    rows: List<LogListRow>,
    characters: List<CharacterEntity>,
    filter: LogFeedFilter = LogFeedFilter.ALL,
    characterKey: String? = null,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): LogFeedState {
    if (rows.isEmpty()) return LogFeedState(empty = true)

    val allItems = mergeTurns(rows, characters)
        .sortedWith(
            compareByDescending<LogFeedItem> { it.primaryRow.timestampMillis }
                .thenByDescending { it.primaryRow.id },
        )

    val attentionCount = allItems.count { it.attentionKinds.isNotEmpty() || it.failedKidCount > 0 }
    val chips = buildCharacterChips(allItems)
    val filtered = allItems.filter { item ->
        matchesFilter(item, filter) && (characterKey == null || item.ownerKey == characterKey)
    }

    val groups = filtered
        .groupBy { LogTrend.dayKey(it.primaryRow.timestampMillis, zone) }
        .map { (dayKey, dayItems) ->
            val firstTs = dayItems.first().primaryRow.timestampMillis
            LogFeedDayGroup(
                dayKey = dayKey,
                dayKind = LogFormat.dayKind(firstTs, nowMillis, zone),
                items = dayItems,
            )
        }

    return LogFeedState(
        empty = filtered.isEmpty(),
        totalCount = allItems.size,
        attentionCount = attentionCount,
        groups = groups,
        characterChips = chips,
    )
}

private fun mergeTurns(rows: List<LogListRow>, characters: List<CharacterEntity>): List<LogFeedItem> {
    val result = mutableListOf<LogFeedItem>()
    val byTurn = LinkedHashMap<String, MutableList<LogListRow>>()

    for (row in rows) {
        val tid = row.turnId
        if (tid == null) {
            result += toFeedItem(row, retryCount = 0, backgrounds = emptyList(), characters = characters)
        } else {
            byTurn.getOrPut(tid) { mutableListOf() }.add(row)
        }
    }

    for (group in byTurn.values) {
        val sorted = group.sortedWith(compareBy<LogListRow> { it.timestampMillis }.thenBy { it.id })
        val mains = sorted.filter { it.source in MAIN_SOURCES }
        if (mains.isEmpty()) {
            // 极端遗孤：只有非主调用，退回各自独立卡片
            sorted.forEach { orphan ->
                result += toFeedItem(orphan, retryCount = 0, backgrounds = emptyList(), characters = characters)
            }
        } else {
            val primary = mains.last()
            val kids = sorted.filter { it.source !in MAIN_SOURCES }.map { kid ->
                LogFeedSubItem(
                    row = kid,
                    failureKind = LlmFailureClassifier.kindOfRow(kid.isSuccess, kid.failureKind, kid.errorMessage),
                )
            }
            result += toFeedItem(
                primary = primary,
                retryCount = (mains.size - 1).coerceAtLeast(0),
                backgrounds = kids,
                characters = characters,
            )
        }
    }
    return result
}

private fun toFeedItem(
    primary: LogListRow,
    retryCount: Int,
    backgrounds: List<LogFeedSubItem>,
    characters: List<CharacterEntity>,
): LogFeedItem {
    val ownerKey = ownerKeyOf(primary, characters)
    val ownerName = nameForKey(ownerKey, characters)
    val avatarPath = characters.firstOrNull { it.uuid == ownerKey }?.avatarPath
    val sceneGroup = LogSceneGroup.ofSource(primary.source)
    val cacheRate = LogFormat.cacheRate(primary.cacheHitTokens.toLong(), primary.cacheMissTokens.toLong())
    val failureKind = LlmFailureClassifier.kindOfRow(primary.isSuccess, primary.failureKind, primary.errorMessage)

    val attentions = LinkedHashSet<LogAttentionKind>()
    if (!primary.isSuccess) attentions += LogAttentionKind.FAILED
    if ((primary.durationMillis ?: 0L) >= SLOW_TURN_THRESHOLD_MILLIS) attentions += LogAttentionKind.SLOW
    if (
        primary.isSuccess &&
        primary.source in LogSceneGroup.CHAT_AND_VOICE.sources &&
        cacheRate != null &&
        cacheRate < LOW_CACHE_THRESHOLD_PERCENT
    ) {
        attentions += LogAttentionKind.LOW_CACHE
    }

    val primaryAttention = when {
        LogAttentionKind.FAILED in attentions -> LogAttentionKind.FAILED
        LogAttentionKind.SLOW in attentions -> LogAttentionKind.SLOW
        LogAttentionKind.LOW_CACHE in attentions -> LogAttentionKind.LOW_CACHE
        else -> null
    }

    val toolNames = LogToolInfo.decode(FeedToolJson, primary.toolInfoJson)
        ?.calls
        ?.map { it.name }
        ?.distinct()
        .orEmpty()

    return LogFeedItem(
        primaryRow = primary,
        ownerKey = ownerKey,
        ownerName = ownerName,
        avatarPath = avatarPath,
        sceneGroup = sceneGroup,
        cacheRatePercent = cacheRate,
        failureKind = failureKind,
        attentionKinds = attentions,
        primaryAttention = primaryAttention,
        retryCount = retryCount,
        attachedBackgrounds = backgrounds,
        failedKidCount = backgrounds.count { !it.row.isSuccess },
        toolNames = toolNames,
        hasDeepThinking = primary.reasoningTokens > 0,
    )
}

private fun matchesFilter(item: LogFeedItem, filter: LogFeedFilter): Boolean = when (filter) {
    LogFeedFilter.ALL -> true
    LogFeedFilter.ATTENTION -> item.attentionKinds.isNotEmpty() || item.failedKidCount > 0
    LogFeedFilter.CHAT -> item.primaryRow.source in LogSceneGroup.CHAT_AND_VOICE.sources
    LogFeedFilter.BACKGROUND ->
        item.primaryRow.source !in LogSceneGroup.CHAT_AND_VOICE.sources || item.attachedBackgrounds.isNotEmpty()
    LogFeedFilter.CACHE_LOW -> LogAttentionKind.LOW_CACHE in item.attentionKinds
}

private fun buildCharacterChips(items: List<LogFeedItem>): List<LogFeedCharacterChip> =
    items.filter { it.ownerKey != SYSTEM_KEY }
        .groupBy { it.ownerKey }
        .map { (key, list) ->
            val first = list.first()
            LogFeedCharacterChip(
                key = key,
                name = first.ownerName,
                avatarPath = first.avatarPath,
                count = list.size,
            )
        }

/**
 * 全局搜索结果轻量摘录生成（卷一 §3.4 锁定）：
 * 按 RESPONSE → PROMPT → TOOL → ERROR → META 顺序定位首个命中，
 * 前后各取最多 28 字符并保护 UTF-16 代理对不被劈断。
 */
fun buildSearchResultItem(row: LogSearchHitRow, query: String): LogSearchResultItem {
    val trimmedQuery = query.trim()
    val metaText = listOf(row.characterName, row.modelName).filter { it.isNotBlank() }.joinToString(" · ")
    val candidates = listOf(
        LogSearchMatchArea.RESPONSE to row.responseContent.orEmpty(),
        LogSearchMatchArea.PROMPT to row.fullContext,
        LogSearchMatchArea.TOOL to row.toolInfoJson,
        LogSearchMatchArea.ERROR to row.errorMessage.orEmpty(),
        LogSearchMatchArea.META to metaText,
    )

    if (trimmedQuery.isNotEmpty()) {
        for ((area, text) in candidates) {
            if (text.isEmpty()) continue
            val idx = text.indexOf(trimmedQuery, ignoreCase = true)
            if (idx >= 0) {
                val (snippet, start, end) = sliceSnippetSafe(text, idx, trimmedQuery.length)
                return LogSearchResultItem(
                    row = row,
                    ownerName = row.characterName,
                    matchArea = area,
                    snippet = snippet,
                    matchStart = start,
                    matchEnd = end,
                )
            }
        }
    }

    val fallback = row.responseContent?.takeIf { it.isNotBlank() } ?: metaText
    val safeEnd = safeEndIndex(fallback, (SEARCH_SNIPPET_RADIUS * 2).coerceAtMost(fallback.length))
    val snippet = if (safeEnd < fallback.length) fallback.substring(0, safeEnd) + "…" else fallback
    return LogSearchResultItem(
        row = row,
        ownerName = row.characterName,
        matchArea = LogSearchMatchArea.META,
        snippet = snippet,
        matchStart = 0,
        matchEnd = 0,
    )
}

private fun sliceSnippetSafe(text: String, matchIdx: Int, matchLen: Int): Triple<String, Int, Int> {
    val rawStart = (matchIdx - SEARCH_SNIPPET_RADIUS).coerceAtLeast(0)
    val rawEnd = (matchIdx + matchLen + SEARCH_SNIPPET_RADIUS).coerceAtMost(text.length)
    val start = safeStartIndex(text, rawStart)
    val end = safeEndIndex(text, rawEnd)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < text.length) "…" else ""
    val core = text.substring(start, end).replace('\n', ' ')
    val snippet = prefix + core + suffix
    val highlightStart = prefix.length + (matchIdx - start)
    val highlightEnd = (highlightStart + matchLen).coerceAtMost(snippet.length)
    return Triple(snippet, highlightStart, highlightEnd)
}

private fun safeStartIndex(text: String, index: Int): Int =
    if (index in 1 until text.length && Character.isLowSurrogate(text[index])) index - 1 else index

private fun safeEndIndex(text: String, index: Int): Int =
    if (index in 1 until text.length && Character.isLowSurrogate(text[index])) index + 1 else index
