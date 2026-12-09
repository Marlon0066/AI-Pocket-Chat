package com.situ.aichat.data.remote.llm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray

/** A single streamed delta: visible content, thinking-process text, or a tool-call fragment. */
sealed interface StreamToken {
    data class Content(val text: String) : StreamToken

    /**
     * 思考片段。[fromReasoningContent] = 来自协议字段 `reasoning_content`（DeepSeek 系约定：思考模式下同一轮的工具
     * 回喂必须把它原样带回 assistant 消息，否则 400）；OpenRouter 的 `reasoning` 字段与正文内联 `<think>` 剥出的为 false，
     * 不回传（图纸 2026-09-26-工具回喂回传思考内容）。
     */
    data class Reasoning(val text: String, val fromReasoningContent: Boolean = false) : StreamToken

    /** OpenRouter 流式加密思考块增量（`delta.reasoning_details`），工具续轮原样回传。 */
    data class ReasoningDetails(val element: JsonElement) : StreamToken

    /** 流式工具调用增量片段（1:1 iOS StreamToken.toolCallDelta）。 */
    data class ToolCallDelta(val chunk: ToolCallChunk) : StreamToken
}

/**
 * 合并流式收到的多帧 `reasoning_details`：空表返 null；若全部为 [JsonArray] 则按序拼接成一个 [JsonArray]
 * （OpenRouter 流式数组块标准形态）；否则取最后一条非空 [JsonElement]。
 */
fun mergeReasoningDetails(chunks: List<JsonElement>): JsonElement? {
    val nonNull = chunks.filterNot { it is JsonNull }
    if (nonNull.isEmpty()) return null
    if (nonNull.all { it is JsonArray }) {
        return buildJsonArray {
            nonNull.forEach { arr -> (arr as JsonArray).forEach { add(it) } }
        }
    }
    return nonNull.last()
}

/**
 * 流式工具调用增量片段（1:1 iOS `ToolCallChunk`）。[id]/[functionName] 通常仅首片有值，
 * [argumentChunk] 逐片拼接成完整 JSON 参数；[index] 可空，缺失时由 [ToolCallAccumulator] 兜底归并。
 */
data class ToolCallChunk(
    val index: Int? = null,
    val id: String? = null,
    val functionName: String? = null,
    val argumentChunk: String? = null,
    /** Gemini 等服务商扩展字段（如 `extra_content.google.thought_signature`）。 */
    val extraContent: JsonObject? = null,
)

/** 累积完成的工具调用（1:1 iOS completedCalls 元素）。 */
data class CompletedToolCall(
    val id: String,
    val name: String,
    val arguments: String,
    val extraContent: JsonObject? = null,
)

/**
 * 工具调用累积器（参照 iOS `ToolCallAccumulator` + RikkaHub 容错）：把流式 [ToolCallChunk] 拼接成完整调用。
 * 非线程安全——单流式协程内顺序 [process]。
 *
 * 归并键策略：
 * - 带非空 id 且表中已有同 id → 优先按 id 归并（无论 index 是否重复）；
 * - 带 index：槽位空 / 未绑 id / 本次无新 id / 与槽位同 id → 归入该 index；若该槽位已绑不同 id
 *   （Gemini 并行多调用全发 `index = 0`）→ 分配新合成键防覆盖串台；
 * - 缺 index 但带新 id → 新开槽；
 * - 既缺 index 又缺 id → 并入最近槽。
 */
class ToolCallAccumulator {
    private class MutableCall(
        var id: String,
        var name: String,
        val arguments: StringBuilder,
        var extraContent: JsonObject? = null,
    )

    private val calls = LinkedHashMap<Int, MutableCall>()
    private val activeKeyForIndex = HashMap<Int, Int>()
    private var lastKey: Int? = null

    /** 处理一个增量片段：解析归属键 → 首见建条目；id/name/extraContent 非空则更新；argumentChunk 非 null 则拼接。 */
    fun process(chunk: ToolCallChunk) {
        val key = resolveKey(chunk)
        val call = calls.getOrPut(key) {
            MutableCall(chunk.id ?: "", chunk.functionName ?: "", StringBuilder(), chunk.extraContent)
        }
        chunk.id?.takeIf { it.isNotEmpty() }?.let { call.id = it }
        chunk.functionName?.takeIf { it.isNotEmpty() }?.let { call.name = it }
        chunk.argumentChunk?.let { call.arguments.append(it) }
        chunk.extraContent?.let { call.extraContent = it }
        lastKey = key
    }

    /** 解析片段归属键（含 Gemini 并行 `index = 0` 不同 id 防碰撞及后续无 id 续片归并）。 */
    private fun resolveKey(chunk: ToolCallChunk): Int {
        val nonEmptyId = chunk.id?.takeIf { it.isNotEmpty() }
        if (nonEmptyId != null) {
            calls.entries.firstOrNull { it.value.id == nonEmptyId }?.let { entry ->
                chunk.index?.let { activeKeyForIndex[it] = entry.key }
                return entry.key
            }
        }
        chunk.index?.let { idx ->
            val activeKey = activeKeyForIndex[idx] ?: idx
            val existing = calls[activeKey]
            if (existing == null || nonEmptyId == null || existing.id.isEmpty() || existing.id == nonEmptyId) {
                activeKeyForIndex[idx] = activeKey
                return activeKey
            }
            return nextKey().also { activeKeyForIndex[idx] = it }
        }
        if (nonEmptyId != null) return nextKey()
        return lastKey ?: nextKey()
    }

    /** 下一个不与现有键冲突的合成键（给缺 index 或 index 碰撞的新调用用）。 */
    private fun nextKey(): Int = (calls.keys.maxOrNull() ?: -1) + 1

    val isEmpty: Boolean get() = calls.isEmpty()

    /**
     * 按 index 升序返回所有累积完成的调用。空 id 用稳定合成 id 兜底（"tool_call_$index"），
     * 避免下游（如 `fetchToolCallFollowUp` 按 call.id 建表）多个空 id 撞键互相覆盖。
     */
    fun completedCalls(): List<CompletedToolCall> =
        calls.entries.sortedBy { it.key }.map { (index, call) ->
            CompletedToolCall(
                id = call.id.ifEmpty { "tool_call_$index" },
                name = call.name,
                arguments = call.arguments.toString(),
                extraContent = call.extraContent,
            )
        }
}
