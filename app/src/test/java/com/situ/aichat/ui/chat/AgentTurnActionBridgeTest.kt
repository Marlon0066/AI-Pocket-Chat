package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.PromiseEntity
import com.situ.aichat.data.local.entity.PromiseSource
import com.situ.aichat.data.local.entity.PromiseStatus
import com.situ.aichat.data.remote.llm.CompletedToolCall
import com.situ.aichat.promise.PromiseToolAction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T1-6（Agent 卷二 §7 / E4 / E11 / E13）：
 * 1. A/B 分流矩阵（确认模式 vs 免确认、在线 vs 线下、`list_events` 恒 A 类、Step 0 畸形交降级 vs Step > 0 报错自纠）；
 * 2. §4 锁定回喂文案逐字核对（日历查询 4 态 / 写入 5 态 / 约定 4 态 / 参数错）；
 * 3. relaxed mock 防空指针安全降级；
 * 4. 回合尾收口（纯暗号轨直调 `applyAndShow` vs 循环内有落库走 `applyDeferredAndShowMerged`）及打断补发提示。
 */
class AgentTurnActionBridgeTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = 1_700_000_000_000L
    private val history = listOf(
        MessageEntity(messageUUID = "m1", conversationUuid = "conv-1", roleRaw = "user", content = "那就周六一起去看展吧", timestamp = 1L),
    )

    private fun openPromise(uuid: String, content: String) = PromiseEntity(
        uuid = uuid, characterUuid = "c1", content = content, statusRaw = PromiseStatus.OPEN,
        dueAtMillis = null, sourceRaw = PromiseSource.CHAT, createdAtMillis = 0L, updatedAtMillis = 0L,
    )

    private fun call(name: String, args: String, id: String = "c1") = CompletedToolCall(id, name, args)

    private fun bridge(
        calHandler: ChatCalendarActionHandler = mockk(relaxed = true),
        calReader: CalendarReader = mockk(relaxed = true),
        promiseHandler: ChatPromiseToolHandler = mockk(relaxed = true),
        inOfflineMode: Boolean = false,
        calendarEnabled: Boolean = true,
        calendarNeedsConfirmation: Boolean = true,
    ) = DefaultAgentTurnActionBridge(
        calendarHandler = calHandler,
        calendarReader = calReader,
        promiseToolHandler = promiseHandler,
        history = history,
        numberedOpen = listOf(openPromise("p1", "帮忙改简历")),
        characterUuid = "c1",
        inOfflineMode = inOfflineMode,
        calendarIntegrationEnabled = calendarEnabled,
        calendarNeedsConfirmation = calendarNeedsConfirmation,
        nowMillis = now,
        zone = zone,
    )

    @Test fun shouldExecuteInLoop_splitMatrix() {
        val listCall = call("calendar_action", """{"action":"list_events"}""")
        val createCall = call("calendar_action", """{"action":"create_event","title":"开会","startDate":"2026-12-10T10:00"}""")
        val badCalCall = call("calendar_action", """{"action":"bogus"}""")
        val promiseCall = call("record_promise", """{"content":"周六看展","evidence":"那就周六一起去看展吧"}""")
        val futureCall = call("propose_future_meeting", """{"when_text":"周六","activity":"看展"}""")

        // 确认模式：list_events=A, create_event=B, promise=A, future_meeting=B
        val confirmOn = bridge(calendarNeedsConfirmation = true)
        assertTrue(confirmOn.shouldExecuteInLoop(listCall, step = 0, hasOtherExecutableInStep = false))
        assertFalse(confirmOn.shouldExecuteInLoop(createCall, step = 0, hasOtherExecutableInStep = false))
        assertTrue(confirmOn.shouldExecuteInLoop(promiseCall, step = 0, hasOtherExecutableInStep = false))
        assertFalse(confirmOn.shouldExecuteInLoop(futureCall, step = 0, hasOtherExecutableInStep = false))

        // 免确认模式：create_event=A；Step 0 仅畸形日历=false（交降级），有其他可执行或 Step>0=true（循环内自纠）
        val confirmOff = bridge(calendarNeedsConfirmation = false)
        assertTrue(confirmOff.shouldExecuteInLoop(createCall, step = 0, hasOtherExecutableInStep = false))
        assertFalse(confirmOff.shouldExecuteInLoop(badCalCall, step = 0, hasOtherExecutableInStep = false))
        assertTrue(confirmOff.shouldExecuteInLoop(badCalCall, step = 0, hasOtherExecutableInStep = true))
        assertTrue(confirmOff.shouldExecuteInLoop(badCalCall, step = 1, hasOtherExecutableInStep = false))

        // 日历关闭：所有 calendar_action 均为 false，但约定仍为 true
        val calOff = bridge(calendarEnabled = false)
        assertFalse(calOff.shouldExecuteInLoop(listCall, step = 0, hasOtherExecutableInStep = false))
        assertTrue(calOff.shouldExecuteInLoop(promiseCall, step = 0, hasOtherExecutableInStep = false))

        // 线下模式：全部为 false
        val offline = bridge(inOfflineMode = true, calendarNeedsConfirmation = false)
        assertFalse(offline.shouldExecuteInLoop(listCall, step = 0, hasOtherExecutableInStep = false))
        assertFalse(offline.shouldExecuteInLoop(createCall, step = 0, hasOtherExecutableInStep = false))
        assertFalse(offline.shouldExecuteInLoop(promiseCall, step = 0, hasOtherExecutableInStep = false))
    }

    @Test fun executeInLoop_calendarLockedFeedbackTexts() = runBlocking {
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val b = bridge(calHandler = calHandler, calendarNeedsConfirmation = false)

        // list_events 无权限 / 空 / 有结果 / 截断
        coEvery { calHandler.queryEventsForAgent(any(), any(), any(), any(), any()) } returnsMany listOf(
            CalendarReader.ListRangeResult(status = CalendarReader.ListRangeStatus.NO_PERMISSION),
            CalendarReader.ListRangeResult(CalendarReader.ListRangeStatus.EMPTY, "2026-12-10", "2026-12-16"),
            CalendarReader.ListRangeResult(
                CalendarReader.ListRangeStatus.EVENTS, "2026-12-10", "2026-12-16",
                CalendarReader.UpcomingEvents("[#E3] 看牙（12月10日 14:00~15:00）", mapOf("#E3" to 205L)),
                totalCount = 1, truncated = false,
            ),
            CalendarReader.ListRangeResult(
                CalendarReader.ListRangeStatus.EVENTS, "2026-12-10", "2026-12-31",
                CalendarReader.UpcomingEvents("[#E3] 看牙（12月10日 14:00~15:00）", mapOf("#E3" to 205L)),
                totalCount = 42, truncated = true,
            ),
        )
        val listCall = call("calendar_action", """{"action":"list_events","date_from":"2026-12-10","date_to":"2026-12-16"}""")
        assertEquals(
            "当前未获得手机日历读取权限，无法查询日程，请自然告知用户可在系统设置中授权。",
            b.executeInLoop(listCall, "").also { assertTrue(it.requiresNextStep) }.feedbackText,
        )
        assertEquals("2026-12-10 至 2026-12-16 期间手机日历没有日程安排。", b.executeInLoop(listCall, "").feedbackText)
        assertEquals(
            "2026-12-10 至 2026-12-16 的手机日历日程：\n[#E3] 看牙（12月10日 14:00~15:00）",
            b.executeInLoop(listCall, "").feedbackText,
        )
        assertEquals(
            "2026-12-10 至 2026-12-31 的手机日历日程：\n[#E3] 看牙（12月10日 14:00~15:00）\n（该时间段共 42 条日程，仅展示前 30 条，请缩小日期范围再查）",
            b.executeInLoop(listCall, "").feedbackText,
        )

        // 写入 5 态 + 参数错误
        coEvery { calHandler.executeActionNow(any(), any()) } returnsMany listOf(
            CalendarExecResult(CalendarExecStatus.CREATED, "看牙", "12月10日 14:00"),
            CalendarExecResult(CalendarExecStatus.SKIPPED_DUPLICATE, "看牙", "12月10日 14:00"),
            CalendarExecResult(CalendarExecStatus.UPDATED, "看牙改期", "12月11日 15:00"),
            CalendarExecResult(CalendarExecStatus.DELETED, "看牙改期"),
            CalendarExecResult(CalendarExecStatus.FAILED, "看牙", reason = "未获得日历写入权限"),
        )
        val writeCall = call("calendar_action", """{"action":"create_event","title":"看牙","startDate":"2026-12-10T14:00"}""")
        assertEquals("已成功创建日历事件：「看牙」（12月10日 14:00）。", b.executeInLoop(writeCall, "").feedbackText)
        assertEquals("同一时间已存在同名日历事件「看牙」（12月10日 14:00），已跳过未重复创建。", b.executeInLoop(writeCall, "").feedbackText)
        assertEquals("已成功修改日历事件：「看牙改期」（12月11日 15:00）。", b.executeInLoop(writeCall, "").feedbackText)
        assertEquals("已成功删除日历事件：「看牙改期」。", b.executeInLoop(writeCall, "").feedbackText)
        assertEquals("日历操作未能执行：未获得日历写入权限。请据实告知用户或修正参数后重试，绝不要声称已完成。", b.executeInLoop(writeCall, "").feedbackText)
        assertEquals(
            "日历工具参数格式有误，请检查 action（list_events/create_event/update_event/delete_event）及必填字段后重试。",
            b.executeInLoop(call("calendar_action", """{"action":"bogus"}"""), "").feedbackText,
        )
        assertEquals(9, b.executedCalendarCallsCount)
        assertEquals(3, b.executedSilentActionCount) // CREATED + UPDATED + DELETED
    }

    @Test fun executeInLoop_promiseLockedTexts_andRelaxedMockSafety() = runBlocking {
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)
        val b = bridge(promiseHandler = promiseHandler)
        val pRec = openPromise("p-new", "周六一起去看展")
        val pRes = openPromise("p1", "帮忙改简历")

        coEvery { promiseHandler.executeSingleInLoop(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany listOf(
            PromiseExecResult(PromiseExecStatus.RECORDED, entity = pRec),
            PromiseExecResult(PromiseExecStatus.RESOLVED, entity = pRes, resolvedStatus = PromiseStatus.FULFILLED),
            PromiseExecResult(PromiseExecStatus.RESOLVED, entity = pRes, resolvedStatus = PromiseStatus.CANCELLED),
            PromiseExecResult(PromiseExecStatus.DEFERRED_EVIDENCE, deferredAction = PromiseToolAction.Record("明天吃火锅", null, "好呀明天一起去吃火锅")),
            PromiseExecResult(PromiseExecStatus.REJECTED, reason = "涉及红包、转账或金额的事项不记作约定，本次未记入。"),
        )

        val r1 = b.executeInLoop(call("record_promise", """{"content":"周六一起去看展","evidence":"那就周六一起去看展吧"}"""), "")
        assertFalse(r1.requiresNextStep)
        assertEquals("已将这条约定记入账本：「周六一起去看展」。请继续自然聊天，不要在回复里提及记账动作。", r1.feedbackText)

        val r2 = b.executeInLoop(call("resolve_promise", """{"no":1,"status":"fulfilled","evidence":"简历我已经改好发你了"}"""), "")
        assertFalse(r2.requiresNextStep)
        assertEquals("已将约定「帮忙改简历」标记为已兑现。请继续自然聊天，不要在回复里提及记账动作。", r2.feedbackText)

        val r3 = b.executeInLoop(call("resolve_promise", """{"no":1,"status":"cancelled","evidence":"这次就不改简历了"}"""), "")
        assertFalse(r3.requiresNextStep)
        assertEquals("已将约定「帮忙改简历」标记为已取消。请继续自然聊天，不要在回复里提及记账动作。", r3.feedbackText)

        val r4 = b.executeInLoop(call("record_promise", """{"content":"明天吃火锅","evidence":"好呀明天一起去吃火锅"}"""), "")
        assertFalse(r4.requiresNextStep)
        assertEquals(DefaultAgentTurnActionBridge.PROMISE_DEFERRED_EVIDENCE_TEXT, r4.feedbackText)

        val r5 = b.executeInLoop(call("record_promise", """{"content":"发红包","evidence":"发个大红包给你"}"""), "")
        assertTrue(r5.requiresNextStep)
        assertEquals("未处理该约定请求：涉及红包、转账或金额的事项不记作约定，本次未记入。请继续自然聊天。", r5.feedbackText)

        val rBad = b.executeInLoop(call("record_promise", """{"content":""}"""), "")
        assertTrue(rBad.requiresNextStep)
        assertEquals(DefaultAgentTurnActionBridge.PROMISE_INVALID_ARGS_TEXT, rBad.feedbackText)

        // 打断补发提示仅发一次
        b.showInLoopPromiseHintIfAny()
        b.showInLoopPromiseHintIfAny()
        verify(exactly = 1) { promiseHandler.showOutcomeHint(any()) }

        // relaxed mock 返回默认 PromiseExecResult(entity=null) / ListRangeResult(upcoming=null) 不抛 NPE
        val relaxedBridge = bridge()
        assertTrue(relaxedBridge.executeInLoop(call("calendar_action", """{"action":"list_events"}"""), "").requiresNextStep)
        assertFalse(relaxedBridge.executeInLoop(call("record_promise", """{"content":"看展","evidence":"那就周六一起去看展吧"}"""), "").requiresNextStep)
    }

    @Test fun finalizePromisesAfterReply_markerOnlyDelegatesToApplyAndShow() = runBlocking {
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)
        val b = bridge(promiseHandler = promiseHandler)
        val marker = listOf(PromiseToolAction.Record("周六去看展", null, "那就周六一起去看展吧"))

        b.finalizePromisesAfterReply("好呀说定啦", marker, now)

        coVerify(exactly = 1) { promiseHandler.applyAndShow(marker, any(), "c1", any(), now) }
        coVerify(exactly = 0) { promiseHandler.applyDeferredAndShowMerged(any(), any(), any(), any(), any(), any()) }
    }
}
