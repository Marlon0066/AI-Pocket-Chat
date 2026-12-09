package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarActionType
import com.situ.aichat.data.calendar.CalendarCreateResult
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.calendar.CalendarWriter
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.CalendarNotificationScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

/**
 * ChatCalendarActionHandler 行为测试——验证刀3 日历协作者「真的能用」（不止编译过）。
 *
 * 手法：MockK 假掉 5 个具体依赖（CalendarWriter/SettingsRepository/通知调度/会话/角色仓库），
 * 用 Dispatchers.Unconfined 让 handler 内 `scope.launch` 同步跑完 → 断言确定性、可重复、不吃模拟器随机性。
 * CalendarWriter.createEvent/deleteEvent 是 suspend，故用 coVerify。
 * 覆盖：确认队列(开/关) · 真写入(create/delete) · #E 引用解析(命中/缺失) · 提醒兜底 · 未集成兜底 · Toast。
 */
class ChatCalendarActionHandlerTest {

    private lateinit var calendarWriter: CalendarWriter
    private lateinit var notificationScheduler: CalendarNotificationScheduler
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var conversationRepo: ConversationRepository
    private lateinit var characterRepo: CharacterRepository
    private lateinit var errorFlow: MutableStateFlow<String?>
    private lateinit var handler: ChatCalendarActionHandler

    /** 直接执行（确认开关关）。 */
    private val confirmOff = AppSettings(calendarIntegrationEnabled = true, calendarActionConfirmation = false)
    /** 弹确认卡片（确认开关开）。 */
    private val confirmOn = AppSettings(calendarIntegrationEnabled = true, calendarActionConfirmation = true)

    @Before
    fun setUp() {
        calendarWriter = mockk(relaxed = true)
        notificationScheduler = mockk(relaxed = true)
        conversationRepo = mockk(relaxed = true)
        characterRepo = mockk(relaxed = true)
        settingsRepo = mockk()
        // executeCalendarAction 读 settingsRepo.getAppSettings().calendarReminderMode（suspend）。
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()
        errorFlow = MutableStateFlow(null)
        handler = ChatCalendarActionHandler(
            scope = CoroutineScope(Dispatchers.Unconfined),
            errorFlow = errorFlow,
            settingsRepo = settingsRepo,
            calendarWriter = calendarWriter,
            calendarNotificationScheduler = notificationScheduler,
            conversationRepo = conversationRepo,
            characterRepo = characterRepo,
            conversationUuid = "conv-123",
        )
    }

    private fun createEvent(title: String = "开会", start: String = "2026-07-01T10:00") =
        CalendarAction(action = CalendarActionType.CREATE_EVENT, title = title, startDate = start)

    /** 断言整轮没有发生任何日历写入（动作均为 CREATE/DELETE，故核对这两个 suspend 写入零次）。 */
    private fun assertNoWrite() {
        coVerify(exactly = 0) { calendarWriter.createEvent(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { calendarWriter.deleteEvent(any()) }
    }

    @Test
    fun 确认开_只入队不写入() {
        val a = createEvent()
        handler.applyParsedCalendarActions(listOf(a), confirmOn)
        assertEquals(listOf(a), handler.pendingCalendarActions.value.map { it.action })
        assertNoWrite()
    }

    @Test
    fun 确认关_立即真写入事件() {
        val a = createEvent(title = "开会", start = "2026-07-01T10:00")
        handler.applyParsedCalendarActions(listOf(a), confirmOff)
        coVerify {
            calendarWriter.createEvent(
                title = "开会",
                startMillis = a.parsedStartMillis()!!,
                endMillis = null,
                notes = null,
                location = null,
                addSystemReminder = any(),
            )
        }
        // 成功写入后应弹 Toast。
        assertNotNull(handler.calendarToast.value)
    }

    @Test
    fun 确认队首_执行并出队() {
        val a = createEvent()
        handler.applyParsedCalendarActions(listOf(a), confirmOn)
        handler.confirmPendingCalendarAction()
        coVerify {
            calendarWriter.createEvent(
                title = "开会",
                startMillis = a.parsedStartMillis()!!,
                endMillis = any(),
                notes = any(),
                location = any(),
                addSystemReminder = any(),
            )
        }
        assertTrue(handler.pendingCalendarActions.value.isEmpty())
    }

    @Test
    fun 取消队首_出队且不写入() {
        val a = createEvent()
        handler.applyParsedCalendarActions(listOf(a), confirmOn)
        handler.cancelPendingCalendarAction()
        assertTrue(handler.pendingCalendarActions.value.isEmpty())
        assertNoWrite()
    }

    @Test
    fun 提醒类_回不支持错误() {
        val reminder = CalendarAction(action = CalendarActionType.CREATE_REMINDER, title = "吃药")
        handler.applyParsedCalendarActions(listOf(reminder), confirmOff)
        assertEquals("当前版本暂不支持提醒事项操作", errorFlow.value)
    }

    @Test
    fun 未开启日历集成_空操作() {
        handler.applyParsedCalendarActions(
            listOf(createEvent()),
            AppSettings(calendarIntegrationEnabled = false),
        )
        assertTrue(handler.pendingCalendarActions.value.isEmpty())
        assertNoWrite()
    }

    @Test
    fun 删除_已知引用_解析并删除() {
        handler.calendarEventRefMap = mapOf("#E1" to 42L)
        val del = CalendarAction(action = CalendarActionType.DELETE_EVENT, title = "取消会议", ref = "#E1")
        handler.applyParsedCalendarActions(listOf(del), confirmOff)
        coVerify { calendarWriter.deleteEvent(42L) }
    }

    @Test
    fun 删除_未知引用_报错且不删除() {
        handler.calendarEventRefMap = emptyMap()
        val del = CalendarAction(action = CalendarActionType.DELETE_EVENT, title = "取消会议", ref = "#E9")
        handler.applyParsedCalendarActions(listOf(del), confirmOff)
        assertEquals("找不到编号 #E9 对应的日历事件，可能已被删除", errorFlow.value)
        coVerify(exactly = 0) { calendarWriter.deleteEvent(any()) }
    }

    @Test
    fun 关闭Toast_清空() {
        handler.applyParsedCalendarActions(listOf(createEvent()), confirmOff)
        assertNotNull(handler.calendarToast.value)
        handler.dismissCalendarToast()
        assertNull(handler.calendarToast.value)
    }

    // — ② 执行失败回流（陪伴改良版）：真失败记一条·人话原因·一次性·TTL（措辞过审后落地） —

    @Test
    fun 创建_时间没认出_记真失败据实人话原因() {
        handler.applyParsedCalendarActions(listOf(createEvent(title = "牙医", start = "压根不是时间")), confirmOff)
        val f = handler.consumePendingFailure(System.currentTimeMillis())
        assertNotNull("时间没认出应记失败", f)
        assertEquals("创建", f!!.verb)
        assertEquals("牙医", f.title)
        assertEquals(ChatCalendarActionHandler.REASON_BAD_TIME, f.reason)
        assertNoWrite()
    }

    @Test
    fun 删除_未知引用_记真失败() {
        handler.calendarEventRefMap = emptyMap()
        handler.applyParsedCalendarActions(
            listOf(CalendarAction(action = CalendarActionType.DELETE_EVENT, title = "取消会议", ref = "#E9")),
            confirmOff,
        )
        val f = handler.consumePendingFailure(System.currentTimeMillis())
        assertNotNull("ref 查不到那条日程应记失败", f)
        assertEquals("删除", f!!.verb)
        assertEquals(ChatCalendarActionHandler.REASON_EVENT_NOT_FOUND, f.reason)
    }

    @Test
    fun 写入手机日历抛异常_记真失败且原因是人话() {
        coEvery {
            calendarWriter.createEvent(any(), any(), any(), any(), any(), any())
        } throws RuntimeException("ContentResolver SQLiteException boom")
        handler.applyParsedCalendarActions(listOf(createEvent(title = "团建")), confirmOff)
        val f = handler.consumePendingFailure(System.currentTimeMillis())
        assertNotNull("写入异常应记失败", f)
        assertEquals(ChatCalendarActionHandler.REASON_WRITE_FAILED, f!!.reason)
        assertFalse("人话原因·绝不漏技术异常文本", f.reason.contains("ContentResolver") || f.reason.contains("SQLite"))
    }

    @Test
    fun 成功写入_不记失败() {
        handler.applyParsedCalendarActions(listOf(createEvent()), confirmOff)
        assertNull("成功不该记失败", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun 待确认不算失败_不记() {
        // confirmOn → 仅入队、未执行 → 绝不记失败（②只记真失败，不记待确认）。
        handler.applyParsedCalendarActions(listOf(createEvent()), confirmOn)
        assertNull("待确认不算失败", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun 缺编号AI内部错_不记失败() {
        // UPDATE/DELETE ref 为空 = AI 没给编号（内部错·非用户可感）→ 不记。
        handler.applyParsedCalendarActions(
            listOf(CalendarAction(action = CalendarActionType.DELETE_EVENT, title = "x", ref = null)),
            confirmOff,
        )
        assertNull("缺编号不记（非用户可感失败）", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun 消费一次性_第二次为null() {
        handler.applyParsedCalendarActions(listOf(createEvent(start = "不是时间")), confirmOff)
        assertNotNull(handler.consumePendingFailure(System.currentTimeMillis()))
        assertNull("一次性·消费后即清", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun 消费TTL过期_返回null且已清() {
        handler.applyParsedCalendarActions(listOf(createEvent(start = "不是时间")), confirmOff)
        val staleNow = System.currentTimeMillis() + ChatCalendarActionHandler.FAILURE_TTL_MILLIS + 60_000L
        assertNull("过期不再提", handler.consumePendingFailure(staleNow))
        assertNull("过期消费也清掉", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun 新鲜度边界_纯函数() {
        val ttl = ChatCalendarActionHandler.FAILURE_TTL_MILLIS
        assertTrue(ChatCalendarActionHandler.isFailureFresh(1000L, 1000L, ttl)) // now==recordedAt
        assertTrue(ChatCalendarActionHandler.isFailureFresh(1000L, 1000L + ttl, ttl)) // 恰好 TTL
        assertFalse(ChatCalendarActionHandler.isFailureFresh(1000L, 1000L + ttl + 1, ttl)) // 超 1ms
        assertFalse(ChatCalendarActionHandler.isFailureFresh(1000L, 999L, ttl)) // 钟漂(now<recordedAt)
    }

    // ── Agent 卷二 T1-4 & T2-1：循环内同步静默执行与范围查询不撞号合并 ──

    @Test
    fun t1_4_executeActionNow_createdDuplicateUpdatedDeleted() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        coEvery { conversationRepo.get("conv-123") } returns ConversationEntity(
            uuid = "conv-123", characterUuid = "char-1", title = "t", creationDate = 0L,
        )
        coEvery { characterRepo.get("char-1") } returns CharacterEntity(
            uuid = "char-1", name = "小雨", creationDate = 0L,
        )

        // 1) 创建成功
        coEvery { calendarWriter.createEvent(any(), any(), any(), any(), any(), any()) } returns CalendarCreateResult.CREATED
        val created = handler.executeActionNow(createEvent(title = "牙医", start = "2026-12-10T14:00:00"), zone)
        assertEquals(CalendarExecStatus.CREATED, created.status)
        assertEquals("牙医", created.title)
        assertTrue(created.dateDesc.contains("12月10日 14:00"))
        assertNotNull(handler.calendarToast.value)
        coVerify(exactly = 1) { notificationScheduler.refreshAllNotifications(any()) }

        // 2) 重复跳过：不弹 toast、不刷通知
        handler.dismissCalendarToast()
        coEvery { calendarWriter.createEvent(any(), any(), any(), any(), any(), any()) } returns CalendarCreateResult.SKIPPED_DUPLICATE
        val dup = handler.executeActionNow(createEvent(title = "牙医", start = "2026-12-10T14:00:00"), zone)
        assertEquals(CalendarExecStatus.SKIPPED_DUPLICATE, dup.status)
        assertNull(handler.calendarToast.value)
        coVerify(exactly = 1) { notificationScheduler.refreshAllNotifications(any()) }

        // 3) 修改成功
        handler.calendarEventRefMap = mapOf("#E1" to 501L)
        val updated = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "牙医复诊", ref = "#E1", startDate = "2026-12-11T15:00:00"),
            zone,
        )
        assertEquals(CalendarExecStatus.UPDATED, updated.status)
        assertEquals("牙医复诊", updated.title)
        coVerify(exactly = 1) { calendarWriter.updateEvent(501L, "牙医复诊", any(), any(), any(), any()) }

        // 4) 删除成功并同步清 ref 与快照
        handler.calendarEventSnapshots = mapOf("#E1" to CalendarReader.CalEvent("牙医复诊", 1L, 2L, null, 501L))
        val deleted = handler.executeActionNow(
            CalendarAction(CalendarActionType.DELETE_EVENT, title = "", ref = "#E1"),
            zone,
        )
        assertEquals(CalendarExecStatus.DELETED, deleted.status)
        assertEquals("牙医复诊", deleted.title)
        coVerify(exactly = 1) { calendarWriter.deleteEvent(501L) }
        assertFalse(handler.calendarEventRefMap.containsKey("#E1"))
        assertFalse(handler.calendarEventSnapshots.containsKey("#E1"))
    }

    @Test
    fun t1_4_executeActionNow_failuresNeverTouchErrorFlowOrPendingFailure() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        // 1) 时间解析失败
        val badTime = handler.executeActionNow(createEvent(title = "牙医", start = "不是时间"), zone)
        assertEquals(CalendarExecStatus.FAILED, badTime.status)
        assertTrue(badTime.reason.contains("ISO 8601"))

        // 2) ref 缺失
        val noRef = handler.executeActionNow(CalendarAction(CalendarActionType.DELETE_EVENT, title = "x", ref = null), zone)
        assertEquals(CalendarExecStatus.FAILED, noRef.status)
        assertTrue(noRef.reason.contains("list_events"))

        // 3) ref 未找到
        val missingRef = handler.executeActionNow(CalendarAction(CalendarActionType.UPDATE_EVENT, title = "x", ref = "#E9"), zone)
        assertEquals(CalendarExecStatus.FAILED, missingRef.status)
        assertTrue(missingRef.reason.contains("#E9"))

        // 4) 写入异常
        coEvery { calendarWriter.createEvent(any(), any(), any(), any(), any(), any()) } throws
            CalendarWriter.CalendarWriteException("未获得日历写入权限，请在系统设置中允许")
        val writeErr = handler.executeActionNow(createEvent(title = "牙医", start = "2026-12-10T14:00:00"), zone)
        assertEquals(CalendarExecStatus.FAILED, writeErr.status)
        assertTrue(writeErr.reason.contains("写入权限"))

        // 5) 提醒类不支持
        val rem = handler.executeActionNow(CalendarAction(CalendarActionType.CREATE_REMINDER, title = "吃药"), zone)
        assertEquals(CalendarExecStatus.FAILED, rem.status)
        assertTrue(rem.reason.contains("提醒事项"))

        assertNull("循环内失败绝不写 errorFlow", errorFlow.value)
        assertNull("循环内失败绝不写 pendingFailure", handler.consumePendingFailure(System.currentTimeMillis()))
    }

    @Test
    fun t2_1_queryEventsForAgent_mergesRefMapWithoutOverwritingAndSupportsExecuteAndConfirmCard() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val existingSnap = CalendarReader.CalEvent("早会", 1000L, 2000L, null, 101L)
        handler.calendarEventRefMap = mapOf("#E1" to 101L)
        handler.calendarEventSnapshots = mapOf("#E1" to existingSnap)

        val newSnap3 = CalendarReader.CalEvent("看牙", 3000L, 4000L, "口腔医院", 205L)
        val newSnap4 = CalendarReader.CalEvent("聚餐", 5000L, 6000L, null, 206L)
        val reader = mockk<CalendarReader>()
        coEvery {
            reader.listEventsForRange("2026-12-10", "2026-12-16", 100L, zone, mapOf("#E1" to 101L))
        } returns CalendarReader.ListRangeResult(
            status = CalendarReader.ListRangeStatus.EVENTS,
            startDate = "2026-12-10",
            endDate = "2026-12-16",
            upcoming = CalendarReader.UpcomingEvents(
                text = "[#E3] 看牙（...）\n[#E4] 聚餐（...）",
                eventRefMap = mapOf("#E3" to 205L, "#E4" to 206L),
                eventSnapshots = mapOf("#E3" to newSnap3, "#E4" to newSnap4),
            ),
            totalCount = 2,
            truncated = false,
        )

        val res = handler.queryEventsForAgent(reader, "2026-12-10", "2026-12-16", 100L, zone)
        assertEquals(CalendarReader.ListRangeStatus.EVENTS, res.status)
        assertEquals(mapOf("#E1" to 101L, "#E3" to 205L, "#E4" to 206L), handler.calendarEventRefMap)

        // 免确认路径：直接用 #E3 同步修改精准命中 205L
        val upd = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "看牙改期", ref = "#E3", startDate = "2026-12-12T10:00:00"),
            zone,
        )
        assertEquals(CalendarExecStatus.UPDATED, upd.status)
        coVerify(exactly = 1) { calendarWriter.updateEvent(205L, "看牙改期", any(), any(), any(), any()) }

        // 确认模式路径：用 #E4 入确认卡精准锁定 resolvedEventId=206L 与原日程快照
        handler.applyParsedCalendarActions(
            listOf(CalendarAction(CalendarActionType.DELETE_EVENT, title = "", ref = "#E4")),
            confirmOn,
        )
        val pending = handler.pendingCalendarActions.value.single()
        assertEquals(206L, pending.resolvedEventId)
        assertEquals("聚餐", pending.displayTitle)
    }

    @Test
    fun r1_hardening_guardsBlankCreateTitle_badUpdateDate_noopUpdate_andBracketedRefs() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        handler.calendarEventRefMap = mapOf("#E1" to 701L)
        handler.calendarEventSnapshots = mapOf("#E1" to CalendarReader.CalEvent("牙医", 1000L, 2000L, null, 701L))

        // 1) create_event 缺标题或坏结束时间 → FAILED 且绝不调用 createEvent
        val blankTitle = handler.executeActionNow(createEvent(title = "   ", start = "2026-12-10T14:00:00"), zone)
        assertEquals(CalendarExecStatus.FAILED, blankTitle.status)
        assertTrue(blankTitle.reason.contains("缺少事件标题"))
        val badEndCreate = handler.executeActionNow(
            CalendarAction(CalendarActionType.CREATE_EVENT, title = "聚餐", startDate = "2026-12-10T18:00:00", endDate = "晚上十点"),
            zone,
        )
        assertEquals(CalendarExecStatus.FAILED, badEndCreate.status)
        assertTrue(badEndCreate.reason.contains("结束时间"))
        coVerify(exactly = 0) { calendarWriter.createEvent(any(), any(), any(), any(), any(), any()) }

        // 2) update_event 传不可解析时间或全空字段 → FAILED（绝不静默 no-op 谎报 UPDATED）
        val badStartUpd = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "", ref = "#E1", startDate = "明天下午3点"),
            zone,
        )
        assertEquals(CalendarExecStatus.FAILED, badStartUpd.status)
        assertTrue(badStartUpd.reason.contains("开始时间"))
        val badEndUpd = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "", ref = "#E1", endDate = "五点半"),
            zone,
        )
        assertEquals(CalendarExecStatus.FAILED, badEndUpd.status)
        assertTrue(badEndUpd.reason.contains("结束时间"))
        val noopUpd = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "   ", ref = "#E1"),
            zone,
        )
        assertEquals(CalendarExecStatus.FAILED, noopUpd.status)
        assertTrue(noopUpd.reason.contains("需要修改的字段"))
        coVerify(exactly = 0) { calendarWriter.updateEvent(any(), any(), any(), any(), any(), any()) }

        // 3) 兼容模型传 "[#E1]" / "E1" 形式 ref，并在删除后准确清除映射
        val bracketUpd = handler.executeActionNow(
            CalendarAction(CalendarActionType.UPDATE_EVENT, title = "牙医复诊", ref = "[#E1]"),
            zone,
        )
        assertEquals(CalendarExecStatus.UPDATED, bracketUpd.status)
        coVerify(exactly = 1) { calendarWriter.updateEvent(701L, "牙医复诊", null, null, null, null) }

        val bareDel = handler.executeActionNow(
            CalendarAction(CalendarActionType.DELETE_EVENT, title = "", ref = "E1"),
            zone,
        )
        assertEquals(CalendarExecStatus.DELETED, bareDel.status)
        coVerify(exactly = 1) { calendarWriter.deleteEvent(701L) }
        assertFalse(handler.calendarEventRefMap.containsKey("#E1"))
        assertFalse(handler.calendarEventSnapshots.containsKey("#E1"))
        assertNull("循环内失败仍绝不污染 errorFlow", errorFlow.value)
    }
}
