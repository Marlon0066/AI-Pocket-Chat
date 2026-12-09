package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.remote.llm.*
import com.situ.aichat.tooling.agent.AgentChatSearchService
import com.situ.aichat.tooling.agent.AgentImageViewService
import com.situ.aichat.tooling.agent.AgentLifeContextService
import com.situ.aichat.tooling.agent.AgentRecallTools
import com.situ.aichat.util.ThinkTagStripper
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonElement
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 统一标准 ReAct Agent 多步循环协调器（卷二升级，落位 `ui/chat/` 守单向分层）：
 * 闲聊 0 额外请求；单步三桶分流（只读工具并行上限 3 / A 类动作工具经 `actionBridge` 顺序上限 4 / B 类审批卡延后）；
 * 智能收敛（仅同步带正文且无需续步的约定记账直接收官零浪费）；全程保持 `tools` 字节不变保 KV 缓存；上限 4 步强收口。
 */
@Singleton
class AgentTurnLoop private constructor(
    private val llmClient: LlmClient,
    private val toolRejectionMemory: ToolRejectionMemory,
    private val searchService: AgentChatSearchService?,
    private val imageViewService: AgentImageViewService?,
    private val lifeContextService: AgentLifeContextService?,
) {
    @Inject constructor(
        llmClient: LlmClient, searchService: AgentChatSearchService, imageViewService: AgentImageViewService,
        lifeContextService: AgentLifeContextService, toolRejectionMemory: ToolRejectionMemory,
    ) : this(llmClient, toolRejectionMemory, searchService, imageViewService, lifeContextService)

    internal constructor(llmClient: LlmClient, searchService: AgentChatSearchService, imageViewService: AgentImageViewService, toolRejectionMemory: ToolRejectionMemory) :
        this(llmClient, toolRejectionMemory, searchService, imageViewService, null)

    internal constructor(llmClient: LlmClient, toolRejectionMemory: ToolRejectionMemory) :
        this(llmClient, toolRejectionMemory, null, null, null)

    internal data class Request(
        val initialMessages: List<ChatMessageDto>, val config: ApiConfigValues, val tools: List<ToolDefinitionDto>,
        val temperature: Double, val sessionKey: String, val characterUuid: String, val userName: String,
        val characterName: String, val activeWindowUuids: Set<String>, val calendarNeedsConfirmation: Boolean,
        val inOfflineMode: Boolean, val buildFallback: suspend () -> List<ChatMessageDto>,
        val allowEndMeeting: Boolean = true,
        val actionBridge: AgentTurnActionBridge? = null,
        val nowMillis: Long = System.currentTimeMillis(),
    ) {
        val hasDeferredCardTools: Boolean
            get() = tools.any {
                it.function.name in DEFERRED_CARD_TOOL_NAMES ||
                    (it.function.name == "calendar_action" && calendarNeedsConfirmation)
            }
    }

    internal data class Outcome(
        val text: String, val writeCalls: List<CompletedToolCall>, val allObservedCalls: List<CompletedToolCall>,
        val agentLookupSteps: Int, val fellBackToPlainText: Boolean = false, val usedTextFollowUp: Boolean = false,
        val mergedUsage: UsageDto? = null, val lastStepMessages: List<ChatMessageDto> = emptyList(),
        val lastReasoningContent: String? = null, val lastReasoningDetails: JsonElement? = null,
        val lastCompletedCalls: List<CompletedToolCall> = emptyList(),
    )

    internal suspend fun run(
        req: Request, onUsage: ((UsageDto) -> Unit)? = null,
        onToolFallback: (() -> Unit)? = null, onFollowUpFailed: (() -> Unit)? = null,
    ): Outcome {
        var loopMessages = req.initialMessages
        var step = 0
        var mergedUsage: UsageDto? = null
        val deferredWrites = ArrayList<CompletedToolCall>()
        val observed = ArrayList<CompletedToolCall>()
        val sendTools = req.tools
        val sentToolNames = sendTools.mapTo(HashSet()) { it.function.name }
        val allowedReadTools = sendTools.mapTo(HashSet()) { it.function.name }.apply {
            retainAll(setOf(AgentRecallTools.TOOL_SEARCH_PAST_CHAT, AgentRecallTools.TOOL_VIEW_IMAGE, AgentRecallTools.TOOL_GET_LIFE_CONTEXT))
            if (req.inOfflineMode) remove(AgentRecallTools.TOOL_VIEW_IMAGE)
        }
        val bridge = req.actionBridge
        val usedCallIds = HashSet<String>()
        var nextToolChoice: String? = null
        while (true) {
            val sb = StringBuilder(); val acc = ToolCallAccumulator(); val echoReasoning = StringBuilder()
            val detailsChunks = ArrayList<JsonElement>(); var stepUsage: UsageDto? = null
            val prepared = DeepSeekReasoningPlaceholder.fill(loopMessages, req.config)
            try {
                llmClient.streamChat(
                    messages = prepared, config = req.config, temperature = req.temperature,
                    tools = sendTools.takeIf { it.isNotEmpty() }, onUsage = { stepUsage = it },
                    sessionKey = req.sessionKey, toolChoice = nextToolChoice,
                ).collect { token ->
                    when (token) {
                        is StreamToken.Content -> sb.append(token.text)
                        is StreamToken.ToolCallDelta -> acc.process(token.chunk)
                        is StreamToken.Reasoning -> if (token.fromReasoningContent) echoReasoning.append(token.text)
                        is StreamToken.ReasoningDetails -> detailsChunks.add(token.element)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (step == 0 && sendTools.isNotEmpty() && ToolFallbackPolicy.shouldFallbackToPlainText(e)) {
                    return fallbackToPlainText(req, mergedUsage, onUsage, onToolFallback)
                }
                throw e
            }
            mergedUsage = mergeUsage(mergedUsage, stepUsage)
            val stepProse = sb.toString()
            val completed = disambiguateCallIds(acc.completedCalls(), step, usedCallIds)
            observed.addAll(completed)
            val readCalls = completed.filter { it.name in allowedReadTools }
            val baseInLoop = completed.filter {
                !AgentRecallTools.isReadOnlyAgentTool(it.name) && it.name in sentToolNames &&
                    bridge?.shouldExecuteInLoop(it, step, hasOtherExecutableInStep = false) == true
            }
            val hasAnyExecutable = readCalls.isNotEmpty() || baseInLoop.isNotEmpty()
            val inLoopActionCalls = completed.filter {
                !AgentRecallTools.isReadOnlyAgentTool(it.name) && it.name in sentToolNames &&
                    bridge?.shouldExecuteInLoop(it, step, hasOtherExecutableInStep = hasAnyExecutable) == true
            }
            val inLoopIds = inLoopActionCalls.mapTo(HashSet()) { it.id }
            val deferredCardCalls = completed.filter { !AgentRecallTools.isReadOnlyAgentTool(it.name) && it.name in sentToolNames && it.id !in inLoopIds }
            val reasoning = echoReasoning.toString().ifEmpty { null }
            val details = mergeReasoningDetails(detailsChunks)
            if (step >= MAX_AGENT_STEPS || (readCalls.isEmpty() && inLoopActionCalls.isEmpty())) {
                val mergedWrites = deduplicateById(deferredWrites + deferredCardCalls)
                var finalText = stepProse; var usedFollowUp = false
                if (step >= MAX_AGENT_STEPS && (readCalls.isNotEmpty() || inLoopActionCalls.isNotEmpty()) &&
                    !AssistantResponsePreprocessor.hasVisibleProse(finalText, req.inOfflineMode)
                ) {
                    val skippedLimitIds = HashSet<String>().apply {
                        readCalls.forEach { add(it.id) }
                        inLoopActionCalls.forEach { add(it.id) }
                    }
                    val wrapMsgs = buildWrapUpMessages(prepared, completed, reasoning, details, skippedLimitIds, sentToolNames, req.calendarNeedsConfirmation, req.allowEndMeeting)
                    finalText = fetchForceWrapUp(wrapMsgs, sendTools, req, { mergedUsage = mergeUsage(mergedUsage, it) }, onFollowUpFailed)
                    usedFollowUp = true
                }
                mergedUsage?.let { onUsage?.invoke(it) }
                return Outcome(finalText, mergedWrites, observed, step, false, usedFollowUp, mergedUsage, prepared, reasoning, details, completed)
            }
            val readResults = executeReadCalls(readCalls, allowedReadTools, req)
            val actionResults = if (inLoopActionCalls.isEmpty() || bridge == null) emptyMap() else executeInLoopActionCalls(inLoopActionCalls, stepProse, bridge)
            val hasVisibleProse = AssistantResponsePreprocessor.hasVisibleProse(stepProse, req.inOfflineMode)
            val shouldContinue = readCalls.isNotEmpty() || actionResults.values.any { it.requiresNextStep } || !hasVisibleProse
            if (!shouldContinue) {
                val mergedWrites = deduplicateById(deferredWrites + deferredCardCalls)
                mergedUsage?.let { onUsage?.invoke(it) }
                return Outcome(stepProse, mergedWrites, observed, step, false, false, mergedUsage, prepared, reasoning, details, completed)
            }
            deferredWrites.addAll(deferredCardCalls)
            val nextStep = step + 1; val reachedLimit = nextStep == MAX_AGENT_STEPS
            val assistantMsg = ChatMessageDto(
                role = "assistant", content = stepProse, reasoningContent = reasoning, reasoningDetails = details,
                toolCalls = completed.map { RequestToolCallDto(it.id, "function", RequestToolCallFunctionDto(it.name, it.arguments), it.extraContent) },
            )
            val toolMsgs = completed.mapIndexed { idx, call ->
                val raw = when {
                    call.name in allowedReadTools -> readResults[call.id].orEmpty()
                    AgentRecallTools.isReadOnlyAgentTool(call.name) -> DISALLOWED_TOOL_NOTE
                    call.id in actionResults -> actionResults[call.id]?.feedbackText.orEmpty()
                    call.name !in sentToolNames -> DISALLOWED_TOOL_NOTE
                    else -> deferredWriteResultText(call, req.calendarNeedsConfirmation, req.allowEndMeeting)
                }
                val withHint = if (reachedLimit && req.hasDeferredCardTools && idx == completed.lastIndex) raw + FINAL_STEP_WRAP_UP_HINT else raw
                ChatMessageDto(role = "tool", content = truncateToolResultText(withHint), toolCallId = call.id)
            }
            loopMessages = prepared + assistantMsg + toolMsgs; step = nextStep
            nextToolChoice = if (reachedLimit && !req.hasDeferredCardTools) "none" else null
        }
    }

    private suspend fun fallbackToPlainText(
        req: Request, mergedUsage: UsageDto?, onUsage: ((UsageDto) -> Unit)?, onToolFallback: (() -> Unit)?,
    ): Outcome {
        val fbSb = StringBuilder(); var fbUsage: UsageDto? = null
        llmClient.streamChat(
            messages = req.buildFallback(), config = req.config, temperature = req.temperature,
            onUsage = { fbUsage = it }, sessionKey = req.sessionKey,
        ).collect { token -> if (token is StreamToken.Content) fbSb.append(token.text) }
        toolRejectionMemory.markRejected(req.config); onToolFallback?.invoke()
        val finalUsage = mergeUsage(mergedUsage, fbUsage); finalUsage?.let { onUsage?.invoke(it) }
        return Outcome(fbSb.toString(), emptyList(), emptyList(), 0, fellBackToPlainText = true, mergedUsage = finalUsage)
    }

    private suspend fun executeReadCalls(readCalls: List<CompletedToolCall>, allowedReadTools: Set<String>, req: Request): Map<String, String> = coroutineScope {
        readCalls.mapIndexed { idx, call ->
            async { call.id to if (idx >= MAX_READ_CALLS_PER_STEP) READ_LIMIT_REACHED_NOTE else executeSingleRead(call, allowedReadTools, req) }
        }.awaitAll().toMap()
    }

    private suspend fun executeSingleRead(call: CompletedToolCall, allowedReadTools: Set<String>, req: Request): String = when {
        call.name !in allowedReadTools -> DISALLOWED_TOOL_NOTE
        call.name == AgentRecallTools.TOOL_SEARCH_PAST_CHAT -> {
            val args = AgentRecallTools.parseSearchPastChatArgs(call.arguments) ?: return INVALID_ARGS_NOTE
            val svc = searchService ?: return AgentChatSearchService.NO_MATCH_GUIDANCE
            runReadSafely(AgentChatSearchService.SEARCH_TIMEOUT_MS, "历史检索超时，请换更简短的关键词再试，或自然表示一时没翻到。", "历史检索暂时不可用，请自然表示记不太清，绝不要编造细节。") {
                svc.search(req.characterUuid, req.userName, req.characterName, args, req.activeWindowUuids)
            }
        }
        call.name == AgentRecallTools.TOOL_VIEW_IMAGE -> {
            val args = AgentRecallTools.parseViewImageArgs(call.arguments) ?: return INVALID_ARGS_NOTE
            val svc = imageViewService ?: return AgentImageViewService.FALLBACK_UNAVAILABLE
            runReadSafely(AgentImageViewService.VIEW_IMAGE_TIMEOUT_MS, AgentImageViewService.FALLBACK_UNAVAILABLE, AgentImageViewService.FALLBACK_UNAVAILABLE) {
                svc.viewImage(req.characterUuid, req.characterName, args)
            }
        }
        call.name == AgentRecallTools.TOOL_GET_LIFE_CONTEXT -> {
            val args = AgentRecallTools.parseGetLifeContextArgs(call.arguments) ?: return INVALID_ARGS_NOTE
            val svc = lifeContextService ?: return AgentLifeContextService.UNAVAILABLE_FALLBACK
            runReadSafely(AgentLifeContextService.LIFE_CONTEXT_TIMEOUT_MS, AgentLifeContextService.TIMEOUT_FALLBACK, AgentLifeContextService.UNAVAILABLE_FALLBACK) {
                svc.query(req.characterUuid, req.userName, req.characterName, args, req.inOfflineMode, req.nowMillis)
            }
        }
        else -> INVALID_ARGS_NOTE
    }

    private suspend fun runReadSafely(timeoutMs: Long, timeoutMsg: String, errorMsg: String, block: suspend () -> String): String = try {
        withTimeout(timeoutMs) { block() }
    } catch (_: TimeoutCancellationException) { timeoutMsg }
    catch (e: CancellationException) { throw e }
    catch (_: Throwable) { errorMsg }

    private suspend fun executeInLoopActionCalls(
        actionCalls: List<CompletedToolCall>,
        stepProse: String,
        bridge: AgentTurnActionBridge,
    ): Map<String, InLoopToolOutcome> {
        val results = LinkedHashMap<String, InLoopToolOutcome>(actionCalls.size)
        for ((idx, call) in actionCalls.withIndex()) {
            results[call.id] = if (idx >= MAX_ACTION_CALLS_PER_STEP) {
                InLoopToolOutcome(ACTION_LIMIT_REACHED_NOTE, requiresNextStep = true)
            } else {
                try {
                    bridge.executeInLoop(call, stepProse)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    InLoopToolOutcome(ACTION_EXEC_ERROR_NOTE, requiresNextStep = true)
                }
            }
        }
        return results
    }

    private fun deduplicateById(calls: List<CompletedToolCall>): List<CompletedToolCall> =
        LinkedHashMap<String, CompletedToolCall>().apply { calls.forEach { putIfAbsent(it.id, it) } }.values.toList()

    private fun buildWrapUpMessages(
        prepared: List<ChatMessageDto>, completed: List<CompletedToolCall>,
        reasoning: String?, details: JsonElement?, skippedLimitIds: Set<String>,
        sentToolNames: Set<String>, calendarNeedsConfirmation: Boolean, allowEndMeeting: Boolean,
    ): List<ChatMessageDto> {
        val assistantMsg = ChatMessageDto(
            role = "assistant", content = "", reasoningContent = reasoning, reasoningDetails = details,
            toolCalls = completed.map { RequestToolCallDto(it.id, "function", RequestToolCallFunctionDto(it.name, it.arguments), it.extraContent) },
        )
        val toolMsgs = completed.map { call ->
            val text = when {
                call.id in skippedLimitIds || AgentRecallTools.isReadOnlyAgentTool(call.name) -> WRAP_UP_LIMIT_TEXT
                call.name !in sentToolNames -> DISALLOWED_TOOL_NOTE
                else -> deferredWriteResultText(call, calendarNeedsConfirmation, allowEndMeeting)
            }
            ChatMessageDto(role = "tool", content = truncateToolResultText(text), toolCallId = call.id)
        }
        return prepared + assistantMsg + toolMsgs
    }

    private suspend fun fetchForceWrapUp(
        messages: List<ChatMessageDto>, tools: List<ToolDefinitionDto>, req: Request,
        onUsage: (UsageDto) -> Unit, onFailed: (() -> Unit)?,
    ): String = try {
        val raw = llmClient.completion(messages = DeepSeekReasoningPlaceholder.fill(messages, req.config), config = req.config, temperature = req.temperature, onUsage = onUsage, sessionKey = req.sessionKey, tools = tools, toolChoice = "none")
        ThinkTagStripper.strip(raw).trim()
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { onFailed?.invoke(); "" }

    private fun deferredWriteResultText(call: CompletedToolCall, calendarNeedsConfirmation: Boolean, allowEndMeeting: Boolean): String {
        val cal = if (call.name == "calendar_action") runCatching { CalendarAction.fromToolCallArguments(call.arguments) }.getOrNull() else null
        return toolFollowUpResultText(cal, call.name, calendarNeedsConfirmation, allowEndMeeting)
    }

    private fun disambiguateCallIds(calls: List<CompletedToolCall>, step: Int, used: MutableSet<String>): List<CompletedToolCall> =
        calls.mapIndexed { idx, c ->
            var id = c.id
            if (!used.add(id)) { id = "${c.id}_s${step}_$idx"; while (!used.add(id)) id += "_" }
            if (id == c.id) c else c.copy(id = id)
        }

    companion object {
        const val MAX_AGENT_STEPS = 4
        const val MAX_READ_CALLS_PER_STEP = 3
        const val MAX_ACTION_CALLS_PER_STEP = 4
        const val FINAL_STEP_WRAP_UP_HINT = "\n（提示：已达本轮工具调用上限，接下来请直接根据已有信息自然回复，不要再调用查询或写入工具。）"
        private const val WRAP_UP_LIMIT_TEXT = "已达本轮工具调用上限，本次未再执行，请直接根据已有信息自然回复。"
        private const val READ_LIMIT_REACHED_NOTE = "已达单步查阅上限，本次未执行。"
        private const val ACTION_LIMIT_REACHED_NOTE = "已达单步动作工具调用上限，本次未执行。"
        private const val ACTION_EXEC_ERROR_NOTE = "该工具执行暂时失败，请直接根据已有信息自然回复。"
        private const val INVALID_ARGS_NOTE = "参数格式有误，请检查必填字段后重试。"
        private const val DISALLOWED_TOOL_NOTE = "当前场景不支持此工具，请直接根据已有信息自然回复。"
        private val DEFERRED_CARD_TOOL_NAMES = setOf("propose_future_meeting", "suggest_offline_meeting", "end_offline_meeting")

        internal fun resolveActiveWindowUuids(history: List<MessageEntity>, shortTermLength: Int, pinnedStartTs: Long?): Set<String> =
            if (pinnedStartTs != null) history.filter { it.timestamp >= pinnedStartTs }.mapTo(HashSet()) { it.messageUUID }
            else history.takeLast((shortTermLength * 2).coerceAtLeast(10)).mapTo(HashSet()) { it.messageUUID }

        internal fun mergeUsage(a: UsageDto?, b: UsageDto?): UsageDto? {
            if (a == null) return b; if (b == null) return a
            fun sum(x: Int?, y: Int?): Int? = if (x == null && y == null) null else (x ?: 0) + (y ?: 0)
            return UsageDto(
                sum(a.promptTokens, b.promptTokens), sum(a.completionTokens, b.completionTokens),
                sum(a.promptCacheHitTokens, b.promptCacheHitTokens), sum(a.promptCacheMissTokens, b.promptCacheMissTokens),
                sum(a.completionTokensDetails?.reasoningTokens, b.completionTokensDetails?.reasoningTokens)?.let { CompletionTokensDetailsDto(it) },
                sum(a.promptTokensDetails?.cachedTokens, b.promptTokensDetails?.cachedTokens)?.let { PromptTokensDetailsDto(it) },
                sum(a.cachedTokens, b.cachedTokens),
            )
        }
    }
}
