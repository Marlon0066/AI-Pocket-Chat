package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.calendar.CalendarCreateResult
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.calendar.CalendarWriter
import com.situ.aichat.data.calendar.PendingCalendarActionStore
import com.situ.aichat.data.calendar.PendingCalendarItem
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.CalendarNotificationScheduler
import com.situ.aichat.notification.CalendarReminderMode
import com.situ.aichat.tooling.PendingCalendarFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId

/** 日历操作成功提示数据（对齐 iOS CalendarToastData）。[isDelete] 决定醒目色（删除=红/错误色）。 */
data class CalendarToast(val text: String, val isDelete: Boolean)

internal enum class CalendarExecStatus { CREATED, SKIPPED_DUPLICATE, UPDATED, DELETED, FAILED }

internal data class CalendarExecResult(
    val status: CalendarExecStatus = CalendarExecStatus.FAILED,
    val title: String = "",
    val dateDesc: String = "",
    val reason: String = "",
)

/**
 * 聊天内「日历写入」协作者：
 * - 待确认队列由应用级 [pendingStore] 按会话持久保存（退屏重进不丢卡，追加不覆盖）；
 * - 实际写入与通知刷新跑在应用级 [writeScope]（退屏不取消）；UI toast 定时留在 [scope]（viewModelScope）；
 * - `UPDATE_EVENT`/`DELETE_EVENT` 入队瞬间冻结真实 [PendingCalendarItem.resolvedEventId] 与原日程快照，确认时绝不回查过期 refMap。
 */
internal class ChatCalendarActionHandler(
    private val scope: CoroutineScope,
    private val errorFlow: MutableStateFlow<String?>,
    private val settingsRepo: SettingsRepository,
    private val calendarWriter: CalendarWriter,
    private val calendarNotificationScheduler: CalendarNotificationScheduler,
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val conversationUuid: String,
    private val writeScope: CoroutineScope = scope,
    private val pendingStore: PendingCalendarActionStore = PendingCalendarActionStore(),
) {
    /** 待确认的日历操作队列（应用级单例内存存储）。UI 弹确认卡片处理队首。 */
    val pendingCalendarActions: StateFlow<List<PendingCalendarItem>> = pendingStore.observe(conversationUuid)

    /** 日历操作成功提示（自动消失），对齐 iOS activeCalendarToast。 */
    private val _calendarToast = MutableStateFlow<CalendarToast?>(null)
    val calendarToast: StateFlow<CalendarToast?> = _calendarToast.asStateFlow()
    private var calendarToastDismissJob: Job? = null

    /** 本轮 prompt 注入的 `#E{n}` → 事件 id 映射。 */
    var calendarEventRefMap: Map<String, Long> = emptyMap()

    /** 本轮 prompt 注入的 `#E{n}` → 原始事件快照（与 [calendarEventRefMap] 同步刷新）。 */
    var calendarEventSnapshots: Map<String, CalendarReader.CalEvent> = emptyMap()

    /** ② 待告知的「日历真失败」（per-会话·内存·一次性·TTL）。 */
    private var pendingFailure: PendingCalendarFailure? = null

    /**
     * 处理解析出的日历操作：入队瞬间锁定 `resolvedEventId` 与日程快照；
     * 确认开关开则追加进 [pendingStore]（不覆盖未确认旧卡），关则在 [writeScope] 直接执行。
     */
    fun applyParsedCalendarActions(actions: List<CalendarAction>, settings: AppSettings) {
        if (!settings.calendarIntegrationEnabled || actions.isEmpty()) return
        val (events, reminders) = actions.partition { it.isEventAction }
        if (reminders.isNotEmpty()) {
            errorFlow.value = "当前版本暂不支持提醒事项操作"
        }
        if (events.isEmpty()) return
        val items = events.map { lockCalendarItem(it) }
        if (settings.calendarActionConfirmation) {
            pendingStore.enqueue(conversationUuid, items)
        } else {
            items.forEach { executeCalendarItem(it) }
        }
    }

    /** 确认并执行待处理队列的第一个日历操作（在 [writeScope] 执行，退屏不取消）。 */
    fun confirmPendingCalendarAction() {
        val item = pendingStore.popHead(conversationUuid) ?: return
        executeCalendarItem(item)
    }

    /** 取消当前待处理的日历操作（若队列还有则显示下一个）。 */
    fun cancelPendingCalendarAction() {
        pendingStore.popHead(conversationUuid)
    }

    private fun lockCalendarItem(action: CalendarAction): PendingCalendarItem {
        if (action.action != CalendarActionType.UPDATE_EVENT && action.action != CalendarActionType.DELETE_EVENT) {
            return PendingCalendarItem(action = action)
        }
        val normRef = normalizeEventRef(action.ref)
        val snap = normRef?.let { calendarEventSnapshots[it] }
        val lockedId = snap?.eventId ?: normRef?.let { calendarEventRefMap[it] }
        return PendingCalendarItem(
            action = action,
            resolvedEventId = lockedId,
            snapshotTitle = snap?.title?.trim()?.takeIf { it.isNotEmpty() },
            snapshotTimeDesc = snap?.let { PendingCalendarActionStore.formatSnapshotTimeDesc(it) },
        )
    }

    /** Agent 循环内同步范围查询：合并更新 `#E{n}` 映射与快照，绝不覆盖提示词已有映射。 */
    internal suspend fun queryEventsForAgent(
        reader: CalendarReader,
        dateFrom: String?,
        dateTo: String?,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): CalendarReader.ListRangeResult {
        val res = reader.listEventsForRange(dateFrom, dateTo, nowMillis, zone, calendarEventRefMap)
        if (res.status == CalendarReader.ListRangeStatus.EVENTS && res.upcoming != null) {
            calendarEventRefMap = calendarEventRefMap + res.upcoming.eventRefMap
            calendarEventSnapshots = calendarEventSnapshots + res.upcoming.eventSnapshots
        }
        return res
    }

    /** Agent 循环内同步静默写入：返回结构化真结果，失败时不写 `errorFlow` 与 `pendingFailure`。 */
    internal suspend fun executeActionNow(
        action: CalendarAction,
        zone: ZoneId = ZoneId.systemDefault(),
    ): CalendarExecResult = executeCalendarItemNow(
        item = lockCalendarItem(action),
        emitUiErrorAndPendingFailure = false,
        zone = zone,
    )

    /** 执行单个已锁定项（创建/修改/删除），始终使用 [PendingCalendarItem.resolvedEventId]。 */
    private fun executeCalendarItem(item: PendingCalendarItem) {
        writeScope.launch { executeCalendarItemNow(item, emitUiErrorAndPendingFailure = true) }
    }

    private suspend fun executeCalendarItemNow(
        item: PendingCalendarItem,
        emitUiErrorAndPendingFailure: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ): CalendarExecResult {
        val action = item.action
        fun fail(reason: String) = CalendarExecResult(CalendarExecStatus.FAILED, item.displayTitle, reason = reason)
        fun failWithUi(uiMsg: String, pendingReason: String?, agentReason: String): CalendarExecResult {
            if (emitUiErrorAndPendingFailure) {
                errorFlow.value = uiMsg
                if (pendingReason != null) recordPendingFailure(action, pendingReason)
            }
            return fail(agentReason)
        }
        return try {
            when (action.action) {
                CalendarActionType.CREATE_EVENT -> {
                    val trimmedTitle = action.title.trim()
                    if (trimmedTitle.isEmpty()) {
                        return failWithUi("缺少事件标题", REASON_WRITE_FAILED, "缺少事件标题（create_event 必须提供非空的 title）")
                    }
                    val start = action.parsedStartMillis(zone)
                        ?: return failWithUi("无法解析事件日期", REASON_BAD_TIME, "无法解析事件开始时间（请使用 ISO 8601 格式，如 2026-12-10T14:00:00）")
                    val end = action.parsedEndMillis(zone)
                    if (!action.endDate.isNullOrBlank() && end == null) {
                        return failWithUi("无法解析事件日期", REASON_BAD_TIME, "无法解析事件结束时间（请使用 ISO 8601 格式，如 2026-12-10T15:00:00）")
                    }
                    val addSystemReminder = CalendarReminderMode
                        .fromRaw(settingsRepo.getAppSettings().calendarReminderMode).writesSystemReminder
                    val createRes = calendarWriter.createEvent(
                        title = trimmedTitle, startMillis = start, endMillis = end,
                        notes = action.notes, location = action.location, addSystemReminder = addSystemReminder,
                    )
                    val dateDesc = item.displayDateDescription(zone)
                    if (createRes == CalendarCreateResult.SKIPPED_DUPLICATE) {
                        CalendarExecResult(CalendarExecStatus.SKIPPED_DUPLICATE, trimmedTitle, dateDesc)
                    } else {
                        showCalendarToast(action.copy(title = trimmedTitle), zone)
                        refreshCalendarNotificationsSafely()
                        CalendarExecResult(CalendarExecStatus.CREATED, trimmedTitle, dateDesc)
                    }
                }
                CalendarActionType.UPDATE_EVENT -> {
                    val eventId = item.resolvedEventId ?: run {
                        if (emitUiErrorAndPendingFailure) requireLockedEventId(item)
                        return fail(missingRefReason(action.ref))
                    }
                    val parsedStart = action.parsedStartMillis(zone)
                    val parsedEnd = action.parsedEndMillis(zone)
                    if (!action.startDate.isNullOrBlank() && parsedStart == null) {
                        return failWithUi("无法解析事件日期", REASON_BAD_TIME, "无法解析修改后的开始时间（请使用 ISO 8601 格式，如 2026-12-10T14:00:00）")
                    }
                    if (!action.endDate.isNullOrBlank() && parsedEnd == null) {
                        return failWithUi("无法解析事件日期", REASON_BAD_TIME, "无法解析修改后的结束时间（请使用 ISO 8601 格式，如 2026-12-10T15:00:00）")
                    }
                    val newTitle = action.title.trim().ifEmpty { null }
                    if (newTitle == null && parsedStart == null && parsedEnd == null && action.notes == null && action.location == null) {
                        return failWithUi("未提供需要修改的内容", null, "未提供任何需要修改的字段（请至少提供 title、startDate、endDate、notes 或 location 之一）")
                    }
                    calendarWriter.updateEvent(
                        eventId = eventId, title = newTitle,
                        startMillis = parsedStart, endMillis = parsedEnd,
                        notes = action.notes, location = action.location,
                    )
                    showCalendarToast(action.copy(title = item.displayTitle), zone)
                    refreshCalendarNotificationsSafely()
                    CalendarExecResult(CalendarExecStatus.UPDATED, item.displayTitle, item.displayDateDescription(zone))
                }
                CalendarActionType.DELETE_EVENT -> {
                    val eventId = item.resolvedEventId ?: run {
                        if (emitUiErrorAndPendingFailure) requireLockedEventId(item)
                        return fail(missingRefReason(action.ref))
                    }
                    calendarWriter.deleteEvent(eventId)
                    normalizeEventRef(action.ref)?.let { ref ->
                        calendarEventRefMap = calendarEventRefMap - ref
                        calendarEventSnapshots = calendarEventSnapshots - ref
                    }
                    showCalendarToast(action.copy(title = item.displayTitle), zone)
                    refreshCalendarNotificationsSafely()
                    CalendarExecResult(CalendarExecStatus.DELETED, item.displayTitle)
                }
                else -> failWithUi("当前版本暂不支持该日历操作", null, "当前版本暂不支持提醒事项操作")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failWithUi(e.message ?: "日历操作失败", REASON_WRITE_FAILED, e.message?.takeIf { it.isNotBlank() } ?: "手机日历写入失败")
        }
    }

    private fun missingRefReason(ref: String?): String = if (ref.isNullOrBlank()) {
        "缺少事件引用编号（请先调用 list_events 查询获取如 #E1 的 ref 编号）"
    } else {
        "找不到编号 $ref 对应的日历事件（请先调用 list_events 确认最新编号）"
    }

    private suspend fun refreshCalendarNotificationsSafely() {
        try { refreshCalendarNotifications() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    private fun requireLockedEventId(item: PendingCalendarItem): Long? {
        item.resolvedEventId?.let { return it }
        val ref = item.action.ref
        if (ref.isNullOrEmpty()) {
            errorFlow.value = "缺少事件编号"
            return null
        }
        errorFlow.value = "找不到编号 $ref 对应的日历事件，可能已被删除"
        recordPendingFailure(item.action, REASON_EVENT_NOT_FOUND)
        return null
    }

    private suspend fun refreshCalendarNotifications() {
        val characterUuid = conversationRepo.get(conversationUuid)?.characterUuid ?: return
        val character = characterRepo.get(characterUuid) ?: return
        calendarNotificationScheduler.refreshAllNotifications(character)
    }

    /** 显示日历操作成功提示（4 秒自动消失）。 */
    private fun showCalendarToast(action: CalendarAction, zone: ZoneId = ZoneId.systemDefault()) {
        _calendarToast.value = CalendarToast(action.toastDescription(zone), action.isDeleteAction)
        calendarToastDismissJob?.cancel()
        calendarToastDismissJob = scope.launch {
            delay(4000)
            _calendarToast.value = null
        }
    }

    fun dismissCalendarToast() {
        calendarToastDismissJob?.cancel()
        _calendarToast.value = null
    }

    private fun recordPendingFailure(action: CalendarAction, reason: String) {
        pendingFailure = PendingCalendarFailure(
            verb = action.actionVerb,
            title = action.title,
            reason = reason,
            recordedAtMillis = System.currentTimeMillis(),
        )
    }

    fun consumePendingFailure(nowMillis: Long, ttlMillis: Long = FAILURE_TTL_MILLIS): PendingCalendarFailure? {
        val failure = pendingFailure ?: return null
        pendingFailure = null
        return failure.takeIf { isFailureFresh(it.recordedAtMillis, nowMillis, ttlMillis) }
    }

    companion object {
        const val FAILURE_TTL_MILLIS: Long = 10 * 60 * 1000L

        const val REASON_BAD_TIME = "没认出你说的时间"
        const val REASON_EVENT_NOT_FOUND = "没找到那条日程（可能已经被删掉了）"
        const val REASON_WRITE_FAILED = "手机日历那边没能写进去"

        internal fun isFailureFresh(recordedAtMillis: Long, nowMillis: Long, ttlMillis: Long): Boolean =
            nowMillis - recordedAtMillis in 0..ttlMillis

        internal fun normalizeEventRef(ref: String?): String? {
            val s = ref?.trim()?.removePrefix("[")?.removeSuffix("]")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return when {
                s.startsWith("E", ignoreCase = true) && s.length > 1 && s.drop(1).all(Char::isDigit) -> "#E${s.drop(1)}"
                s.startsWith("#e") && s.length > 2 && s.drop(2).all(Char::isDigit) -> "#E${s.drop(2)}"
                else -> s
            }
        }
    }
}
