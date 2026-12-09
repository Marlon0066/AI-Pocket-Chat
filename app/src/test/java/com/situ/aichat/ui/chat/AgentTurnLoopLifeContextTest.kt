package com.situ.aichat.ui.chat

import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import com.situ.aichat.tooling.agent.AgentLifeContextService
import com.situ.aichat.tooling.agent.AgentLifeTopic
import com.situ.aichat.tooling.agent.GetLifeContextArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-1（卷三 §7 / E9）：
 * 验证 `AgentTurnLoop` 对 `get_life_context` 的并行执行（与 `search_past_chat` 同一步合并回喂）、
 * 线下允许 `get_life_context` 且仍拦截 `view_image`、非法参数校验、超时降级、异常隔离与 `CancellationException` 立即重抛。
 */
class AgentTurnLoopLifeContextTest {

    private val config = ApiConfigValues(
        providerType = ApiProviderType.ANTHROPIC,
        apiKey = "k",
        baseUrl = "https://example.com/v1",
        modelName = "gpt-4o",
    )

    private val fixedNow = 1_796_712_000_000L

    @Test fun parallel_search_and_life_context_merge_results_into_next_step() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val lifeSvc = mockk<AgentLifeContextService>()

        coEvery { searchSvc.search("c1", "小明", "林夕", any(), any(), any()) } returns "命中：上次一起买猫粮"
        coEvery {
            lifeSvc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.PET, null, 5), false, fixedNow, any())
        } returns "[宠物状态]\n团子现在吃得饱饱的"

        val tools = buildChatToolDefinitions(
            includeCalendarTool = true, canInitiateOffline = true,
            agentHistoryRecallEnabled = true, agentCanViewImage = true,
        )
        var step = 0
        val capturedSteps = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedSteps.add(firstArg())
            if (step++ == 0) {
                flow {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c-search", "search_past_chat", """{"query":"猫粮"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "c-life", "get_life_context", """{"topic":"pet"}""")))
                }
            } else {
                flowOf(StreamToken.Content("团子刚刚吃饱啦，上次买的猫粮它超爱吃！"))
            }
        }

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, lifeSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "团子今天乖不乖？")),
                config = config, tools = tools, temperature = 0.7, sessionKey = "s1",
                characterUuid = "c1", userName = "小明", characterName = "林夕",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = false,
                buildFallback = { emptyList() }, nowMillis = fixedNow,
            ),
        )

        assertEquals("团子刚刚吃饱啦，上次买的猫粮它超爱吃！", out.text)
        assertEquals(1, out.agentLookupSteps)
        val step2ToolMsgs = capturedSteps[1].filter { it.role == "tool" }
        assertEquals(2, step2ToolMsgs.size)
        assertTrue(step2ToolMsgs.any { it.toolCallId == "c-search" && it.content.orEmpty().contains("上次一起买猫粮") })
        assertTrue(step2ToolMsgs.any { it.toolCallId == "c-life" && it.content.orEmpty().contains("团子现在吃得饱饱的") })
    }

    @Test fun offline_allows_life_context_while_still_blocking_view_image() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val lifeSvc = mockk<AgentLifeContextService>()

        coEvery {
            lifeSvc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.SCHEDULE, null, 5), true, fixedNow, any())
        } returns "（当前正处于线下见面中…）\n【你今天完整的日程】"

        val offlineTools = buildChatToolDefinitions(
            includeCalendarTool = true, canInitiateOffline = true,
            offlineMeeting = true, agentHistoryRecallEnabled = true, agentCanViewImage = true,
        )
        assertEquals(listOf("end_offline_meeting", "search_past_chat", "get_life_context"), offlineTools.map { it.function.name })

        var step = 0
        val capturedSteps = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedSteps.add(firstArg())
            if (step++ == 0) {
                flow {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c-life", "get_life_context", """{"topic":"schedule"}""")))
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(1, "c-img", "view_image", """{"image_id":"#img_123456","question":"细节"}""")))
                }
            } else {
                flowOf(StreamToken.Content("我们难得见一次面，先别想晚上的事啦。"))
            }
        }

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, lifeSvc, ToolRejectionMemory())
        val out = loop.run(
            AgentTurnLoop.Request(
                initialMessages = listOf(ChatMessageDto(role = "user", content = "你今天本来打算干嘛？")),
                config = config, tools = offlineTools, temperature = 0.7, sessionKey = "s-off",
                characterUuid = "c1", userName = "小明", characterName = "林夕",
                activeWindowUuids = emptySet(), calendarNeedsConfirmation = true, inOfflineMode = true,
                buildFallback = { emptyList() }, nowMillis = fixedNow,
            ),
        )

        assertEquals("我们难得见一次面，先别想晚上的事啦。", out.text)
        coVerify(exactly = 1) { lifeSvc.query("c1", "小明", "林夕", any(), true, fixedNow, any()) }
        coVerify(exactly = 0) { imageSvc.viewImage(any(), any(), any()) }
        val blockedMsg = capturedSteps[1].first { it.toolCallId == "c-img" }
        assertTrue(blockedMsg.content.orEmpty().contains("当前场景不支持此工具"))
    }

    @Test fun timeout_runtime_exception_and_cancellation_behave_per_spec() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val lifeSvc = mockk<AgentLifeContextService>()
        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = false)

        // 1) 超时 → TIMEOUT_FALLBACK
        coEvery { lifeSvc.query(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            delay(AgentLifeContextService.LIFE_CONTEXT_TIMEOUT_MS + 500L)
            "late"
        }
        var step = 0
        val capturedTimeout = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedTimeout.add(firstArg())
            if (step++ == 0) flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "t1", "get_life_context", """{"topic":"gifts"}""")))
            else flowOf(StreamToken.Content("一时没想起来，不过我一直记着你的心意。"))
        }
        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, lifeSvc, ToolRejectionMemory())
        loop.run(
            AgentTurnLoop.Request(
                listOf(ChatMessageDto(role = "user", content = "我送过你什么")), config, tools, 0.7, "s1",
                "c1", "小明", "林夕", emptySet(), true, false, { emptyList() }, nowMillis = fixedNow,
            ),
        )
        assertEquals(AgentLifeContextService.TIMEOUT_FALLBACK, capturedTimeout[1].first { it.toolCallId == "t1" }.content)

        // 2) 非取消异常 → UNAVAILABLE_FALLBACK，绝不炸回合
        coEvery { lifeSvc.query(any(), any(), any(), any(), any(), any(), any()) } throws IllegalStateException("db error")
        step = 0
        val capturedErr = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedErr.add(firstArg())
            if (step++ == 0) flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "e1", "get_life_context", """{"topic":"economy"}""")))
            else flowOf(StreamToken.Content("最近还好啦，没怎么乱花钱。"))
        }
        val errOut = loop.run(
            AgentTurnLoop.Request(
                listOf(ChatMessageDto(role = "user", content = "最近手头紧不紧")), config, tools, 0.7, "s1",
                "c1", "小明", "林夕", emptySet(), true, false, { emptyList() }, nowMillis = fixedNow,
            ),
        )
        assertEquals("最近还好啦，没怎么乱花钱。", errOut.text)
        assertEquals(AgentLifeContextService.UNAVAILABLE_FALLBACK, capturedErr[1].first { it.toolCallId == "e1" }.content)

        // 3) CancellationException → 立即重抛，绝不吞掉
        coEvery { lifeSvc.query(any(), any(), any(), any(), any(), any(), any()) } throws CancellationException("user interrupted")
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "x1", "get_life_context", """{"topic":"moments"}""")))
        var rethrown = false
        try {
            loop.run(
                AgentTurnLoop.Request(
                    listOf(ChatMessageDto(role = "user", content = "朋友圈发啥了")), config, tools, 0.7, "s1",
                    "c1", "小明", "林夕", emptySet(), true, false, { emptyList() }, nowMillis = fixedNow,
                ),
            )
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue("get_life_context 遇 CancellationException 必须立即重抛", rethrown)
    }

    @Test fun invalid_args_and_null_service_return_graceful_notes_without_calling_service() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val lifeSvc = mockk<AgentLifeContextService>()
        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = false)

        // 1) 非法 topic 参数 → 不调用 service，回喂参数有误提示
        var step = 0
        val capturedInvalid = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedInvalid.add(firstArg())
            if (step++ == 0) flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "bad1", "get_life_context", """{"topic":"unknown_domain"}""")))
            else flowOf(StreamToken.Content("嗯，我直接跟你聊吧。"))
        }
        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, lifeSvc, ToolRejectionMemory())
        val badOut = loop.run(
            AgentTurnLoop.Request(
                listOf(ChatMessageDto(role = "user", content = "聊聊")), config, tools, 0.7, "s1",
                "c1", "小明", "林夕", emptySet(), true, false, { emptyList() }, nowMillis = fixedNow,
            ),
        )
        assertEquals("嗯，我直接跟你聊吧。", badOut.text)
        coVerify(exactly = 0) { lifeSvc.query(any(), any(), any(), any(), any(), any(), any()) }
        assertTrue(capturedInvalid[1].first { it.toolCallId == "bad1" }.content.orEmpty().contains("参数格式有误"))

        // 2) 4 参兼容构造（lifeContextService == null）→ 优雅回喂 UNAVAILABLE_FALLBACK
        step = 0
        val capturedNullSvc = mutableListOf<List<ChatMessageDto>>()
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            capturedNullSvc.add(firstArg())
            if (step++ == 0) flowOf(StreamToken.ToolCallDelta(ToolCallChunk(0, "null1", "get_life_context", """{"topic":"pet"}""")))
            else flowOf(StreamToken.Content("团子应该在打盹呢。"))
        }
        val compatLoop = AgentTurnLoop(llmClient, searchSvc, imageSvc, ToolRejectionMemory())
        compatLoop.run(
            AgentTurnLoop.Request(
                listOf(ChatMessageDto(role = "user", content = "团子呢")), config, tools, 0.7, "s1",
                "c1", "小明", "林夕", emptySet(), true, false, { emptyList() }, nowMillis = fixedNow,
            ),
        )
        assertEquals(AgentLifeContextService.UNAVAILABLE_FALLBACK, capturedNullSvc[1].first { it.toolCallId == "null1" }.content)
    }
}
