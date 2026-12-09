package com.situ.aichat.ui.chat

import com.situ.aichat.data.remote.llm.LlmError

/**
 * 工具流异常分诊纯函数：
 * 仅 HTTP `400` / `422` 且错误体不像媒体拒收（图片/音频/多模态不支持）时，才允许降级纯文本重试并触发会话熔断；
 * 401/402/403/429/5xx/超时/网络错/媒体 400 一律直接上抛（其中媒体 400/422 交卷一外层 `MediaFallbackPolicy` 处理）。
 */
internal object ToolFallbackPolicy {

    private val MEDIA_REJECTION_REGEX = Regex(
        "image_url|input_audio|vision|multimodal|audio.*not support|image.*not support",
        RegexOption.IGNORE_CASE,
    )

    fun isLikelyMediaRejection(body: String?): Boolean =
        !body.isNullOrBlank() && MEDIA_REJECTION_REGEX.containsMatchIn(body)

    fun shouldFallbackToPlainText(error: Exception): Boolean =
        error is LlmError.Http &&
            error.statusCode in setOf(400, 422) &&
            !isLikelyMediaRejection(error.bodySummary)
}
