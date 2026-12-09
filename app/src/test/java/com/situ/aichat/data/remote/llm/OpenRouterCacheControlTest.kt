package com.situ.aichat.data.remote.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * T1-9（卷二 §3.4 · E14）：OpenRouter Claude 显式 `ephemeral` 断点注入纯函数单测。
 */
class OpenRouterCacheControlTest {

    private fun sys(t: String) = ChatMessageDto(role = "system", content = t)
    private fun user(t: String) = ChatMessageDto(role = "user", content = t)
    private fun asst(t: String) = ChatMessageDto(role = "assistant", content = t)

    private fun countBreakpoints(messages: List<ChatMessageDto>): Int =
        messages.sumOf { msg ->
            msg.contentParts.orEmpty().count { it is ChatContentPart.Text && it.cacheControl == CacheControlDto.EPHEMERAL }
        }

    @Test
    fun `空列表原样返回`() {
        val empty = emptyList<ChatMessageDto>()
        assertSame(empty, OpenRouterCacheControl.injectBreakpoints(empty))
    }

    @Test
    fun `仅系统前缀与一条用户消息_只在第0条注1处断点_不标最新user`() {
        val input = listOf(sys("PREFIX"), user("你好"))
        val out = OpenRouterCacheControl.injectBreakpoints(input)
        assertEquals(1, countBreakpoints(out))
        assertNull(out[0].content)
        assertEquals(listOf(ChatContentPart.Text("PREFIX", CacheControlDto.EPHEMERAL)), out[0].contentParts)
        assertEquals("你好", out[1].content)
        assertNull(out[1].contentParts)
    }

    @Test
    fun `多轮对话_恰注2处断点_前缀与倒数第二条非system_绝不超2处`() {
        val input = listOf(
            sys("PREFIX"),
            user("u1"),
            asst("a1"),
            user("u2"),
            asst("a2"),
            user("u3"),
            sys("TAIL_GUARD"),
        )
        val out = OpenRouterCacheControl.injectBreakpoints(input)
        assertEquals(2, countBreakpoints(out))
        assertEquals(listOf(ChatContentPart.Text("PREFIX", CacheControlDto.EPHEMERAL)), out[0].contentParts)
        assertEquals(listOf(ChatContentPart.Text("a2", CacheControlDto.EPHEMERAL)), out[4].contentParts)
        // 最新 user (u3) 与后置 system 均不挂断点
        assertNull(out[5].contentParts)
        assertNull(out[6].contentParts)
    }

    @Test
    fun `稳定点为多模态消息_挂在最后一个Text分片并保留图片分片`() {
        val multi = ChatMessageDto(
            role = "user",
            contentParts = listOf(
                ChatContentPart.ImageUrl("data:image/jpeg;base64,QQ=="),
                ChatContentPart.Text("看这张图"),
            ),
        )
        val input = listOf(sys("PREFIX"), multi, user("下一句"))
        val out = OpenRouterCacheControl.injectBreakpoints(input)
        assertEquals(2, countBreakpoints(out))
        assertEquals(
            listOf(
                ChatContentPart.ImageUrl("data:image/jpeg;base64,QQ=="),
                ChatContentPart.Text("看这张图", CacheControlDto.EPHEMERAL),
            ),
            out[1].contentParts,
        )
    }

    @Test
    fun `稳定点为纯toolCalls无文本_无更早历史时安全跳过不崩`() {
        val toolCallOnly = ChatMessageDto(
            role = "assistant",
            toolCalls = listOf(
                RequestToolCallDto("c1", "function", RequestToolCallFunctionDto("f", "{}")),
            ),
        )
        val input = listOf(sys("PREFIX"), toolCallOnly, user("继续"))
        val out = OpenRouterCacheControl.injectBreakpoints(input)
        assertEquals(1, countBreakpoints(out))
        assertEquals(toolCallOnly, out[1])
    }

    @Test
    fun `工具调用续轮_纯toolCalls前有历史消息_断点2回退至上一条含文本历史不白丢`() {
        val toolCallOnly = ChatMessageDto(
            role = "assistant",
            toolCalls = listOf(
                RequestToolCallDto("c1", "function", RequestToolCallFunctionDto("create_event", "{}")),
            ),
        )
        val toolResult = ChatMessageDto(role = "tool", content = "{\"ok\":true}", toolCallId = "c1")
        val input = listOf(sys("PREFIX"), user("u1"), asst("a1"), user("u2"), toolCallOnly, toolResult)
        val out = OpenRouterCacheControl.injectBreakpoints(input)
        assertEquals(2, countBreakpoints(out))
        assertEquals(listOf(ChatContentPart.Text("PREFIX", CacheControlDto.EPHEMERAL)), out[0].contentParts)
        assertEquals(listOf(ChatContentPart.Text("u2", CacheControlDto.EPHEMERAL)), out[3].contentParts)
        assertEquals(toolCallOnly, out[4])
        assertEquals(toolResult, out[5])
    }

    @Test
    fun `同轮多图合并消息_断点挂在末尾Text把前面所有ImageUrl全部罩入缓存前缀`() {
        val multiImages = ChatMessageDto(
            role = "user",
            contentParts = listOf(
                ChatContentPart.ImageUrl("data:image/jpeg;base64,IMG1"),
                ChatContentPart.ImageUrl("data:image/jpeg;base64,IMG2"),
                ChatContentPart.ImageUrl("data:image/jpeg;base64,IMG3"),
                ChatContentPart.Text("三张照片\n<time>2026-12-07 10:00</time>"),
            ),
        )
        val out = OpenRouterCacheControl.injectBreakpoints(listOf(sys("PREFIX"), multiImages, user("下一轮")))
        assertEquals(2, countBreakpoints(out))
        val parts = out[1].contentParts!!
        assertEquals(4, parts.size)
        val lastPart = parts.last() as ChatContentPart.Text
        assertEquals(CacheControlDto.EPHEMERAL, lastPart.cacheControl)
    }
}
