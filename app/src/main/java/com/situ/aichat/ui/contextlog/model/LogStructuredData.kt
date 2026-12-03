package com.situ.aichat.ui.contextlog.model

import androidx.annotation.StringRes
import com.situ.aichat.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.Locale

/** 递归解析最大深度：超出后子树降级为 [LogStructuredNode.TextVal]，0 字段丢失且防栈溢出。 */
const val STRUCTURED_MAX_DEPTH = 12

/** 单段文本解析长度上限：超过则跳过 JSON 解析，直接按纯文本展示防 OOM。 */
const val STRUCTURED_MAX_PARSE_CHARS = 200_000

/** 对象数组默认展示上限：超过 5 项默认折叠并附「展开其余 N 项」按钮。 */
const val STRUCTURED_ARRAY_COLLAPSE_THRESHOLD = 5

/** 末尾独立 JSON 块的最小字符数门槛，避免把短花括号误判为结构化对象。 */
private const val TRAILING_JSON_MIN_CHARS = 12

private val DefaultStructuredJson = Json { isLenient = false }

/** ICU 兼容的 fenced 代码块正则（无 look-behind）。 */
private val FENCED_BLOCK_REGEX = Regex("""```(?:json|JSON)?\s*\n([\s\S]*?)```""")

/** 无损结构化 JSON 内存 AST（非 `@Serializable`，零反射/ProGuard 风险）。 */
sealed interface LogStructuredNode {
    data class Obj(val fields: List<Field>) : LogStructuredNode
    data class Arr(val items: List<LogStructuredNode>) : LogStructuredNode
    data class TextVal(val value: String) : LogStructuredNode
    data class NumberVal(val raw: String) : LogStructuredNode
    data class BoolVal(val value: Boolean) : LogStructuredNode
    data object NullVal : LogStructuredNode

    data class Field(val rawKey: String, val value: LogStructuredNode)
}

/** 富文本混排段：散文与无损结构化 JSON 块按原序交替。 */
sealed interface LogRichSegment {
    data class Prose(val text: String) : LogRichSegment
    data class Structured(
        val node: LogStructuredNode,
        val rawJson: String,
        val label: String? = null,
    ) : LogRichSegment
}

/**
 * 尝试将整串 JSON 对象或数组无损解析为 [LogStructuredNode]。
 * 仅接受 `{...}` 或 `[...]`，拒绝孤立数字/布尔/引号字符串。
 */
fun parseStructuredJsonOrNull(
    raw: String,
    json: Json = DefaultStructuredJson,
): LogStructuredNode? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > STRUCTURED_MAX_PARSE_CHARS) return null
    val isObj = trimmed.startsWith('{') && trimmed.endsWith('}')
    val isArr = trimmed.startsWith('[') && trimmed.endsWith(']')
    if (!isObj && !isArr) return null
    val element = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return null
    return toStructuredNode(element, depth = 0)
}

private fun toStructuredNode(element: JsonElement, depth: Int): LogStructuredNode {
    if (depth >= STRUCTURED_MAX_DEPTH) {
        return LogStructuredNode.TextVal(element.toString())
    }
    return when (element) {
        is JsonNull -> LogStructuredNode.NullVal
        is JsonObject -> LogStructuredNode.Obj(
            fields = element.entries.map { (key, value) ->
                LogStructuredNode.Field(rawKey = key, value = toStructuredNode(value, depth + 1))
            },
        )
        is JsonArray -> LogStructuredNode.Arr(
            items = element.map { item -> toStructuredNode(item, depth + 1) },
        )
        is JsonPrimitive -> {
            if (element.isString) {
                LogStructuredNode.TextVal(element.content)
            } else {
                element.booleanOrNull?.let { LogStructuredNode.BoolVal(it) }
                    ?: LogStructuredNode.NumberVal(element.content)
            }
        }
    }
}

/**
 * 从日志正文提取散文与无损结构化 JSON 段的有序列表：
 * 1. 先试整串 JSON；
 * 2. 再扫描 fenced 代码块（解析失败原样保留在散文里不吞字）；
 * 3. 无 fenced JSON 时扫描末尾独立平衡 `{...}` 块（长度 >= 12）。
 */
fun extractStructuredSegments(
    text: String,
    json: Json = DefaultStructuredJson,
): List<LogRichSegment> {
    if (text.isEmpty()) return emptyList()
    if (text.length > STRUCTURED_MAX_PARSE_CHARS) return listOf(LogRichSegment.Prose(text))

    parseStructuredJsonOrNull(text, json)?.let { whole ->
        return listOf(LogRichSegment.Structured(node = whole, rawJson = text.trim()))
    }

    val fenced = extractFencedSegments(text, json)
    if (fenced != null) return fenced

    val trailing = extractTrailingObjectSegment(text, json)
    if (trailing != null) return trailing

    return listOf(LogRichSegment.Prose(text))
}

private fun extractFencedSegments(text: String, json: Json): List<LogRichSegment>? {
    val segments = mutableListOf<LogRichSegment>()
    var cursor = 0
    var hasStructured = false
    for (match in FENCED_BLOCK_REGEX.findAll(text)) {
        val inner = match.groupValues[1]
        val node = parseStructuredJsonOrNull(inner, json) ?: continue
        val before = text.substring(cursor, match.range.first)
        if (before.isNotBlank()) {
            segments += LogRichSegment.Prose(before.trim())
        }
        segments += LogRichSegment.Structured(node = node, rawJson = inner.trim())
        cursor = match.range.last + 1
        hasStructured = true
    }
    if (!hasStructured) return null
    val tail = text.substring(cursor)
    if (tail.isNotBlank()) {
        segments += LogRichSegment.Prose(tail.trim())
    }
    return segments
}

private fun extractTrailingObjectSegment(text: String, json: Json): List<LogRichSegment>? {
    val trimmedEnd = text.trimEnd()
    if (!trimmedEnd.endsWith('}')) return null
    val startIdx = findTopLevelTrailingObjectStart(trimmedEnd) ?: return null
    val candidate = trimmedEnd.substring(startIdx)
    if (candidate.length < TRAILING_JSON_MIN_CHARS) return null
    val node = parseStructuredJsonOrNull(candidate, json) ?: return null
    val prefix = trimmedEnd.substring(0, startIdx)
    val result = mutableListOf<LogRichSegment>()
    if (prefix.isNotBlank()) {
        result += LogRichSegment.Prose(prefix.trim())
    }
    result += LogRichSegment.Structured(node = node, rawJson = candidate)
    return result
}

/**
 * 从末尾 `}` 反向扫描找出匹配的顶层 `{` 起点（严格忽略 JSON 字符串与转义 `\"` 内的花括号）。
 * 反向扫描在进入前导散文前即闭合顶层对象，彻底免疫前文孤立引号 `"` 或未闭合 `{` 干扰。
 */
private fun findTopLevelTrailingObjectStart(text: String): Int? {
    var inString = false
    var depth = 0
    for (i in text.lastIndex downTo 0) {
        val c = text[i]
        if (c == '"') {
            var backslashes = 0
            var j = i - 1
            while (j >= 0 && text[j] == '\\') {
                backslashes++
                j--
            }
            if (backslashes % 2 == 0) {
                inString = !inString
            }
            continue
        }
        if (inString) continue
        when (c) {
            '}' -> depth++
            '{' -> {
                depth--
                if (depth == 0) return i
                if (depth < 0) return null
            }
        }
    }
    return null
}

/** 仅含标量元素的非空数组判定：用于 UI 切换 `FlowRow` 药丸组与编号子卡。 */
fun isPrimitiveArray(arr: LogStructuredNode.Arr): Boolean =
    arr.items.isNotEmpty() && arr.items.all {
        it is LogStructuredNode.TextVal ||
            it is LogStructuredNode.NumberVal ||
            it is LogStructuredNode.BoolVal ||
            it is LogStructuredNode.NullVal
    }

/** 不区分大小写 DFS 统计 [node] 所有键名与标量值中 [query] 的非重叠命中次数。 */
fun countStructuredHits(node: LogStructuredNode, query: String): Int {
    if (query.isBlank()) return 0
    return countNodeHits(node, query)
}

private fun countNodeHits(node: LogStructuredNode, needle: String): Int = when (node) {
    is LogStructuredNode.Obj -> node.fields.sumOf { field ->
        countNonOverlapping(field.rawKey, needle) + countNodeHits(field.value, needle)
    }
    is LogStructuredNode.Arr -> node.items.sumOf { countNodeHits(it, needle) }
    is LogStructuredNode.TextVal -> countNonOverlapping(node.value, needle)
    is LogStructuredNode.NumberVal -> countNonOverlapping(node.raw, needle)
    is LogStructuredNode.BoolVal -> countNonOverlapping(node.value.toString(), needle)
    LogStructuredNode.NullVal -> countNonOverlapping("null", needle)
}

private fun countNonOverlapping(text: String, needle: String): Int {
    if (text.isEmpty() || needle.isEmpty()) return 0
    var count = 0
    var idx = 0
    while (idx < text.length) {
        val found = text.indexOf(needle, startIndex = idx, ignoreCase = true)
        if (found < 0) break
        count++
        idx = found + needle.length
    }
    return count
}

private val FRIENDLY_FIELD_MAP: Map<String, Int> = mapOf(
    "title" to R.string.slog_field_title,
    "content" to R.string.slog_field_content,
    "summary" to R.string.slog_field_summary,
    "mood" to R.string.slog_field_mood,
    "emotion" to R.string.slog_field_emotion,
    "importance" to R.string.slog_field_importance,
    "category" to R.string.slog_field_category,
    "tags" to R.string.slog_field_tags,
    "date" to R.string.slog_field_date,
    "time" to R.string.slog_field_time,
    "start_time" to R.string.slog_field_start_time,
    "end_time" to R.string.slog_field_end_time,
    "location" to R.string.slog_field_location,
    "activity" to R.string.slog_field_activity,
    "reason" to R.string.slog_field_reason,
    "score" to R.string.slog_field_score,
    "delta" to R.string.slog_field_delta,
    "decision" to R.string.slog_field_decision,
    "amount" to R.string.slog_field_amount,
    "message" to R.string.slog_field_message,
    "facts" to R.string.slog_field_facts,
    "memories" to R.string.slog_field_memories,
    "promises" to R.string.slog_field_promises,
    "items" to R.string.slog_field_items,
    "action" to R.string.slog_field_action,
    "description" to R.string.slog_field_description,
    "notes" to R.string.slog_field_notes,
    "intensity" to R.string.slog_field_intensity,
    "confidence" to R.string.slog_field_confidence,
    "status" to R.string.slog_field_status,
    "type" to R.string.slog_field_type,
    "name" to R.string.slog_field_name,
    "id" to R.string.slog_field_id,
    "due_date" to R.string.slog_field_due_date,
    "reminder" to R.string.slog_field_reminder,
    "reply" to R.string.slog_field_reply,
    "thought" to R.string.slog_field_thought,
    "scene" to R.string.slog_field_scene,
    "target" to R.string.slog_field_target,
    "duration" to R.string.slog_field_duration,
    "events" to R.string.slog_field_events,
    "schedule" to R.string.slog_field_schedule,
    "weather" to R.string.slog_field_weather,
    "result" to R.string.slog_field_result,
)

/** 44 个高频结构化字段友好名映射；未命中返回 `null`，UI 层保留原键名展示。 */
@StringRes
fun friendlyFieldLabelRes(rawKey: String): Int? =
    FRIENDLY_FIELD_MAP[rawKey.trim().lowercase(Locale.ROOT)]
