package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.diagnostics.CacheBreakKind
import kotlin.math.roundToInt

enum class LogMapCacheStatus { NONE, NORMAL_TAIL, ABNORMAL_BREAK }

data class LogMapPresentation(
    val partsTotal: Int,
    val displayTotalTokens: Int,
    val entryCount: Int,
    val isSimpleMode: Boolean,
    val cacheStatus: LogMapCacheStatus,
    val legendStyles: List<LogMiniStyle>,
    val showNote: Boolean,
)

fun isNormalCutKind(kind: CacheBreakKind): Boolean =
    kind == CacheBreakKind.TAIL || kind == CacheBreakKind.SAVED_BLOCK

fun hasMapEntries(map: LogContextMap?): Boolean =
    map != null && map.items.any { it is LogMapBlock || it is LogMapHistory }

fun buildMapPresentation(
    map: LogContextMap,
    miniMap: LogMiniMapModel,
    isTurn: Boolean,
): LogMapPresentation {
    val partsTotal = map.items.sumOf { item ->
        when (item) {
            is LogMapBlock -> item.tokens
            is LogMapHistory -> item.tokens
            else -> 0
        }
    }
    val displayTotalTokens = if (partsTotal > 0) partsTotal else map.totalTokens
    val entryCount = map.items.count { it is LogMapBlock || it is LogMapHistory }
    val cut = map.items.firstOrNull { it is LogMapCut } as? LogMapCut
    val cacheStatus = when {
        cut == null -> LogMapCacheStatus.NONE
        isNormalCutKind(cut.kind) -> LogMapCacheStatus.NORMAL_TAIL
        else -> LogMapCacheStatus.ABNORMAL_BREAK
    }
    val prefixBlocks = map.items.filterIsInstance<LogMapBlock>().filter { it.zone == LogMapZone.PREFIX }
    val isSimpleMode = map.items.none { it is LogMapCut } &&
        !map.segmentsPurged &&
        entryCount in 1..2 &&
        map.items.none { it is LogMapBlock && (it.variable || it.savedBlock || it.zone == LogMapZone.TAIL) } &&
        map.items.none { it is LogMapHistory && (it.markers.isNotEmpty() || it.moreMarkers > 0) } &&
        prefixBlocks.size <= 1 &&
        prefixBlocks.all { it.label == LogMapLabel.SYSTEM_PROMPT }
    val distinctStyles = miniMap.parts.map { it.style }.distinct()
    val legendStyles = if (isSimpleMode || distinctStyles.size < 2) emptyList() else distinctStyles
    val showNote = when (map.note) {
        CacheBreakKind.NO_DATA -> true
        CacheBreakKind.NO_PREVIOUS -> isTurn
        else -> false
    }
    return LogMapPresentation(
        partsTotal = partsTotal,
        displayTotalTokens = displayTotalTokens,
        entryCount = entryCount,
        isSimpleMode = isSimpleMode,
        cacheStatus = cacheStatus,
        legendStyles = legendStyles,
        showNote = showNote,
    )
}

fun formatMapPercent(tokens: Int, partsTotal: Int): String {
    if (partsTotal <= 0 || tokens <= 0) return "0%"
    val pct = ((tokens * 100.0) / partsTotal).roundToInt().coerceIn(0, 100)
    return if (pct == 0) "<1%" else "$pct%"
}

fun totalMarkerCount(history: LogMapHistory): Int =
    history.markers.size + history.moreMarkers
