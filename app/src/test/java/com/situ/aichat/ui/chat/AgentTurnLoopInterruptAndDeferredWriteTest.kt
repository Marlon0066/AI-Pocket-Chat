package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.model.ThinkingBudgetLevel
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.offline.OfflineMeetingActionType
import com.situ.aichat.offline.OfflineMeetingService
import com.situ.aichat.offline.ToolCallActionExtractor
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import com.situ.aichat.tooling.agent.AgentRecallTools
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-2（图纸 §7 / E9）：
 * 1. 中间只读步混调写工具（`search_past_chat` + `record_promise`）时，写工具暂存并在最终回复返回后统一交付；
 * 2. 并行只读查询期间发生用户 3 点打断（协程取消）时，子协程立即取消且重抛 `CancellationException`。
 */
class AgentTurnLoopInterruptAndDeferredWriteTest {

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://api.example.com/v1",
        modelName = "gpt-4o",
        thinkingBudgetLevel = ThinkingBudgetLevel.AUTO,
        isThinkingModel = false,
        maxOutputLength = MaxOutputLength.AUTO,
        toolCallingEnabled = true,
        visionEnabled = true,
    )

    @Test fun deferred_write_calls_from_intermediate_read_step_are_returned_at_final_turn() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = false)
        var step = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            if (step++ == 0) {
                flow {
                    emit(StreamToken.Content("我查查并顺便记一下"))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "r1", "search_past_chat", """{"query":"看展"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "w1", "record_promise", """{"content":"周六一起去看展","evidence":"周六去看展"}""")))
                }
            } else {
                flowOf(StreamToken.Content("查到啦，周六我们一起去那个美术馆！"))
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n上次聊过当代美术馆"

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "周六还去之前说的展吗")),
                config = config,
                tools = tools,
                temperature = 0.8,
                sessionKey = "conv-1",
                characterUuid = "char-a",
                userName = "小满",
                characterName = "阿川",
                activeWindowUuids = emptySet(),
                calendarNeedsConfirmation = true,
                inOfflineMode = false,
                buildFallback = { emptyList() },
            ),
        )

        assertEquals("查到啦，周六我们一起去那个美术馆！", out.text)
        assertEquals(1, out.agentLookupSteps)
        assertEquals(listOf("record_promise"), out.writeCalls.map { it.name })
        assertEquals(listOf("search_past_chat", "record_promise"), out.allObservedCalls.map { it.name })
    }

    @Test fun cancellation_during_parallel_read_cancels_child_and_rethrows_cancellation_exception() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = true)
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flow {
            emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "r1", "search_past_chat", """{"query":"咖啡"}""")))
            emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "r2", "view_image", """{"image_id":"#img_a1b2c3","question":"杯子颜色"}""")))
        }

        val enteredSearch = CompletableDeferred<Unit>()
        val searchCancelled = CompletableDeferred<Boolean>()
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } coAnswers {
            enteredSearch.complete(Unit)
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                searchCancelled.complete(true)
                throw e
            }
        }
        coEvery { imageSvc.viewImage(any(), any(), any()) } coAnswers { awaitCancellation() }

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        var caughtCancel = false
        val job = launch {
            try {
                loop.run(
                    AgentTurnLoop.Request(
                        initialMessages = listOf(ChatMessageDto(role = "user", content = "帮我查查")),
                        config = config,
                        tools = tools,
                        temperature = 0.8,
                        sessionKey = "conv-1",
                        characterUuid = "char-a",
                        userName = "小满",
                        characterName = "阿川",
                        activeWindowUuids = emptySet(),
                        calendarNeedsConfirmation = true,
                        inOfflineMode = false,
                        buildFallback = { emptyList() },
                    ),
                )
            } catch (e: CancellationException) {
                caughtCancel = true
                throw e
            }
        }

        enteredSearch.await()
        job.cancel()
        job.join()

        assertTrue("并行检索子协程必须响应取消", searchCancelled.await())
        assertTrue("AgentTurnLoop 必须重抛 CancellationException", caughtCancel)
    }

    @Test fun offline_mode_blocks_hallucinated_view_image_both_alone_and_alongside_search() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        // 线下见面（即使硬闸期）恒发 end_offline_meeting + search_past_chat + get_life_context（绝不下发 view_image）
        val offlineTools = buildChatToolDefinitions(
            includeCalendarTool = false, canInitiateOffline = false, allowEndMeeting = false,
            offlineMeeting = true, agentHistoryRecallEnabled = true, agentCanViewImage = true,
        )
        assertEquals(listOf("end_offline_meeting", "search_past_chat", "get_life_context"), offlineTools.map { it.function.name })

        // 1) 模型在线下仅幻觉调用 view_image → 绝不执行、绝不进多步循环
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flow {
            emit(StreamToken.Content("我看看那张照片"))
            emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "hallucinated-1", "view_image", """{"image_id":"#img_a1b2c3","question":"细节"}""")))
        }
        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        val soloOut = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "那张照片还记得吗")),
                config = config, tools = offlineTools, temperature = 0.8, sessionKey = "conv-off",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() },
            ),
        )
        assertEquals(0, soloOut.agentLookupSteps)
        assertTrue("幻觉只读工具绝不混入写工具表", soloOut.writeCalls.isEmpty())
        coVerify(exactly = 0) { imageSvc.viewImage(any(), any(), any()) }

        // 2) 同一步同时调用合法 search_past_chat + 幻觉 view_image → 前者执行、后者拒绝且保留协议对称
        var stepIdx = 0
        val capturedMsgs = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedMsgs.add(firstArg())
            if (stepIdx++ == 0) {
                flow {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "r-ok", "search_past_chat", """{"query":"咖啡"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "r-ban", "view_image", """{"image_id":"#img_a1b2c3","question":"细节"}""")))
                }
            } else {
                flowOf(StreamToken.Content("记得当时在街角那家咖啡馆呀。"))
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n小满：街角咖啡馆"

        val mixedOut = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "上次去哪喝咖啡")),
                config = config, tools = offlineTools, temperature = 0.8, sessionKey = "conv-off",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() },
            ),
        )
        assertEquals(1, mixedOut.agentLookupSteps)
        assertEquals("记得当时在街角那家咖啡馆呀。", mixedOut.text)
        coVerify(exactly = 0) { imageSvc.viewImage(any(), any(), any()) }
        val step1Tools = capturedMsgs[1].filter { it.role == "tool" }
        assertEquals(listOf("r-ok", "r-ban"), step1Tools.map { it.toolCallId })
        assertTrue("被拦截工具须回协议对称拒绝提示", step1Tools[1].content.orEmpty().contains("当前场景不支持"))
    }

    @Test fun cross_step_synthetic_call_ids_are_disambiguated_and_preserve_all_write_calls() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        val tools = buildChatToolDefinitions(true, false, agentHistoryRecallEnabled = true, agentCanViewImage = false)
        var stepIdx = 0
        val sentMessages = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            sentMessages.add(firstArg())
            when (stepIdx++) {
                0 -> flow {
                    // 省略 id（兼容网关场景）→ ToolCallAccumulator 生成合成 id tool_call_0 / tool_call_1
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, null, "record_promise", """{"content":"周六看展","evidence":"周六看展"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, null, "search_past_chat", """{"query":"美术馆"}""")))
                }
                else -> flow {
                    // 第 2 步也省略 id，index=0 再次生成 tool_call_0；不得撞键吞掉前步的 record_promise！
                    emit(StreamToken.Content("记好啦，也帮你加进日程了！"))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, null, "calendar_action", """{"action":"create","type":"event","title":"看展"}""")))
                }
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n上次聊过当代美术馆"

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "周六看展记一下并加日程")),
                config = config, tools = tools, temperature = 0.8, sessionKey = "conv-id",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = false,
                buildFallback = { emptyList() },
            ),
        )
        assertEquals(listOf("record_promise", "calendar_action"), out.writeCalls.map { it.name })
        assertEquals("跨步重复合成 id 必须去重唯一化", 2, out.writeCalls.map { it.id }.toSet().size)
    }

    @Test fun no_write_tools_sets_tool_choice_none_at_step_limit_and_forces_wrap_up_if_ignored() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        // 仅下发只读工具（无任何写工具）以验证上限时 tool_choice="none"
        val readOnlyTools = listOf(AgentRecallTools.searchPastChatDefinition)
        val capturedToolChoices = mutableListOf<String?>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedToolChoices.add(arg(12))
            // 故意第 0/1/2 步都顽固只发 search_past_chat 且无正文，验证上限强收口
            flow {
                emit(StreamToken.ToolCallDelta(ToolCallChunk(0, null, "search_past_chat", """{"query":"往事"}""")))
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n那年冬天一起看雪"
        coEvery {
            llmClient.completion(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), toolChoice = "none")
        } returns "记得那年冬天我们一起看雪呀。"

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "还记得看雪吗")),
                config = config, tools = readOnlyTools, temperature = 0.8, sessionKey = "conv-wrap",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() },
            ),
        )
        assertEquals(listOf(null, null, null, null, "none"), capturedToolChoices)
        assertTrue(out.usedTextFollowUp)
        assertEquals(AgentTurnLoop.MAX_AGENT_STEPS, out.agentLookupSteps)
        assertEquals("记得那年冬天我们一起看雪呀。", out.text)
        assertFalse(out.fellBackToPlainText)
    }

    @Test fun single_step_over_max_action_calls_returns_limit_note_and_cancellation_rethrows() = runTest {
        val llmClient = mockk<LlmClient>()
        val tools = buildChatToolDefinitions(true, false)
        val executedIds = mutableListOf<String>()
        val bridge = object : AgentTurnActionBridge {
            override fun shouldExecuteInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, step: Int, hasOtherExecutableInStep: Boolean) = true
            override suspend fun executeInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, stepProse: String): InLoopToolOutcome {
                executedIds.add(call.id)
                return InLoopToolOutcome("已执行 ${call.id}", requiresNextStep = true)
            }
            override val executedCalendarCallsCount = 0
            override val executedSilentActionCount = 0
            override val handledPromiseCallsCount = 0
            override val hasExecutedAnyAction = true
        }
        val sentMsgs = mutableListOf<List<ChatMessageDto>>()
        var step = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            sentMsgs.add(firstArg())
            if (step++ == 0) {
                flow {
                    for (i in 0..4) {
                        emit(StreamToken.ToolCallDelta(ToolCallChunk(i, "a$i", "calendar_action", """{"action":"list_events"}""")))
                    }
                }
            } else {
                flowOf(StreamToken.Content("查好了。"))
            }
        }
        val loop = AgentTurnLoop(llmClient, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "帮我查5个日期段")),
                config = config, tools = tools, temperature = 0.7, sessionKey = "conv-cap",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = false, inOfflineMode = false,
                buildFallback = { emptyList() }, actionBridge = bridge,
            ),
        )
        assertEquals("查好了。", out.text)
        assertEquals(listOf("a0", "a1", "a2", "a3"), executedIds)
        val fifthToolMsg = sentMsgs[1].first { it.role == "tool" && it.toolCallId == "a4" }
        assertTrue(fifthToolMsg.content.orEmpty().contains("已达单步动作工具调用上限"))

        // 取消异常必须立即重抛不吞
        val cancelBridge = object : AgentTurnActionBridge {
            override fun shouldExecuteInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, step: Int, hasOtherExecutableInStep: Boolean) = true
            override suspend fun executeInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, stepProse: String): InLoopToolOutcome {
                throw CancellationException("user interrupted")
            }
            override val executedCalendarCallsCount = 0
            override val executedSilentActionCount = 0
            override val handledPromiseCallsCount = 0
            override val hasExecutedAnyAction = false
        }
        val llmClient2 = mockk<LlmClient>()
        every {
            llmClient2.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flow {
            emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c0", "calendar_action", """{"action":"list_events"}""")))
        }
        var cancelled = false
        try {
            AgentTurnLoop(llmClient2, mockk<AgentChatSearchService>(), mockk<AgentImageViewService>(), ToolRejectionMemory()).run(
                AgentTurnLoop.Request(
                    initialMessages = listOf(ChatMessageDto(role = "user", content = "查日历")),
                    config = config, tools = tools, temperature = 0.7, sessionKey = "conv-cancel",
                    characterUuid = "char-a", userName = "小满", characterName = "阿川",
                    activeWindowUuids = emptySet(), calendarNeedsConfirmation = false, inOfflineMode = false,
                    buildFallback = { emptyList() }, actionBridge = cancelBridge,
                ),
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("循环内动作遇 CancellationException 必须重抛", cancelled)
    }

    @Test fun offline_end_hold_returns_honest_followUp_and_dispatcher_blocks_end_card() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        val offlineTools = buildChatToolDefinitions(
            includeCalendarTool = false, canInitiateOffline = false, allowEndMeeting = false,
            offlineMeeting = true, agentHistoryRecallEnabled = true, agentCanViewImage = false,
        )
        assertEquals(listOf("end_offline_meeting", "search_past_chat", "get_life_context"), offlineTools.map { it.function.name })

        // 1) 中间只读步混调被硬闸的 end_offline_meeting → role=tool 必须回喂诚实延续文案而非「结束见面卡片已发送」
        var stepIdx = 0
        val capturedStepMsgs = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedStepMsgs.add(firstArg())
            if (stepIdx++ == 0) {
                flow {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "r1", "search_past_chat", """{"query":"甜品"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "e1", "end_offline_meeting", """{"final_mood":"warm"}""")))
                }
            } else {
                flowOf(StreamToken.Content("[对话]那我们再坐一会儿，喝完这杯热可可。[/对话]"))
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n喜欢热可可"

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "再待一会儿嘛")),
                config = config, tools = offlineTools, temperature = 0.8, sessionKey = "conv-hold",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() }, allowEndMeeting = false,
            ),
        )
        val toolFeedback = capturedStepMsgs[1].first { it.role == "tool" && it.toolCallId == "e1" }.content.orEmpty()
        assertEquals(END_MEETING_HELD_FOLLOW_UP_TEXT, toolFeedback)

        // 2) 提取层按 allowEndMeeting=false 丢弃 END_MEETING；单独补写也回喂诚实延续文案
        val extracted = ToolCallActionExtractor.parseOfflineActions(out.writeCalls, allowSuggestions = false, allowEndMeeting = false)
        assertFalse(extracted.parsingFailed)
        assertTrue(extracted.actions.isEmpty())
        val followUpMsgs = buildToolCallFollowUpMessages(
            originalMessages = out.lastStepMessages,
            completedCalls = out.writeCalls,
            calendarNeedsConfirmation = true,
            reasoningContent = null,
            allowEndMeeting = false,
        )
        assertEquals(END_MEETING_HELD_FOLLOW_UP_TEXT, followUpMsgs.last { it.role == "tool" }.content)

        // 3) 派发层（ChatTurnActionDispatcher）即便被直传 END_MEETING，holdTurns>0 仍零发结束卡
        val convoRepo = mockk<ConversationRepository>()
        val calHandler = mockk<ChatCalendarActionHandler>(relaxed = true)
        val offlineSvc = mockk<OfflineMeetingService>(relaxed = true)
        coEvery { convoRepo.get("conv-hold") } returns ConversationEntity(
            uuid = "conv-hold", title = "t", characterUuid = "char-a", creationDate = 0L,
            isInOfflineMode = true, offlineEndHoldTurns = 3,
        )
        val dispatcher = ChatTurnActionDispatcher("conv-hold", convoRepo, calHandler, offlineSvc)
        val dispatchOutcome = dispatcher.dispatch(
            calendarActions = emptyList(),
            offlineActions = listOf(OfflineMeetingAction(OfflineMeetingActionType.END_MEETING, finalMood = "warm")),
            settings = AppSettings(),
            isOffline = true,
        )
        assertEquals(0, dispatchOutcome.executedEndCount)
        coVerify(exactly = 0) { offlineSvc.handleEndMeeting(any(), any(), any(), any()) }
    }

    @Test fun r1_hardening_blocksUnsentHallucinatedActionTools_andIsolatesBridgeRuntimeException() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()

        // 1) 线下模式仅下发 end_offline_meeting + search_past_chat；模型混调幻觉 calendar_action → 不入 writeCalls、回喂不支持文案
        val offlineTools = buildChatToolDefinitions(
            includeCalendarTool = false, canInitiateOffline = false, allowEndMeeting = true,
            offlineMeeting = true, agentHistoryRecallEnabled = true, agentCanViewImage = false,
        )
        var stepIdx = 0
        val capturedStepMsgs = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedStepMsgs.add(firstArg())
            if (stepIdx++ == 0) {
                flow {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "r1", "search_past_chat", """{"query":"咖啡"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "h1", "calendar_action", """{"action":"create_event","title":"看展","startDate":"2026-12-10T10:00"}""")))
                }
            } else {
                flowOf(StreamToken.Content("[对话]记得你喜欢燕麦拿铁。[/对话]"))
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n喜欢燕麦拿铁"

        val out1 = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory()).run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "我上次喝的啥")),
                config = config, tools = offlineTools, temperature = 0.8, sessionKey = "conv-off-h",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() },
            ),
        )
        assertTrue("未下发的幻觉动作工具绝不可泄漏进 writeCalls", out1.writeCalls.isEmpty())
        val h1Feedback = capturedStepMsgs[1].first { it.role == "tool" && it.toolCallId == "h1" }.content.orEmpty()
        assertTrue("未下发工具必须回喂不支持文案，绝不谎称将确认/执行：$h1Feedback", h1Feedback.contains("当前场景不支持"))

        // 2) 循环内动作桥抛非取消 RuntimeException → 优雅降级回喂错误提示，不炸整轮聊天
        val boomBridge = object : AgentTurnActionBridge {
            override fun shouldExecuteInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, step: Int, hasOtherExecutableInStep: Boolean) = true
            override suspend fun executeInLoop(call: com.situ.aichat.data.remote.llm.CompletedToolCall, stepProse: String): InLoopToolOutcome {
                throw IllegalStateException("OEM calendar provider crashed")
            }
            override val executedCalendarCallsCount = 0
            override val executedSilentActionCount = 0
            override val handledPromiseCallsCount = 0
            override val hasExecutedAnyAction = true
        }
        val llmClient2 = mockk<LlmClient>()
        val boomStepMsgs = mutableListOf<List<ChatMessageDto>>()
        var boomStep = 0
        every {
            llmClient2.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            boomStepMsgs.add(firstArg())
            if (boomStep++ == 0) {
                flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "b1", "calendar_action", """{"action":"list_events"}""")))
            } else {
                flowOf(StreamToken.Content("刚刚没连上手机日历，你直接告诉我时间就好～"))
            }
        }
        val onlineTools = buildChatToolDefinitions(includeCalendarTool = true, canInitiateOffline = false)
        val out2 = AgentTurnLoop(llmClient2, searchSvc, imageSvc, ToolRejectionMemory()).run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "查下我周六日程")),
                config = config, tools = onlineTools, temperature = 0.7, sessionKey = "conv-boom",
                characterUuid = "char-a", userName = "小满", characterName = "阿川",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = false, inOfflineMode = false,
                buildFallback = { emptyList() }, actionBridge = boomBridge,
            ),
        )
        assertEquals("刚刚没连上手机日历，你直接告诉我时间就好～", out2.text)
        val b1Feedback = boomStepMsgs[1].first { it.role == "tool" && it.toolCallId == "b1" }.content.orEmpty()
        assertTrue(b1Feedback.contains("暂时失败"))
    }
}
