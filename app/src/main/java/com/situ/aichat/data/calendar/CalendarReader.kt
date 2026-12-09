package com.situ.aichat.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.situ.aichat.util.DateFormatters
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 设备日历只读访问（P5.3a / P5.3b）。对齐 iOS `EventKitService`「近期事件」读取 + `[#E1]` 编号格式化
 * （fetchUpcomingEvents = 此刻 → 后天 0 点 = 今天剩余 + 明天全天；formatEventsForPromptWithRefs）。
 *
 * 安卓无独立「提醒事项」系统 → 本期只做日历**事件**（reminders 平台缺口延后）。仅在已授权 READ_CALENDAR 时读取；
 * 行格式化 [formatEventsBlock] 抽成 internal 纯函数便于单测。
 *
 * P5.3b：同时返回 `#E{n}` → 事件 `_ID` 的[编号映射表][UpcomingEvents.eventRefMap]，供写入闭环把 AI 引用的 `#E1`
 * 解析回真实事件 id（对齐 iOS `formatEventsForPromptWithRefs` 的 refMap + ChatViewModel `calendarEventRefMap`）。
 */
@Singleton
class CalendarReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** 单条日历事件（cursor → 纯数据，便于 [formatEventsBlock] 纯函数测试）。[eventId] 为 Events `_ID`，供写入解析 ref。 */
    data class CalEvent(
        val title: String,
        val begin: Long,
        val end: Long,
        val location: String?,
        val eventId: Long = 0L,
    )

    /** 近期事件块：注入提示词的[文本][text] + `#E{n}` → 事件 id 的[映射表][eventRefMap] + 原始事件快照[eventSnapshots]。 */
    data class UpcomingEvents(
        val text: String,
        val eventRefMap: Map<String, Long>,
        val eventSnapshots: Map<String, CalEvent> = emptyMap(),
    )

    enum class ListRangeStatus { EMPTY, NO_PERMISSION, EVENTS }

    data class ListRangeResult(
        val status: ListRangeStatus = ListRangeStatus.EMPTY,
        val startDate: String = "",
        val endDate: String = "",
        val upcoming: UpcomingEvents? = null,
        val totalCount: Int = 0,
        val truncated: Boolean = false,
    )

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * 近期事件的 `[#E1]` 提示词块 + 编号映射；无权限 / 无事件 → null。
     * [stableDailyWindow] = true（智能缓存优化）时窗口起点固定为当日 0 点，避免每结束一个事件 `#E1/#E2` 重排打碎前缀缓存；
     * false 时维持原窗口（此刻 [nowMillis] → 后天 0 点）。
     */
    suspend fun upcomingEvents(
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        stableDailyWindow: Boolean = false,
    ): UpcomingEvents? =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext null
            val begin = upcomingWindowStart(nowMillis, zone, stableDailyWindow)
            val events = queryEvents(begin, endOfWindow(nowMillis, zone))
            if (events.isEmpty()) return@withContext null
            formatEventsBlock(events, nowMillis, zone)
        }

    /**
     * 近期事件的**原始列表**（P6.3 日历事件通知用）：供 [com.situ.aichat.notification.CalendarNotificationScheduler]
     * 为每个事件排「事件前 N 分钟」的角色通知。窗口同 [upcomingEvents]（此刻 → 后天 0 点 = 今天剩余 + 明天全天，
     * 对齐 iOS `fetchUpcomingEvents`）。无权限 → 空表（优雅降级）。
     */
    suspend fun upcomingRawEvents(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): List<CalEvent> =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext emptyList()
            queryEvents(nowMillis, endOfWindow(nowMillis, zone))
        }

    /** 任意时间窗 `[startMillis, endMillis)` 内的原始事件（M07 日记取当天事件）。无权限 → 空。 */
    suspend fun eventsInRange(startMillis: Long, endMillis: Long): List<CalEvent> =
        withContext(Dispatchers.IO) {
            if (!hasPermission()) return@withContext emptyList()
            queryEvents(startMillis, endMillis)
        }

    /** 按日期范围 `[dateFrom, dateTo]`（含首尾，最长 31 天，最多返回 30 条）查询日程并复用/顺延 `#E{n}` 编号。 */
    suspend fun listEventsForRange(
        dateFrom: String?,
        dateTo: String?,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        existingRefMap: Map<String, Long> = emptyMap(),
    ): ListRangeResult = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext ListRangeResult(status = ListRangeStatus.NO_PERMISSION)
        val (start, clampedEnd) = resolveQueryDateRange(dateFrom, dateTo, nowMillis, zone)
        val startMillis = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = clampedEnd.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val all = queryEvents(startMillis, endMillis)
        if (all.isEmpty()) {
            return@withContext ListRangeResult(ListRangeStatus.EMPTY, start.toString(), clampedEnd.toString())
        }
        val shown = all.take(MAX_LIST_EVENTS)
        val upcoming = formatEventsBlockWithExistingRefs(shown, nowMillis, zone, existingRefMap)
        ListRangeResult(
            status = ListRangeStatus.EVENTS,
            startDate = start.toString(),
            endDate = clampedEnd.toString(),
            upcoming = upcoming,
            totalCount = all.size,
            truncated = all.size > MAX_LIST_EVENTS,
        )
    }

    /** 窗口结束（后天 0 点，独占）。对齐 iOS `fetchUpcomingEvents` = startOfDay(now) + 2 天。 */
    private fun endOfWindow(nowMillis: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMillis).atZone(zone)
            .toLocalDate().plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun queryEvents(beginMillis: Long, endMillis: Long): List<CalEvent> {
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, beginMillis)
        ContentUris.appendId(builder, endMillis)
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.EVENT_ID,
        )
        val result = mutableListOf<CalEvent>()
        try {
            context.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                val iTitle = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val iBegin = c.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val iEnd = c.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val iLoc = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                val iEventId = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                while (c.moveToNext()) {
                    result.add(
                        CalEvent(
                            title = c.getString(iTitle) ?: "",
                            begin = c.getLong(iBegin),
                            end = c.getLong(iEnd),
                            location = c.getString(iLoc),
                            eventId = c.getLong(iEventId),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            // 权限在读取瞬间被撤销或国产 ROM 日历 Provider 异常 → 当作无数据，优雅降级不炸聊天回合。
            return emptyList()
        }
        return result
    }

    companion object {
        const val MAX_LIST_DAYS = 31L
        const val MAX_LIST_EVENTS = 30

        private val MD_HM: DateTimeFormatter = DateTimeFormatter.ofPattern("M'月'd'日' HH:mm")
        private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** 提示词查询窗口起点：[stableDailyWindow]=true 固定当日 0 点，false 取 [nowMillis]。通知排程不经此函数。 */
        internal fun upcomingWindowStart(nowMillis: Long, zone: ZoneId, stableDailyWindow: Boolean): Long =
            if (stableDailyWindow) DateFormatters.startOfDayMillis(nowMillis, zone) else nowMillis

        /** 解析并钳制日历查询日期范围：`[start, clampedEnd]` 含首尾，缺省今日起 7 天，倒置钳单日，跨度上限 31 天。 */
        internal fun resolveQueryDateRange(
            dateFrom: String?,
            dateTo: String?,
            nowMillis: Long,
            zone: ZoneId,
        ): Pair<LocalDate, LocalDate> {
            fun parseLocalDate(raw: String?): LocalDate? {
                val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                runCatching { return LocalDate.parse(trimmed) }
                return CalendarAction.parseDate(trimmed, zone)?.let {
                    Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
                }
            }
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val start = parseLocalDate(dateFrom) ?: today
            val rawEnd = parseLocalDate(dateTo) ?: start.plusDays(6)
            val clampedEnd = when {
                rawEnd.isBefore(start) -> start
                ChronoUnit.DAYS.between(start, rawEnd) >= MAX_LIST_DAYS -> start.plusDays(MAX_LIST_DAYS - 1)
                else -> rawEnd
            }
            return start to clampedEnd
        }

        /**
         * 事件列表 → `[#E1] 标题（相对日 M月d日 HH:mm~HH:mm · 地点）` 多行块 + `#E{n}` → 事件 id 映射。纯函数，单测。
         *
         * **P12.6 D7**：格式由「`时间 标题（地点）`」改为「`标题（时间 · 地点）`」——**标题在前、时间(+地点)入括号**。
         * 卡片解析器 [com.situ.aichat.prompt.CalendarItemParser.splitTitleAndDate]「括号即日期」会正确得 标题 / 时间·地点，
         * 不再把「时间+标题」当标题、「地点」当日期（修 iOS formatEventsForPromptWithRefs↔splitTitleAndDate 的格式错配小毛病）。
         * AI 被指示**照抄此行**（PromptBuilderCalendar）渲染成卡片，故格式器与提示词示例须一致。**有意偏离 iOS（变好）**。
         */
        internal fun formatEventsBlock(events: List<CalEvent>, nowMillis: Long, zone: ZoneId): UpcomingEvents =
            formatEventsBlockWithExistingRefs(events, nowMillis, zone, emptyMap())

        /**
         * 复用 [existingRefMap] 中已存在的 `eventId -> #E{k}` 编号，并为新事件从 `maxExistingIndex + 1` 单调递增分配，
         * 保证同轮多次查询不与提示词已注入的 `#E1/#E2` 撞号。
         */
        internal fun formatEventsBlockWithExistingRefs(
            events: List<CalEvent>,
            nowMillis: Long,
            zone: ZoneId,
            existingRefMap: Map<String, Long>,
        ): UpcomingEvents {
            val assignedByEventId = mutableMapOf<Long, String>()
            existingRefMap.entries
                .mapNotNull { (ref, eventId) ->
                    val idx = ref.removePrefix("#E").toIntOrNull() ?: return@mapNotNull null
                    Triple(idx, ref, eventId)
                }
                .sortedBy { it.first }
                .forEach { (_, ref, eventId) ->
                    if (eventId > 0L) assignedByEventId.putIfAbsent(eventId, ref)
                }
            var nextIndex = existingRefMap.keys
                .mapNotNull { it.removePrefix("#E").toIntOrNull() }
                .maxOrNull()?.plus(1) ?: 1

            val refMap = mutableMapOf<String, Long>()
            val snapshots = mutableMapOf<String, CalEvent>()
            val text = events.joinToString("\n") { e ->
                val ref = if (e.eventId > 0L) {
                    assignedByEventId.getOrPut(e.eventId) { "#E${nextIndex++}" }
                } else {
                    "#E${nextIndex++}"
                }
                refMap[ref] = e.eventId
                snapshots.putIfAbsent(ref, e)
                val start = MD_HM.withZone(zone).format(Instant.ofEpochMilli(e.begin))
                val end = HM.withZone(zone).format(Instant.ofEpochMilli(e.end))
                val relative = DateFormatters.relativeDay(e.begin, nowMillis, zone)
                val timeDesc = if (relative.isEmpty()) "$start~$end" else "$relative $start~$end"
                val title = e.title.trim().ifEmpty { "无标题" }
                val location = e.location?.trim()?.takeIf { it.isNotEmpty() }
                val detail = if (location == null) timeDesc else "$timeDesc · $location"
                "[$ref] $title（$detail）"
            }
            return UpcomingEvents(text, refMap, snapshots)
        }
    }
}
