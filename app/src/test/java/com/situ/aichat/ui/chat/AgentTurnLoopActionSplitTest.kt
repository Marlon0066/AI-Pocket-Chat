package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.PromiseEntity
import com.situ.aichat.data.local.entity.PromiseSource
import com.situ.aichat.data.local.entity.PromiseStatus
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.model.ThinkingBudgetLevel
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T2-4（Agent 卷二 §7 / E3 / E5 / E6 / E7 / E9）：
 * 1. `list_events` → `create_event`（免确认，含失败自纠/成功/重复跳过）→ 最终回复多步闭环；
 * 2. `list_events` → `update_event`（确认模式，B 类保留在 `writeCalls`）；
 * 3. `record_promise` 同步带正文成功直接 1 步收官（0 额外 LLM 调用）vs 被拒自动进下一步。
 */
class AgentTurnLoopActionSplitTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://api.example.com/v1",
        modelName = "gpt-4o",
        thinkingBudgetLevel = ThinkingBudgetLevel.AUTO,
        isThinkingModel = false,
        maxOutputLength = MaxOutputLength.AUTO,
        toolCallingEnabled = true,
        visionEnabled = false,
    )
    private val history = listOf(
        MessageEntity(messageUUID = "m1", conversationUuid = "conv-1", roleRaw = "user", content = "周六一起去看展吧", timestamp = 1L),
    )

    private fun req(
        calendarNeedsConfirmation: Boolean,
        bridge: AgentTurnActionBridge,
    ) = AgentTurnLoop.Request(
        initialMessages = listOf(ChatMessageDto(role = "user", content = "帮我查查下周日程然后安排一下")),
        config = config,
        tools = buildChatToolDefinitions(includeCalendarTool = true, canInitiateOffline = false),
        temperature = 0.7,
        sessionKey = "conv-1",
        characterUuid = "char-a",
        userName = "小满",
        characterName = "阿川",
        activeWindowUuids = emptySet(),
        calendarNeedsConfirmation = calendarNeedsConfirmation,
        inOfflineMode = false,
        buildFallback = { emptyList() },
        actionBridge = bridge,
    )

    @Test fun listEvents_then_silentCreateWithRetry_closesThreeStepReActLoop() = runTest {
        val llmClient = mockk<LlmClient>()
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val calReader = mockk<CalendarReader>(relaxed = true)
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)

        coEvery { calHandler.queryEventsForAgent(any(), any(), any(), any(), any()) } returns CalendarReader.ListRangeResult(
            CalendarReader.ListRangeStatus.EVENTS, "2026-12-10", "2026-12-16",
            CalendarReader.UpcomingEvents("[#E3] 周会（12月10日 10:00~11:00）", mapOf("#E3" to 301L)),
            totalCount = 1, truncated = false,
        )
        coEvery { calHandler.executeActionNow(any(), any()) } returnsMany listOf(
            CalendarExecResult(CalendarExecStatus.FAILED, "看牙", reason = "无法解析事件开始时间"),
            CalendarExecResult(CalendarExecStatus.CREATED, "看牙", "12月10日 14:00"),
        )

        val sentMsgs = mutableListOf<List<ChatMessageDto>>()
        var step = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            sentMsgs.add(firstArg())
            when (step++) {
                0 -> flow { emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c1", "calendar_action", """{"action":"list_events","date_from":"2026-12-10","date_to":"2026-12-16"}"""))) }
                1 -> flow { emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c2", "calendar_action", """{"action":"create_event","title":"看牙","startDate":"明天下午"}"""))) }
                2 -> flow { emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c3", "calendar_action", """{"action":"create_event","title":"看牙","startDate":"2026-12-10T14:00:00"}"""))) }
                else -> flowOf(StreamToken.Content("已经帮你把 12 月 10 日下午两点的看牙加进手机日历啦，和上午的周会不冲突。"))
            }
        }

        val bridge = DefaultAgentTurnActionBridge(
            calHandler, calReader, promiseHandler, history, emptyList(), "char-a",
            inOfflineMode = false, calendarIntegrationEnabled = true, calendarNeedsConfirmation = false,
            nowMillis = 100L, zone = zone,
        )
        val out = AgentTurnLoop(llmClient, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory())
            .run(req(calendarNeedsConfirmation = false, bridge = bridge))

        assertEquals(3, out.agentLookupSteps)
        assertTrue("免确认日历写全部循环内完成，writeCalls 为空防回合末重复派发", out.writeCalls.isEmpty())
        assertTrue(out.text.contains("看牙加进手机日历"))
        assertTrue(sentMsgs[1].last { it.role == "tool" }.content.orEmpty().contains("[#E3] 周会"))
        assertTrue(sentMsgs[2].last { it.role == "tool" }.content.orEmpty().contains("日历操作未能执行"))
        assertTrue(sentMsgs[3].last { it.role == "tool" }.content.orEmpty().contains("已成功创建日历事件：「看牙」"))
        assertEquals(3, bridge.executedCalendarCallsCount)
        assertEquals(1, bridge.executedSilentActionCount)
    }

    @Test fun confirmMode_listEventsInLoop_and_updateEventDeferredAsCard() = runTest {
        val llmClient = mockk<LlmClient>()
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val calReader = mockk<CalendarReader>(relaxed = true)
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)

        coEvery { calHandler.queryEventsForAgent(any(), any(), any(), any(), any()) } returns CalendarReader.ListRangeResult(
            CalendarReader.ListRangeStatus.EVENTS, "2026-12-10", "2026-12-16",
            CalendarReader.UpcomingEvents("[#E3] 看牙（12月10日 14:00~15:00）", mapOf("#E3" to 305L)),
            totalCount = 1, truncated = false,
        )

        var step = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            if (step++ == 0) {
                flow { emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c1", "calendar_action", """{"action":"list_events"}"""))) }
            } else {
                flow {
                    emit(StreamToken.Content("查到了 10 号的看牙，我把改期确认卡发你，点一下确认就行～"))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c2", "calendar_action", """{"action":"update_event","ref":"#E3","title":"看牙","startDate":"2026-12-11T15:00:00"}""")))
                }
            }
        }

        val bridge = DefaultAgentTurnActionBridge(
            calHandler, calReader, promiseHandler, history, emptyList(), "char-a",
            inOfflineMode = false, calendarIntegrationEnabled = true, calendarNeedsConfirmation = true,
            nowMillis = 100L, zone = zone,
        )
        val out = AgentTurnLoop(llmClient, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory())
            .run(req(calendarNeedsConfirmation = true, bridge = bridge))

        assertEquals(1, out.agentLookupSteps)
        assertEquals(listOf("calendar_action"), out.writeCalls.map { it.name })
        assertTrue(out.writeCalls.single().arguments.contains("#E3"))
        assertEquals(1, bridge.executedCalendarCallsCount)
    }

    @Test fun promiseWithVisibleProse_exitsInOneCall_whileRejectedPromiseContinuesToNextStep() = runTest {
        val llmClient = mockk<LlmClient>()
        val promiseHandler = mockk<ChatPromiseToolHandler>(relaxed = true)
        val saved = PromiseEntity(
            uuid = "p1", characterUuid = "char-a", content = "周六一起去看展", statusRaw = PromiseStatus.OPEN,
            dueAtMillis = null, sourceRaw = PromiseSource.CHAT, createdAtMillis = 0L, updatedAtMillis = 0L,
        )

        // 1) 成功落库且同步带可见正文 → 零额外 LLM 调用直接收官
        coEvery { promiseHandler.executeSingleInLoop(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            PromiseExecResult(PromiseExecStatus.RECORDED, entity = saved)
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flow {
            emit(StreamToken.Content("好呀，周六一起去看展，说定啦！"))
            emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "p1", "record_promise", """{"content":"周六一起去看展","evidence":"周六一起去看展吧"}""")))
        }

        val bridge1 = DefaultAgentTurnActionBridge(
            mockk(relaxed = true), mockk(relaxed = true), promiseHandler, history, emptyList(), "char-a",
            inOfflineMode = false, calendarIntegrationEnabled = true, calendarNeedsConfirmation = true,
            nowMillis = 100L, zone = zone,
        )
        val out1 = AgentTurnLoop(llmClient, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory())
            .run(req(calendarNeedsConfirmation = true, bridge = bridge1))
        assertEquals("好呀，周六一起去看展，说定啦！", out1.text)
        assertEquals(0, out1.agentLookupSteps)
        assertTrue(out1.writeCalls.isEmpty())
        verify(exactly = 1) { llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }

        // 2) 被拒绝（如金额守卫）→ requiresNextStep=true，即使同步带文字也自动进下一步消化拒绝原因
        val llmClient2 = mockk<LlmClient>()
        coEvery { promiseHandler.executeSingleInLoop(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            PromiseExecResult(PromiseExecStatus.REJECTED, reason = "涉及红包、转账或金额的事项不记作约定，本次未记入。")
        var callCount = 0
        every {
            llmClient2.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            if (callCount++ == 0) {
                flow {
                    emit(StreamToken.Content("过渡文字"))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "p2", "record_promise", """{"content":"发200元红包","evidence":"周六一起去看展吧"}""")))
                }
            } else {
                flowOf(StreamToken.Content("好啦，这事我记在心里啦。"))
            }
        }
        val bridge2 = DefaultAgentTurnActionBridge(
            mockk(relaxed = true), mockk(relaxed = true), promiseHandler, history, emptyList(), "char-a",
            inOfflineMode = false, calendarIntegrationEnabled = true, calendarNeedsConfirmation = true,
            nowMillis = 100L, zone = zone,
        )
        val out2 = AgentTurnLoop(llmClient2, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory())
            .run(req(calendarNeedsConfirmation = true, bridge = bridge2))
        assertEquals(1, out2.agentLookupSteps)
        assertEquals("好啦，这事我记在心里啦。", out2.text)
    }
}
