package com.situ.aichat.data.remote.llm

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-3（故事重构卷一 §7 · E14）：[OpenRouterCacheControl] TTL 分档与 [ChatMessageDtoSerializer] 往返测试。
 */
class OpenRouterCacheControlTtlTest {

    private val json = Json { encodeDefaults = false; explicitNulls = false }

    @Test
    fun ephemeral5m_serializesWithoutTtlField_byteIdenticalToLegacy() {
        val messages = listOf(
            ChatMessageDto(role = "system", content = "静态底座"),
            ChatMessageDto(role = "user", content = "第一章尾针"),
            ChatMessageDto(role = "assistant", content = "第一章正文"),
            ChatMessageDto(role = "user", content = "第二章尾针"),
        )
        val injected = OpenRouterCacheControl.injectBreakpoints(messages, OpenRouterCacheControlMode.EPHEMERAL_5M)

        val sysJson = json.encodeToString(ChatMessageDto.serializer(), injected[0])
        assertTrue(sysJson.contains("""{"type":"ephemeral"}"""))
        assertFalse("5m 档严禁输出 ttl 字段", sysJson.contains(""""ttl""""))

        val histJson = json.encodeToString(ChatMessageDto.serializer(), injected[2])
        assertTrue(histJson.contains("""{"type":"ephemeral"}"""))
        assertFalse(histJson.contains(""""ttl""""))

        // 末条 user 不带断点
        assertNull(injected[3].contentParts)
        assertEquals("第二章尾针", injected[3].content)
    }

    @Test
    fun ephemeral1h_serializesWithTtl1h_andRoundTripsCleanly() {
        val messages = listOf(
            ChatMessageDto(role = "system", content = "静态底座"),
            ChatMessageDto(role = "user", content = "首章尾针"),
        )
        val injected = OpenRouterCacheControl.injectBreakpoints(messages, OpenRouterCacheControlMode.EPHEMERAL_1H)

        val sysJson = json.encodeToString(ChatMessageDto.serializer(), injected[0])
        assertTrue(sysJson.contains("""{"type":"ephemeral","ttl":"1h"}"""))

        val decoded = json.decodeFromString(ChatMessageDto.serializer(), sysJson)
        val part = decoded.contentParts!!.single() as ChatContentPart.Text
        assertEquals(CacheControlDto("ephemeral", "1h"), part.cacheControl)
        assertEquals("静态底座", part.text)
    }

    @Test
    fun disabledMode_injectsZeroBreakpoints() {
        val messages = listOf(
            ChatMessageDto(role = "system", content = "整理系统提示"),
            ChatMessageDto(role = "user", content = "整理输入"),
        )
        val result = OpenRouterCacheControl.injectBreakpoints(messages, OpenRouterCacheControlMode.DISABLED)
        assertEquals(messages, result)
        assertNull(result[0].contentParts)
        assertNull(result[1].contentParts)
    }

    @Test
    fun roundTrip_ephemeral5m_keepsNullTtl() {
        val msg = ChatMessageDto(
            role = "system",
            contentParts = listOf(ChatContentPart.Text("hi", CacheControlDto.EPHEMERAL)),
        )
        val raw = json.encodeToString(ChatMessageDto.serializer(), msg)
        val decoded = json.decodeFromString(ChatMessageDto.serializer(), raw)
        val part = decoded.contentParts!!.single() as ChatContentPart.Text
        assertEquals("ephemeral", part.cacheControl?.type)
        assertNull(part.cacheControl?.ttl)
    }
}
