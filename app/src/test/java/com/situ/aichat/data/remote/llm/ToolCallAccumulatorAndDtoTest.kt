package com.situ.aichat.data.remote.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * T1-5（E7）：Gemini 并行 `index=0` 不同 `id` 不碰撞、`extra_content` 与 `reasoning_details` 序列化往返字节正确、
 * `mergeReasoningDetails` 合并规则。
 */
class ToolCallAccumulatorAndDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        isLenient = true
    }

    @Test
    fun `gemini parallel calls sharing index 0 with distinct ids do not collide and preserve extra_content`() {
        val sig1 = buildJsonObject {
            put("google", buildJsonObject { put("thought_signature", "sig_aaa") })
        }
        val sig2 = buildJsonObject {
            put("google", buildJsonObject { put("thought_signature", "sig_bbb") })
        }
        val acc = ToolCallAccumulator()
        acc.process(ToolCallChunk(index = 0, id = "call_1", functionName = "calendar_action", argumentChunk = "{\"action\":\"create_event\"", extraContent = sig1))
        acc.process(ToolCallChunk(index = 0, id = "call_1", argumentChunk = ",\"title\":\"A\"}"))
        acc.process(ToolCallChunk(index = 0, id = "call_2", functionName = "propose_future_meeting", argumentChunk = "{\"location\":\"咖啡店\"", extraContent = sig2))
        acc.process(ToolCallChunk(index = 0, id = "call_2", argumentChunk = "}"))

        val calls = acc.completedCalls()
        assertEquals(2, calls.size)
        assertEquals("call_1", calls[0].id)
        assertEquals("calendar_action", calls[0].name)
        assertEquals("""{"action":"create_event","title":"A"}""", calls[0].arguments)
        assertEquals(sig1, calls[0].extraContent)

        assertEquals("call_2", calls[1].id)
        assertEquals("propose_future_meeting", calls[1].name)
        assertEquals("""{"location":"咖啡店"}""", calls[1].arguments)
        assertEquals(sig2, calls[1].extraContent)
    }

    @Test
    fun `gemini parallel index 0 multi-chunk without id on continuation routes to remapped call`() {
        val acc = ToolCallAccumulator()
        acc.process(ToolCallChunk(index = 0, id = "call_1", functionName = "calendar_action", argumentChunk = """{"title":""""))
        acc.process(ToolCallChunk(index = 0, id = null, argumentChunk = """A"}"""))
        acc.process(ToolCallChunk(index = 0, id = "call_2", functionName = "record_promise", argumentChunk = """{"content":""""))
        acc.process(ToolCallChunk(index = 0, id = null, argumentChunk = """B"}"""))

        val calls = acc.completedCalls()
        assertEquals(2, calls.size)
        assertEquals("call_1", calls[0].id)
        assertEquals("""{"title":"A"}""", calls[0].arguments)
        assertEquals("call_2", calls[1].id)
        assertEquals("""{"content":"B"}""", calls[1].arguments)
    }

    @Test
    fun `request tool call extra_content serializes and round-trips byte-exact`() {
        val sig = buildJsonObject {
            put("google", buildJsonObject { put("thought_signature", "enc_xyz") })
        }
        val msg = ChatMessageDto(
            role = "assistant",
            content = "",
            toolCalls = listOf(
                RequestToolCallDto(
                    id = "call_g1",
                    type = "function",
                    function = RequestToolCallFunctionDto(name = "calendar_action", arguments = """{"a":1}"""),
                    extraContent = sig,
                ),
            ),
        )
        val encoded = json.encodeToString(ChatMessageDto.serializer(), msg)
        assertEquals(
            """{"role":"assistant","content":"","tool_calls":[{"id":"call_g1","type":"function","function":{"name":"calendar_action","arguments":"{\"a\":1}"},"extra_content":{"google":{"thought_signature":"enc_xyz"}}}]}""",
            encoded,
        )
        val decoded = json.decodeFromString(ChatMessageDto.serializer(), encoded)
        assertEquals(msg, decoded)
    }

    @Test
    fun `chat message reasoning_details serializes when non-null, omits when null, and round-trips`() {
        val details = buildJsonArray {
            add(buildJsonObject {
                put("type", "reasoning.encrypted")
                put("data", "opaque_blob_1")
            })
        }
        val withDetails = ChatMessageDto(
            role = "assistant",
            content = "",
            reasoningDetails = details,
        )
        val encoded = json.encodeToString(ChatMessageDto.serializer(), withDetails)
        assertEquals(
            """{"role":"assistant","content":"","reasoning_details":[{"type":"reasoning.encrypted","data":"opaque_blob_1"}]}""",
            encoded,
        )
        val decoded = json.decodeFromString(ChatMessageDto.serializer(), encoded)
        assertEquals(withDetails, decoded)

        val withoutDetails = ChatMessageDto(role = "assistant", content = "你好")
        assertEquals("""{"role":"assistant","content":"你好"}""", json.encodeToString(ChatMessageDto.serializer(), withoutDetails))
    }

    @Test
    fun `stream delta decodes extra_content and reasoning_details`() {
        val rawChunk = """{"choices":[{"delta":{"reasoning_details":[{"type":"reasoning.text","text":"step1"}],"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"f","arguments":"{}"},"extra_content":{"google":{"thought_signature":"ts1"}}}]}}]}"""
        val chunk = json.decodeFromString(StreamChunkDto.serializer(), rawChunk)
        val delta = chunk.choices.single().delta
        assertEquals(
            buildJsonArray { add(buildJsonObject { put("type", "reasoning.text"); put("text", "step1") }) },
            delta.reasoningDetails,
        )
        assertEquals(
            buildJsonObject { put("google", buildJsonObject { put("thought_signature", "ts1") }) },
            delta.toolCalls?.single()?.extraContent,
        )
    }

    @Test
    fun `mergeReasoningDetails handles empty, arrays, and fallback non-array`() {
        assertNull(mergeReasoningDetails(emptyList()))

        val a1 = buildJsonArray { add(buildJsonObject { put("id", 1) }) }
        val a2 = buildJsonArray { add(buildJsonObject { put("id", 2) }); add(buildJsonObject { put("id", 3) }) }
        val merged = mergeReasoningDetails(listOf(a1, a2)) as JsonArray
        assertEquals(3, merged.size)
        assertEquals(
            buildJsonArray {
                add(buildJsonObject { put("id", 1) })
                add(buildJsonObject { put("id", 2) })
                add(buildJsonObject { put("id", 3) })
            },
            merged,
        )

        val obj1 = buildJsonObject { put("step", 1) }
        val obj2 = JsonPrimitive("final_sig")
        assertEquals(obj2, mergeReasoningDetails(listOf(obj1, obj2)))
    }
}
