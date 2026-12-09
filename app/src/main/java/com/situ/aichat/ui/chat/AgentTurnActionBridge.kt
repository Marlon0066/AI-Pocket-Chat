package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.PromiseEntity
import com.situ.aichat.data.local.entity.PromiseStatus
import com.situ.aichat.data.remote.llm.CompletedToolCall
import com.situ.aichat.promise.PromiseChatTool
import com.situ.aichat.promise.PromiseToolAction
import java.time.ZoneId

/** 循环内 A 类动作工具单次执行的回喂文本与是否必须续步信号。 */
internal data class InLoopToolOutcome(
    val feedbackText: String,
    val requiresNextStep: Boolean,
)

/** 回合级 A 类动作工具执行桥（无全局可变状态，每回合新建并随栈释放）。 */
internal interface AgentTurnActionBridge {
    fun shouldExecuteInLoop(call: CompletedToolCall, step: Int, hasOtherExecutableInStep: Boolean): Boolean
    suspend fun executeInLoop(call: CompletedToolCall, stepProse: String): InLoopToolOutcome
    val executedCalendarCallsCount: Int
    val executedSilentActionCount: Int
    val handledPromiseCallsCount: Int
    val hasExecutedAnyAction: Boolean
}

/**
 * 默认回合级 A 类执行桥：
 * - `calendar_action`：`list_events` 恒循环内查询；`create/update/delete_event` 免确认模式下循环内同步写、确认模式下留 B 类审批卡；
 * - `record_promise` / `resolve_promise`：在线恒循环内过闸落库，仅缺历史证据且 ≥6 字时暂挂至最终回复出炉后做终步二次过闸；
 * - 全部依赖既有 `ChatCalendarActionHandler` / `CalendarReader` / `ChatPromiseToolHandler`，绝不直碰 DAO 或 ContentResolver。
 */
internal class DefaultAgentTurnActionBridge(
    private val calendarHandler: ChatCalendarActionHandler,
    private val calendarReader: CalendarReader,
    private val promiseToolHandler: ChatPromiseToolHandler,
    private val history: List<MessageEntity>,
    private val numberedOpen: List<PromiseEntity>,
    private val characterUuid: String,
    private val inOfflineMode: Boolean,
    private val calendarIntegrationEnabled: Boolean,
    private val calendarNeedsConfirmation: Boolean,
    private val nowMillis: Long,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : AgentTurnActionBridge {

    private val recordedList = ArrayList<PromiseEntity>()
    private val fulfilledList = ArrayList<PromiseEntity>()
    private val cancelledList = ArrayList<PromiseEntity>()
    private val deferredPromises = ArrayList<PromiseToolAction>()
    private val seenResolveNos = HashSet<Int>()
    private var hintDispatched = false
    private var executedAnyAttempt = false

    override var executedCalendarCallsCount: Int = 0
        private set
    override var executedSilentActionCount: Int = 0
        private set
    override var handledPromiseCallsCount: Int = 0
        private set
    override val hasExecutedAnyAction: Boolean
        get() = executedAnyAttempt || executedCalendarCallsCount > 0 || handledPromiseCallsCount > 0

    override fun shouldExecuteInLoop(
        call: CompletedToolCall,
        step: Int,
        hasOtherExecutableInStep: Boolean,
    ): Boolean {
        if (inOfflineMode) return false
        if (call.name == "calendar_action") {
            if (!calendarIntegrationEnabled) return false
            val parsed = runCatching { CalendarAction.fromToolCallArguments(call.arguments) }.getOrNull()
                ?: return step > 0 || hasOtherExecutableInStep
            if (parsed.action == CalendarActionType.LIST_EVENTS) return true
            return !calendarNeedsConfirmation
        }
        return PromiseChatTool.isPromiseTool(call.name)
    }

    override suspend fun executeInLoop(call: CompletedToolCall, stepProse: String): InLoopToolOutcome {
        executedAnyAttempt = true
        return when {
            call.name == "calendar_action" -> executeCalendarCall(call)
            PromiseChatTool.isPromiseTool(call.name) -> executePromiseCall(call, stepProse)
            else -> InLoopToolOutcome("这条操作没能执行（参数无法识别）。", requiresNextStep = true)
        }
    }

    private suspend fun executeCalendarCall(call: CompletedToolCall): InLoopToolOutcome {
        val parsed = runCatching { CalendarAction.fromToolCallArguments(call.arguments) }.getOrNull()
            ?: return InLoopToolOutcome(CALENDAR_INVALID_ARGS_TEXT, requiresNextStep = true)
        executedCalendarCallsCount++
        if (parsed.action == CalendarActionType.LIST_EVENTS) {
            val res = calendarHandler.queryEventsForAgent(calendarReader, parsed.dateFrom, parsed.dateTo, nowMillis, zone)
            val feedback = when (res.status) {
                CalendarReader.ListRangeStatus.NO_PERMISSION -> CALENDAR_NO_PERMISSION_TEXT
                CalendarReader.ListRangeStatus.EVENTS -> {
                    val upcoming = res.upcoming
                    if (upcoming == null) {
                        "${res.startDate} 至 ${res.endDate} 期间手机日历没有日程安排。"
                    } else {
                        val body = "${res.startDate} 至 ${res.endDate} 的手机日历日程：\n${upcoming.text}"
                        if (res.truncated) {
                            "$body\n（该时间段共 ${res.totalCount} 条日程，仅展示前 ${CalendarReader.MAX_LIST_EVENTS} 条，请缩小日期范围再查）"
                        } else {
                            body
                        }
                    }
                }
                CalendarReader.ListRangeStatus.EMPTY -> "${res.startDate} 至 ${res.endDate} 期间手机日历没有日程安排。"
            }
            return InLoopToolOutcome(feedback, requiresNextStep = true)
        }
        val res = calendarHandler.executeActionNow(parsed, zone)
        if (res.status == CalendarExecStatus.CREATED ||
            res.status == CalendarExecStatus.UPDATED ||
            res.status == CalendarExecStatus.DELETED
        ) {
            executedSilentActionCount++
        }
        val dateParen = if (res.dateDesc.isNotEmpty()) "（${res.dateDesc}）" else ""
        val feedback = when (res.status) {
            CalendarExecStatus.CREATED -> "已成功创建日历事件：「${res.title}」$dateParen。"
            CalendarExecStatus.SKIPPED_DUPLICATE -> "同一时间已存在同名日历事件「${res.title}」$dateParen，已跳过未重复创建。"
            CalendarExecStatus.UPDATED -> "已成功修改日历事件：「${res.title}」$dateParen。"
            CalendarExecStatus.DELETED -> "已成功删除日历事件：「${res.title}」。"
            CalendarExecStatus.FAILED -> "日历操作未能执行：${res.reason}。请据实告知用户或修正参数后重试，绝不要声称已完成。"
        }
        return InLoopToolOutcome(feedback, requiresNextStep = true)
    }

    private suspend fun executePromiseCall(call: CompletedToolCall, stepProse: String): InLoopToolOutcome {
        val parsed = PromiseChatTool.fromToolCall(call.name, call.arguments, zone)
            ?: return InLoopToolOutcome(PROMISE_INVALID_ARGS_TEXT, requiresNextStep = true)
        val normHaystack = ChatPromiseToolHandler.haystack(history, stepProse)
        val res = promiseToolHandler.executeSingleInLoop(
            action = parsed,
            numberedOpen = numberedOpen,
            normHaystack = normHaystack,
            characterUuid = characterUuid,
            now = nowMillis,
            usedRecords = recordedList.size,
            usedResolves = fulfilledList.size + cancelledList.size,
            seenResolveNos = seenResolveNos,
        )
        return when (res.status) {
            PromiseExecStatus.RECORDED -> {
                res.entity?.let(recordedList::add)
                executedSilentActionCount++
                handledPromiseCallsCount++
                val content = res.entity?.content?.takeIf { it.isNotBlank() }
                    ?: (parsed as? PromiseToolAction.Record)?.content.orEmpty()
                InLoopToolOutcome(
                    feedbackText = "已将这条约定记入账本：「$content」。请继续自然聊天，不要在回复里提及记账动作。",
                    requiresNextStep = false,
                )
            }
            PromiseExecStatus.RESOLVED -> {
                val isCancelled = res.resolvedStatus == PromiseStatus.CANCELLED ||
                    (res.resolvedStatus.isEmpty() && (parsed as? PromiseToolAction.Resolve)?.status == PromiseStatus.CANCELLED)
                res.entity?.let { entity ->
                    if (isCancelled) cancelledList.add(entity) else fulfilledList.add(entity)
                }
                executedSilentActionCount++
                handledPromiseCallsCount++
                val content = res.entity?.content?.takeIf { it.isNotBlank() }.orEmpty()
                val text = if (isCancelled) {
                    "已将约定「$content」标记为已取消。请继续自然聊天，不要在回复里提及记账动作。"
                } else {
                    "已将约定「$content」标记为已兑现。请继续自然聊天，不要在回复里提及记账动作。"
                }
                InLoopToolOutcome(feedbackText = text, requiresNextStep = false)
            }
            PromiseExecStatus.DEFERRED_EVIDENCE -> {
                deferredPromises.add(res.deferredAction ?: parsed)
                handledPromiseCallsCount++
                InLoopToolOutcome(feedbackText = PROMISE_DEFERRED_EVIDENCE_TEXT, requiresNextStep = false)
            }
            PromiseExecStatus.REJECTED -> InLoopToolOutcome(
                feedbackText = "未处理该约定请求：${res.reason}请继续自然聊天。",
                requiresNextStep = true,
            )
        }
    }

    /** 回合尾在气泡投递后统一收口约定提示与终步二次过闸；纯暗号轨/仅暂挂项直调 `applyAndShow`。 */
    suspend fun finalizePromisesAfterReply(
        finalReplyText: String,
        markerActions: List<PromiseToolAction>,
        nowMillis: Long,
    ) {
        val hasInLoop = recordedList.isNotEmpty() || fulfilledList.isNotEmpty() || cancelledList.isNotEmpty()
        val deferred = deferredPromises + markerActions
        if (!hasInLoop && deferred.isEmpty()) return
        hintDispatched = true
        val haystack = ChatPromiseToolHandler.haystack(history, finalReplyText)
        if (!hasInLoop) {
            promiseToolHandler.applyAndShow(deferred, numberedOpen, characterUuid, haystack, nowMillis)
        } else {
            val inLoopOutcome = PromiseApplyOutcome(recordedList.toList(), fulfilledList.toList(), cancelledList.toList())
            promiseToolHandler.applyDeferredAndShowMerged(inLoopOutcome, deferred, numberedOpen, characterUuid, haystack, nowMillis)
        }
    }

    /** 回合在气泡落库前被打断/中止时，若循环内已落库约定，补发一次柔和提示供用户一键撤销。 */
    fun showInLoopPromiseHintIfAny() {
        if (hintDispatched) return
        if (recordedList.isEmpty() && fulfilledList.isEmpty() && cancelledList.isEmpty()) return
        hintDispatched = true
        promiseToolHandler.showOutcomeHint(
            PromiseApplyOutcome(recordedList.toList(), fulfilledList.toList(), cancelledList.toList()),
        )
    }

    companion object {
        const val CALENDAR_NO_PERMISSION_TEXT =
            "当前未获得手机日历读取权限，无法查询日程，请自然告知用户可在系统设置中授权。"
        const val CALENDAR_INVALID_ARGS_TEXT =
            "日历工具参数格式有误，请检查 action（list_events/create_event/update_event/delete_event）及必填字段后重试。"
        const val PROMISE_DEFERRED_EVIDENCE_TEXT =
            "已暂存这条约定请求，将在你发出最终回复后核对对话原话再写入账本（请确保最终回复中自然包含对应承诺，不要提及记账过程）。"
        const val PROMISE_INVALID_ARGS_TEXT =
            "约定工具参数格式有误，请检查必填字段后重试。"
    }
}
