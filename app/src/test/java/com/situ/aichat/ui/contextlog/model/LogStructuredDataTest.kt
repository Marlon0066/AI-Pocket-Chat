package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（状态与日志重构·卷一 §7 · E2/E3/E4/E5）：
 * 无损 JSON 解析 AST、未知键保序、深度上限、200K 超长保护、fenced 与末尾块混排、畸形/标量兜底与搜索计数。
 */
class LogStructuredDataTest {

    @Test
    fun parseWholeObject_preservesUnknownKeysOrderAndTypes() {
        val raw = """{"title":"晚安","custom_z":1.0,"flag":true,"emptyList":[],"missing":null,"custom_a":"ok"}"""
        val node = parseStructuredJsonOrNull(raw) as LogStructuredNode.Obj
        assertEquals(
            listOf("title", "custom_z", "flag", "emptyList", "missing", "custom_a"),
            node.fields.map { it.rawKey },
        )
        assertEquals(LogStructuredNode.TextVal("晚安"), node.fields[0].value)
        assertEquals(LogStructuredNode.NumberVal("1.0"), node.fields[1].value)
        assertEquals(LogStructuredNode.BoolVal(true), node.fields[2].value)
        assertEquals(LogStructuredNode.Arr(emptyList()), node.fields[3].value)
        assertEquals(LogStructuredNode.NullVal, node.fields[4].value)
        assertEquals(LogStructuredNode.TextVal("ok"), node.fields[5].value)
    }

    @Test
    fun parseIsolatedScalarsAndMalformedJson_returnsNull() {
        assertNull(parseStructuredJsonOrNull("42"))
        assertNull(parseStructuredJsonOrNull("true"))
        assertNull(parseStructuredJsonOrNull("\"hello\""))
        assertNull(parseStructuredJsonOrNull("null"))
        assertNull(parseStructuredJsonOrNull("""{"title": "未完"""))
        assertNull(parseStructuredJsonOrNull("   "))
    }

    @Test
    fun deepNestingOver12_degradesLeafSubtreeWithoutStackOverflowOrDataLoss() {
        val sb = StringBuilder()
        repeat(20) { sb.append("""{"n":""") }
        sb.append("\"deep_leaf\"")
        repeat(20) { sb.append('}') }

        val root = parseStructuredJsonOrNull(sb.toString())
        assertNotNull(root)

        var current: LogStructuredNode = root!!
        var depth = 0
        while (current is LogStructuredNode.Obj) {
            depth++
            current = current.fields.single().value
        }
        assertEquals(STRUCTURED_MAX_DEPTH, depth)
        val degraded = current as LogStructuredNode.TextVal
        assertTrue("降级文本必须保留最深层字段值，0 数据丢失", degraded.value.contains("deep_leaf"))
    }

    @Test
    fun oversizeTextOver200k_skipsJsonParsingAndReturnsProse() {
        val payload = "{\"a\":\"" + "x".repeat(STRUCTURED_MAX_PARSE_CHARS + 10) + "\"}"
        assertNull(parseStructuredJsonOrNull(payload))
        val segments = extractStructuredSegments(payload)
        assertEquals(1, segments.size)
        assertTrue(segments.single() is LogRichSegment.Prose)
    }

    @Test
    fun extractFencedAndMalformedBlocks_preservesAllProseAndValidJson() {
        val text = """
            前文说明。
            ```json
            {"mood": "开心", "tags": ["晴天", "散步"]}
            ```
            中间散文。
            ```json
            {"broken": 
            ```
            后文结束。
        """.trimIndent()

        val segments = extractStructuredSegments(text)
        assertEquals(3, segments.size)
        assertEquals(LogRichSegment.Prose("前文说明。"), segments[0])
        val structured = segments[1] as LogRichSegment.Structured
        assertTrue(structured.node is LogStructuredNode.Obj)
        val tail = segments[2] as LogRichSegment.Prose
        assertTrue("畸形代码块应原样保留在散文里不吞字", tail.text.contains(""""broken":"""))
        assertTrue(tail.text.contains("后文结束。"))
    }

    @Test
    fun extractTrailingObject_handlesEscapedBracesInStrings() {
        val text = """
            这是一段前言。
            {"reply":"带着花括号 } 的内容","score":9}
        """.trimIndent()

        val segments = extractStructuredSegments(text)
        assertEquals(2, segments.size)
        assertEquals(LogRichSegment.Prose("这是一段前言。"), segments[0])
        val structured = segments[1] as LogRichSegment.Structured
        val obj = structured.node as LogStructuredNode.Obj
        assertEquals("带着花括号 } 的内容", (obj.fields[0].value as LogStructuredNode.TextVal).value)
    }

    @Test
    fun isPrimitiveArrayAndFriendlyFieldAndHitCount() {
        val primArr = LogStructuredNode.Arr(
            listOf(LogStructuredNode.TextVal("a"), LogStructuredNode.NumberVal("2")),
        )
        val emptyArr = LogStructuredNode.Arr(emptyList())
        val objArr = LogStructuredNode.Arr(
            listOf(LogStructuredNode.Obj(listOf(LogStructuredNode.Field("k", LogStructuredNode.TextVal("v"))))),
        )
        assertTrue(isPrimitiveArray(primArr))
        assertFalse(isPrimitiveArray(emptyArr))
        assertFalse(isPrimitiveArray(objArr))

        assertEquals(R.string.slog_field_mood, friendlyFieldLabelRes("  MOOD "))
        assertNull(friendlyFieldLabelRes("totally_unknown_field_xyz"))

        val node = parseStructuredJsonOrNull("""{"note":"Hello world","items":[{"title":"hello"}]}""")!!
        assertEquals(2, countStructuredHits(node, "HELLO"))
        assertEquals(0, countStructuredHits(node, "   "))
    }

    @Test
    fun extractTrailingObject_survivesUnmatchedQuotesAndBracesInPrecedingProse() {
        val text = "身高 5\"10 且前文带未闭合花括号 {嘿嘿\n{\"mood\":\"平静\",\"score\":8}"
        val segments = extractStructuredSegments(text)
        assertEquals(2, segments.size)
        assertEquals(LogRichSegment.Prose("身高 5\"10 且前文带未闭合花括号 {嘿嘿"), segments[0])
        val structured = segments[1] as LogRichSegment.Structured
        val obj = structured.node as LogStructuredNode.Obj
        assertEquals("平静", (obj.fields[0].value as LogStructuredNode.TextVal).value)
        assertEquals("8", (obj.fields[1].value as LogStructuredNode.NumberVal).raw)
    }

    @Test
    fun countStructuredHits_handlesUnicodeCaseExpansionWithoutDrift() {
        val node = parseStructuredJsonOrNull("""{"note":"\u0130stanbul hello \u0130HELLO"}""")!!
        assertEquals(2, countStructuredHits(node, "hello"))
    }
}
