package com.situ.aichat.ui.chat

import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * T1-7：`MediaFallbackPolicy` 媒体降级精准分诊单测（E10）。
 */
class MediaFallbackPolicyTest {

    private val withImage = listOf(
        ChatMessageDto(
            role = "user",
            contentParts = listOf(
                ChatContentPart.ImageUrl("data:image/jpeg;base64,QQ=="),
                ChatContentPart.Text("看这张图"),
            ),
        ),
    )
    private val textOnly = listOf(
        ChatMessageDto(role = "user", content = "普通纯文字消息"),
    )

    @Test
    fun `仅 HTTP 400 与 422 且实发含媒体时才允许剥媒体重试`() {
        assertTrue(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(400, "bad image"), withImage, alreadyStripped = false))
        assertTrue(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(422, "unprocessable"), withImage, alreadyStripped = false))

        // 429 / 500 / 502 / 超时 / IO 异常绝不剥媒体
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(429, "rate limit"), withImage, alreadyStripped = false))
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(500, "server error"), withImage, alreadyStripped = false))
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(502, "bad gateway"), withImage, alreadyStripped = false))
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(SocketTimeoutException("timeout"), withImage, alreadyStripped = false))
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(IOException("reset"), withImage, alreadyStripped = false))

        // 实发纯文本不触发剥媒体
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(400, "bad req"), textOnly, alreadyStripped = false))
        // 已剥过一次绝不二次剥离
        assertFalse(MediaFallbackPolicy.shouldRetryWithoutMedia(LlmError.Http(400, "bad req"), withImage, alreadyStripped = true))
    }

    @Test
    fun `剥离媒体提示分诊_仅本轮实际被剥才弹对应提示_仅剥历史媒体静默不弹窗`() {
        // 本轮发图被剥 -> IMAGE
        assertEquals(
            MediaFallbackPolicy.ToastKind.IMAGE,
            MediaFallbackPolicy.resolveFallbackToast(
                attachedImageUuids = setOf("old_img", "cur_img"),
                attachedAudioUuids = emptySet(),
                turnUserMessageUuids = setOf("cur_img", "cur_txt"),
            ),
        )
        // 本轮发语音被剥 -> AUDIO
        assertEquals(
            MediaFallbackPolicy.ToastKind.AUDIO,
            MediaFallbackPolicy.resolveFallbackToast(
                attachedImageUuids = setOf("old_img"),
                attachedAudioUuids = setOf("cur_audio"),
                turnUserMessageUuids = setOf("cur_audio"),
            ),
        )
        // 本轮纯文字、仅历史旧图/旧语音被剥 -> NONE（绝不误弹「不支持语音输入」）
        assertEquals(
            MediaFallbackPolicy.ToastKind.NONE,
            MediaFallbackPolicy.resolveFallbackToast(
                attachedImageUuids = setOf("old_img"),
                attachedAudioUuids = setOf("old_audio"),
                turnUserMessageUuids = setOf("cur_txt"),
            ),
        )
    }
}
