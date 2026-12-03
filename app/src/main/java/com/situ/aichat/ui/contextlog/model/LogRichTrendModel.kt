package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.LogDailyStatEntity
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogTrend
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** 对话省流率 4 档评级（70 / 40 / <40 / 未报）。 */
enum class LogCacheGrade { EXCELLENT, GOOD, LOW, UNREPORTED }

/** 升级趋势单日数据：供交互式堆叠柱图与平滑贝塞尔命中率曲线共用。 */
data class LogRichTrendDay(
    val dayKey: String,
    val dayOfMonth: Int,
    val calls: Int,
    val failures: Int,
    val totalTokens: Long,
    val hitTokens: Long,
    val chatHitRatePercent: Int?,
)

/** 4 大场景互斥占比条目（所有场景总 token > 0 时 `sharePercent` 之和严格等于 100）。 */
data class LogSceneShare(
    val group: LogSceneGroup,
    val calls: Int,
    val totalTokens: Long,
    val sharePercent: Int,
)

/** 活跃角色 Top5 条目（取自最近日志行的当期窗口）。 */
data class LogActiveCharacterStat(
    val key: String,
    val name: String,
    val avatarPath: String?,
    val calls: Int,
    val totalTokens: Long,
    val chatCalls: Int = 0,
    val backgroundCalls: Int = 0,
    val cacheRatePercent: Int? = null,
    val failures: Int = 0,
)

/** 各模型流畅度与缓存表现条目。 */
data class LogRichTrendModelStat(
    val modelName: String,
    val calls: Int,
    val failures: Int,
    val smoothnessPercent: Int?,
    val totalTokens: Long,
    val cacheRatePercent: Int?,
)

data class LogRichTrendState(
    val range: TrendRange = TrendRange.WEEK,
    val empty: Boolean = true,
    val totalCalls: Int = 0,
    val totalFailures: Int = 0,
    val totalTokens: Long = 0L,
    val savedTokens: Long = 0L,
    val chatCacheRatePercent: Int? = null,
    val cacheGrade: LogCacheGrade = LogCacheGrade.UNREPORTED,
    val smoothnessPercent: Int? = null,
    val callsDeltaPercent: Int? = null,
    val cacheRateDeltaPoints: Int? = null,
    val avgLatencyMillis: Long? = null,
    val latencySampleCount: Int = 0,
    val slowTurnCount: Int = 0,
    val days: List<LogRichTrendDay> = emptyList(),
    val defaultSelectedDayIndex: Int = -1,
    val sceneBreakdown: List<LogSceneShare> = emptyList(),
    val topCharacters: List<LogActiveCharacterStat> = emptyList(),
    val models: List<LogRichTrendModelStat> = emptyList(),
)

/**
 * 升级版趋势纯装配（卷一 §3.6 锁定）：
 * 全部用量/省流/场景/模型统计取自按天汇总表 `stats`（不受轮转截断）；
 * 耗时与 Top5 角色取自 `recentRows` 并标注样本数 `latencySampleCount`。绝不换算/显示金额。
 */
fun buildRichTrend(
    stats: List<LogDailyStatEntity>,
    recentRows: List<LogListRow>,
    characters: List<CharacterEntity>,
    range: TrendRange,
    todayKey: String,
    zone: ZoneId = ZoneId.systemDefault(),
): LogRichTrendState {
    val curFrom = LogTrend.daysBefore(todayKey, range.days - 1)
    val prevTo = LogTrend.daysBefore(curFrom, 1)
    val prevFrom = LogTrend.daysBefore(prevTo, range.days - 1)

    val curStats = stats.filter { it.dayKey in curFrom..todayKey }
    val prevStats = stats.filter { it.dayKey in prevFrom..prevTo }

    val allDays = LogTrend.perDay(curStats, curFrom, todayKey)
    val chatDays = LogTrend.perDay(curStats, curFrom, todayKey, LogSceneGroup.CHAT_AND_VOICE.sources)
    val days = allDays.indices.map { i ->
        val day = allDays[i]
        LogRichTrendDay(
            dayKey = day.key,
            dayOfMonth = LocalDate.parse(day.key).dayOfMonth,
            calls = day.calls,
            failures = day.failures,
            totalTokens = day.totalTokens,
            hitTokens = min(day.cacheHitTokens, day.totalTokens),
            chatHitRatePercent = chatDays[i].cacheRatePercent,
        )
    }

    val curCalls = curStats.sumOf { it.calls }
    val curFailures = curStats.sumOf { it.failures }
    val curTotalTokens = curStats.sumOf { it.promptTokens + it.completionTokens }
    val curSavedTokens = curStats.sumOf { it.cacheHitTokens }

    val curChatRate = weightedCacheRate(curStats.filter { it.source in LogSceneGroup.CHAT_AND_VOICE.sources })
    val prevCalls = prevStats.sumOf { it.calls }
    val prevChatRate = weightedCacheRate(prevStats.filter { it.source in LogSceneGroup.CHAT_AND_VOICE.sources })

    val callsDeltaPercent = if (prevCalls > 0) {
        ((curCalls - prevCalls) * 100.0 / prevCalls).roundToInt()
    } else {
        null
    }
    val cacheRateDeltaPoints = if (curChatRate != null && prevChatRate != null) {
        curChatRate - prevChatRate
    } else {
        null
    }

    val smoothnessPercent = if (curCalls == 0) {
        null
    } else {
        ((curCalls - curFailures) * 100.0 / curCalls).roundToInt()
    }

    val rowsInRange = recentRows.filter { LogTrend.dayKey(it.timestampMillis, zone) in curFrom..todayKey }
    val latencySamples = rowsInRange.mapNotNull { it.durationMillis }
    val avgLatencyMillis = if (latencySamples.isEmpty()) null else latencySamples.sum() / latencySamples.size
    val slowTurnCount = rowsInRange.count { (it.durationMillis ?: 0L) >= SLOW_TURN_THRESHOLD_MILLIS }

    val defaultSelectedDayIndex = days.indexOfLast { it.calls > 0 }.let { idx ->
        if (idx >= 0) idx else days.lastIndex
    }

    return LogRichTrendState(
        range = range,
        empty = curCalls == 0,
        totalCalls = curCalls,
        totalFailures = curFailures,
        totalTokens = curTotalTokens,
        savedTokens = curSavedTokens,
        chatCacheRatePercent = curChatRate,
        cacheGrade = cacheGradeOf(curChatRate),
        smoothnessPercent = smoothnessPercent,
        callsDeltaPercent = callsDeltaPercent,
        cacheRateDeltaPoints = cacheRateDeltaPoints,
        avgLatencyMillis = avgLatencyMillis,
        latencySampleCount = latencySamples.size,
        slowTurnCount = slowTurnCount,
        days = days,
        defaultSelectedDayIndex = defaultSelectedDayIndex,
        sceneBreakdown = buildSceneBreakdown(curStats),
        topCharacters = buildTopCharacters(rowsInRange, characters),
        models = buildModelStats(curStats),
    )
}

private fun weightedCacheRate(rows: List<LogDailyStatEntity>): Int? =
    LogFormat.cacheRate(
        hit = rows.sumOf { it.cacheHitTokens },
        miss = rows.sumOf { it.cacheMissTokens },
    )

private fun cacheGradeOf(rate: Int?): LogCacheGrade = when {
    rate == null -> LogCacheGrade.UNREPORTED
    rate >= 70 -> LogCacheGrade.EXCELLENT
    rate >= LOW_CACHE_THRESHOLD_PERCENT -> LogCacheGrade.GOOD
    else -> LogCacheGrade.LOW
}

/** 4 场景占比：按总 token 降序（并列按枚举序），最大余数法保总和严格等于 100%。 */
private fun buildSceneBreakdown(curStats: List<LogDailyStatEntity>): List<LogSceneShare> {
    val byGroup = curStats.groupBy { LogSceneGroup.ofSource(it.source) }
    val raw = LogSceneGroup.entries.map { group ->
        val groupRows = byGroup[group].orEmpty()
        Triple(
            group,
            groupRows.sumOf { it.calls },
            groupRows.sumOf { it.promptTokens + it.completionTokens },
        )
    }.sortedWith(compareByDescending<Triple<LogSceneGroup, Int, Long>> { it.third }.thenBy { it.first.ordinal })

    val grandTotal = raw.sumOf { it.third }
    if (grandTotal <= 0L) {
        return raw.map { (group, calls, tokens) -> LogSceneShare(group, calls, tokens, sharePercent = 0) }
    }

    val exactShares = raw.map { (_, _, tokens) -> tokens * 100.0 / grandTotal }
    val floors = exactShares.map { floor(it).toInt() }.toMutableList()
    var remainder = 100 - floors.sum()
    val orderByFraction = exactShares.indices
        .sortedWith(compareByDescending<Int> { exactShares[it] - floors[it] }.thenBy { it })
    var cursor = 0
    while (remainder > 0 && cursor < orderByFraction.size) {
        floors[orderByFraction[cursor]]++
        remainder--
        cursor++
    }

    return raw.indices.map { i ->
        val (group, calls, tokens) = raw[i]
        LogSceneShare(group = group, calls = calls, totalTokens = tokens, sharePercent = floors[i])
    }
}

private fun buildTopCharacters(
    rowsInRange: List<LogListRow>,
    characters: List<CharacterEntity>,
): List<LogActiveCharacterStat> =
    rowsInRange
        .groupBy { ownerKeyOf(it, characters) }
        .filterKeys { it != SYSTEM_KEY }
        .map { (key, list) ->
            val chatCalls = list.count { it.source in LogSceneGroup.CHAT_AND_VOICE.sources }
            val cached = list.filter { it.isSuccess && it.cacheHitTokens + it.cacheMissTokens > 0 }
            LogActiveCharacterStat(
                key = key,
                name = nameForKey(key, characters),
                avatarPath = characters.firstOrNull { it.uuid == key }?.avatarPath,
                calls = list.size,
                totalTokens = list.sumOf { it.promptTokens.toLong() + it.completionTokens.toLong() },
                chatCalls = chatCalls,
                backgroundCalls = list.size - chatCalls,
                cacheRatePercent = LogFormat.cacheRate(
                    hit = cached.sumOf { it.cacheHitTokens.toLong() },
                    miss = cached.sumOf { it.cacheMissTokens.toLong() },
                ),
                failures = list.count { !it.isSuccess },
            )
        }
        .sortedWith(
            compareByDescending<LogActiveCharacterStat> { it.calls }
                .thenByDescending { it.totalTokens }
                .thenBy { it.key },
        )
        .take(5)

private fun buildModelStats(curStats: List<LogDailyStatEntity>): List<LogRichTrendModelStat> =
    LogTrend.perModel(curStats).map { t ->
        LogRichTrendModelStat(
            modelName = t.key,
            calls = t.calls,
            failures = t.failures,
            smoothnessPercent = if (t.calls == 0) null else ((t.calls - t.failures) * 100.0 / t.calls).roundToInt(),
            totalTokens = t.totalTokens,
            cacheRatePercent = t.cacheRatePercent,
        )
    }
