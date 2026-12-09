package com.situ.aichat.data.calendar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 入队瞬间锁定目标日程的待确认项：
 * - [resolvedEventId] 冻结 `UPDATE_EVENT`/`DELETE_EVENT` 的真实系统日历 `_ID`，避免延后点确认时 `#E1` 漂移误操作他条；
 * - [snapshotTitle] / [snapshotTimeDesc] 保留原日程快照，AI 仅传 `ref` 漏传标题或删除无日期时仍准确展示。
 */
data class PendingCalendarItem(
    val id: String = UUID.randomUUID().toString(),
    val action: CalendarAction,
    val resolvedEventId: Long? = null,
    val snapshotTitle: String? = null,
    val snapshotTimeDesc: String? = null,
) {
    val displayTitle: String get() = action.title.ifEmpty { snapshotTitle.orEmpty() }

    fun displayDateDescription(zone: ZoneId = ZoneId.systemDefault()): String =
        action.displayDateDescription(zone).ifEmpty { snapshotTimeDesc.orEmpty() }
}

/**
 * 应用级会话日历待确认队列（内存级，随进程存在，不落 Room）。
 * 落位 `data/calendar/` 严守单向分层：UI 层通过 `ChatCalendarActionHandler` 观察/入队/弹出，
 * 删会话/删角色时由 `ConversationMediaCleaner` 同层调用 [clearConversation] 清理，防退屏丢卡且防孤儿残留。
 */
@Singleton
class PendingCalendarActionStore @Inject constructor() {

    private val queues = ConcurrentHashMap<String, MutableStateFlow<List<PendingCalendarItem>>>()

    private fun queueFor(conversationUuid: String): MutableStateFlow<List<PendingCalendarItem>> =
        queues.computeIfAbsent(conversationUuid) { MutableStateFlow(emptyList()) }

    fun observe(conversationUuid: String): StateFlow<List<PendingCalendarItem>> =
        queueFor(conversationUuid).asStateFlow()

    /** 追加待确认项（不覆盖既有未确认队列）。 */
    fun enqueue(conversationUuid: String, items: List<PendingCalendarItem>) {
        if (items.isEmpty()) return
        queueFor(conversationUuid).update { it + items }
    }

    /** 原子弹出队首并返回，避免快速连点重复执行同一项。 */
    fun popHead(conversationUuid: String): PendingCalendarItem? {
        val flow = queues[conversationUuid] ?: return null
        val before = flow.getAndUpdate { if (it.isEmpty()) it else it.drop(1) }
        return before.firstOrNull()
    }

    /** 删会话 / 删角色时清空对应队列。 */
    fun clearConversation(conversationUuid: String) {
        queues[conversationUuid]?.value = emptyList()
        queues.remove(conversationUuid)
    }

    companion object {
        private val MD_HM: DateTimeFormatter = DateTimeFormatter.ofPattern("M'月'd'日' HH:mm")
        private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        fun formatSnapshotTimeDesc(
            event: CalendarReader.CalEvent,
            zone: ZoneId = ZoneId.systemDefault(),
        ): String {
            val start = MD_HM.withZone(zone).format(Instant.ofEpochMilli(event.begin))
            val end = HM.withZone(zone).format(Instant.ofEpochMilli(event.end))
            return "$start~$end"
        }
    }
}
