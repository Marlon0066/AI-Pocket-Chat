package com.situ.aichat.ui.chat

import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmError

/**
 * 媒体降级重试与轻提示精准分诊（纯函数单源，图纸 §3.4 / E10）：
 * - 是否真的挂了媒体：按最终发送的 `chatMessages` 实际 `contentParts` 判定（不看历史预取）；
 * - 是否允许剥媒体重试：仅对 HTTP 400 / 422 拒收媒体放行一次（429 / 5xx / 超时绝不剥媒体）；
 * - 降级成功后的提示分诊：仅当「本轮用户消息」实际有图片或语音被剥离时才弹对应提示，
 *   若仅剥离了历史旧媒体则静默成功、绝不误弹「不支持语音输入」。
 */
internal object MediaFallbackPolicy {

    enum class ToastKind { IMAGE, AUDIO, NONE }

    private val REJECT_MEDIA_STATUS_CODES = setOf(400, 422)

    fun hasActualMedia(messages: List<ChatMessageDto>): Boolean =
        messages.any { msg ->
            msg.contentParts.orEmpty().any {
                it is ChatContentPart.ImageUrl || it is ChatContentPart.InputAudio
            }
        }

    fun shouldRetryWithoutMedia(
        error: Exception,
        sentMessages: List<ChatMessageDto>,
        alreadyStripped: Boolean,
    ): Boolean {
        if (alreadyStripped) return false
        if (error !is LlmError.Http) return false
        if (error.statusCode !in REJECT_MEDIA_STATUS_CODES) return false
        return hasActualMedia(sentMessages)
    }

    fun resolveFallbackToast(
        attachedImageUuids: Set<String>,
        attachedAudioUuids: Set<String>,
        turnUserMessageUuids: Set<String>,
    ): ToastKind = when {
        attachedImageUuids.any { it in turnUserMessageUuids } -> ToastKind.IMAGE
        attachedAudioUuids.any { it in turnUserMessageUuids } -> ToastKind.AUDIO
        else -> ToastKind.NONE
    }
}
