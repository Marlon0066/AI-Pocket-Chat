package com.situ.aichat.ui.chat

import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.model.ThinkingBudgetLevel
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.ToolCallChunk
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.data.remote.llm.ToolRejectionMemory
import com.situ.aichat.data.remote.llm.UsageDto
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T2-1（图纸 §7 / E7 / E8）：
 * 1. 日常闲聊未触发只读工具 → 单次 `streamChat` 直出，0 额外开销；
 * 2. 2 步连查（`search_past_chat` → `view_image` → 最终回复）：
 *    - 丢弃第 1/2 步过渡文字不上屏；
 *    - 全程 `tools` 数组字节一致保 KV 缓存；
 *    - 续轮原样回传 Gemini `extra_content` + OpenRouter `reasoning_details` + `reasoning_content`；
 *    - 2 步连查未达 `MAX_AGENT_STEPS = 4` 不附收口提示；4 步复合链达上限后附收口提示并合并 5 步 `UsageDto`；
 *    - 合并各步 `UsageDto` 并记 `agentLookupSteps`；
 * 3. step 0 异常遵守卷二 `ToolFallbackPolicy` 且只在纯文本重试成功后才写 `ToolRejectionMemory`。
 */
class AgentTurnLoopTest {

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "sk-test",
        baseUrl = "https://api.example.com/v1",
        modelName = "gemini-2.5-pro",
        thinkingBudgetLevel = ThinkingBudgetLevel.AUTO,
        isThinkingModel = true,
        maxOutputLength = MaxOutputLength.AUTO,
        toolCallingEnabled = true,
        visionEnabled = true,
    )

    private fun baseReq(tools: List<ToolDefinitionDto>) = AgentTurnLoop.Request(
        initialMessages = listOf(ChatMessageDto(role = "user", content = "上次菜单上拿铁多少钱？")),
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
        buildFallback = { listOf(ChatMessageDto(role = "user", content = "fallback")) },
    )

    @Test fun casual_chat_exits_after_single_stream_with_zero_extra_calls() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val rejection = ToolRejectionMemory()

        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = true)
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flowOf(StreamToken.Content("早安呀，今天天气真好！"))

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, rejection)
        val out = loop.run(baseReq(tools))

        assertEquals("早安呀，今天天气真好！", out.text)
        assertEquals(0, out.agentLookupSteps)
        assertTrue(out.writeCalls.isEmpty())
        verify(exactly = 1) {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun two_step_read_chain_drops_filler_preserves_cache_and_reasoning_and_merges_usage() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val rejection = ToolRejectionMemory()

        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = true)
        val sentMessagesPerCall = mutableListOf<List<ChatMessageDto>>()
        val sentToolsPerCall = mutableListOf<List<ToolDefinitionDto>?>()
        val sentToolChoicePerCall = mutableListOf<String?>()

        val geminiExtra = JsonObject(mapOf("google" to JsonObject(mapOf("thought_signature" to JsonPrimitive("sig-step1")))))
        val orDetails = JsonArray(listOf(JsonObject(mapOf("type" to JsonPrimitive("reasoning.encrypted"), "data" to JsonPrimitive("enc-1")))))

        var callIdx = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            val msgs = firstArg<List<ChatMessageDto>>()
            val t = arg<List<ToolDefinitionDto>?>(5)
            val onUsage = arg<((UsageDto) -> Unit)?>(7)
            val tc = arg<String?>(12)
            sentMessagesPerCall.add(msgs)
            sentToolsPerCall.add(t)
            sentToolChoicePerCall.add(tc)
            val idx = callIdx++
            flow {
                when (idx) {
                    0 -> {
                        emit(StreamToken.Reasoning("先搜一下菜单照片", fromReasoningContent = true))
                        emit(StreamToken.ReasoningDetails(orDetails))
                        emit(StreamToken.Content("稍等我翻一下聊天记录…")) // 中间过渡文字，必须丢弃！
                        emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c1", "search_past_chat", """{"query":"菜单"}""", geminiExtra)))
                        onUsage?.invoke(UsageDto(promptTokens = 100, completionTokens = 20))
                    }
                    1 -> {
                        emit(StreamToken.Content("我点开原图看看…")) // 第 2 步过渡文字，必须丢弃！
                        emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c2", "view_image", """{"image_id":"#img_a1b2c3","question":"拿铁多少钱"}""")))
                        onUsage?.invoke(UsageDto(promptTokens = 200, completionTokens = 30))
                    }
                    else -> {
                        emit(StreamToken.Content("我记得那杯桂花燕麦拿铁是 32 块呀！"))
                        onUsage?.invoke(UsageDto(promptTokens = 300, completionTokens = 40))
                    }
                }
            }
        }

        coEvery { searchSvc.search("char-a", "小满", "阿川", any(), any(), any()) } returns "[聊天片段]\n小满：发了菜单 (#img_a1b2c3)"
        coEvery { imageSvc.viewImage("char-a", "阿川", any()) } returns "菜单写着桂花燕麦拿铁 32 元。"

        var reportedUsage: UsageDto? = null
        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, rejection)
        val out = loop.run(baseReq(tools), onUsage = { reportedUsage = it })

        // 最终正文不含任何中间过渡文字
        assertEquals("我记得那杯桂花燕麦拿铁是 32 块呀！", out.text)
        assertFalse(out.text.contains("稍等我翻一下"))
        assertFalse(out.text.contains("点开原图"))
        assertEquals(2, out.agentLookupSteps)
        assertEquals(listOf("search_past_chat", "view_image"), out.allObservedCalls.map { it.name })

        // 全程 3 次请求 tools 数组完全一致（保 KV 缓存）
        assertEquals(3, sentToolsPerCall.size)
        assertEquals(tools, sentToolsPerCall[0])
        assertEquals(tools, sentToolsPerCall[1])
        assertEquals(tools, sentToolsPerCall[2])

        // 续轮 1 原样透传 reasoning_content + reasoning_details + Gemini extra_content
        val step1Assistant = sentMessagesPerCall[1].first { it.role == "assistant" }
        assertEquals("先搜一下菜单照片", step1Assistant.reasoningContent)
        assertEquals(orDetails, step1Assistant.reasoningDetails)
        assertEquals(geminiExtra, step1Assistant.toolCalls?.first()?.extraContent)

        // MAX_AGENT_STEPS=4，2 步连查未达上限 → 末条 tool 结果不附收口提示
        val step2LastTool = sentMessagesPerCall[2].last { it.role == "tool" }
        assertFalse(step2LastTool.content.orEmpty().contains(AgentTurnLoop.FINAL_STEP_WRAP_UP_HINT.trim()))

        // 合并 3 步 UsageDto
        assertEquals(600, reportedUsage?.promptTokens)
        assertEquals(90, reportedUsage?.completionTokens)
    }

    @Test fun four_step_chain_preserves_cache_appends_wrap_up_hint_at_limit_and_merges_five_step_usage() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val rejection = ToolRejectionMemory()
        val tools = buildChatToolDefinitions(true, false, agentHistoryRecallEnabled = true, agentCanViewImage = true)

        val sentMessagesPerCall = mutableListOf<List<ChatMessageDto>>()
        val sentToolsPerCall = mutableListOf<List<ToolDefinitionDto>?>()
        var callIdx = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            sentMessagesPerCall.add(firstArg())
            sentToolsPerCall.add(arg(5))
            val onUsage = arg<((UsageDto) -> Unit)?>(7)
            val idx = callIdx++
            flow {
                if (idx < AgentTurnLoop.MAX_AGENT_STEPS) {
                    emit(StreamToken.ToolCallDelta(ToolCallChunk(0, "c_$idx", "search_past_chat", """{"query":"第${idx + 1}步"}""")))
                    onUsage?.invoke(UsageDto(promptTokens = 100, completionTokens = 10))
                } else {
                    emit(StreamToken.Content("四步都查清啦，可以放心安排。"))
                    onUsage?.invoke(UsageDto(promptTokens = 100, completionTokens = 20))
                }
            }
        }
        coEvery { searchSvc.search(any(), any(), any(), any(), any(), any()) } returns "[聊天片段]\n查到了"

        var reportedUsage: UsageDto? = null
        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, rejection)
        val out = loop.run(baseReq(tools), onUsage = { reportedUsage = it })

        assertEquals("四步都查清啦，可以放心安排。", out.text)
        assertEquals(4, out.agentLookupSteps)
        assertEquals(5, sentToolsPerCall.size)
        assertTrue(sentToolsPerCall.all { it == tools })
        // 第 1~3 步不含收口提示，第 4 步（送入 step 4 终步）末条 tool 消息附收口提示
        for (i in 1..3) {
            assertFalse(sentMessagesPerCall[i].last { it.role == "tool" }.content.orEmpty().contains(AgentTurnLoop.FINAL_STEP_WRAP_UP_HINT.trim()))
        }
        assertTrue(sentMessagesPerCall[4].last { it.role == "tool" }.content.orEmpty().contains(AgentTurnLoop.FINAL_STEP_WRAP_UP_HINT.trim()))
        assertEquals(500, reportedUsage?.promptTokens)
        assertEquals(60, reportedUsage?.completionTokens)
    }

    @Test fun step0_fallback_marks_rejection_only_after_plain_retry_succeeds() = runTest {
        val llmClient = mockk<LlmClient>()
        val searchSvc = mockk<AgentChatSearchService>()
        val imageSvc = mockk<AgentImageViewService>()
        val rejection = ToolRejectionMemory()
        val tools = buildChatToolDefinitions(false, false, agentHistoryRecallEnabled = true, agentCanViewImage = false)

        // 1) 首次 400 工具不支持，且纯文本重试也失败 → 绝不写 ToolRejectionMemory
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns flow { throw LlmError.Http(400, "tools not supported") }

        val loop = AgentTurnLoop(llmClient, searchSvc, imageSvc, rejection)
        var threw = false
        try {
            loop.run(baseReq(tools))
        } catch (_: LlmError.Http) {
            threw = true
        }
        assertTrue(threw)
        assertFalse("纯文本重试未成功时绝不可毒化熔断表", rejection.isRejected(config))

        // 2) 首次 400 工具不支持，纯文本重试成功 → 写熔断表并返回降级正文
        var attempt = 0
        every {
            llmClient.streamChat(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            if (attempt++ == 0) flow { throw LlmError.Http(400, "function calling unsupported") }
            else flowOf(StreamToken.Content("降级后的正常回复"))
        }

        val out = loop.run(baseReq(tools))
        assertTrue(out.fellBackToPlainText)
        assertEquals("降级后的正常回复", out.text)
        assertTrue("纯文本重试成功后才写入熔断表", rejection.isRejected(config))
    }
}
