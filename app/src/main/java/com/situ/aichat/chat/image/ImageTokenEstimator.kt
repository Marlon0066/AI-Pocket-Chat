package com.situ.aichat.chat.image

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.prompt.TokenEstimator
import com.situ.aichat.prompt.memory.MemoryService

/**
 * 视觉图片 Token 估算、多模态消息字数/Token 核算、长截图比例识别与极细图护栏（纯函数单源）。
 *
 * 锁定数值与图纸 §9 完全一致，供 `HotSessionPolicy`、`PromptBuilder.finalizeSegments`、
 * `ChatImageSender` 与 `TurnMediaAttachments` 共用。
 */
object ImageTokenEstimator {
    const val DEFAULT_IMAGE_TOKENS = 1500
    const val MIN_IMAGE_TOKENS = 256
    const val MAX_IMAGE_TOKENS = 2048
    const val DEFAULT_AUDIO_TOKENS = 500
    const val LONG_SCREENSHOT_RATIO = 3.0f
    const val LONG_SCREENSHOT_MIN_LONG_EDGE = 1500
    const val MIN_VISION_SHORT_EDGE = 28
    const val MAX_VISION_ASPECT_RATIO = 20f

    /** 按像素面积近似视觉 Token：`((w * h) / 750).coerceIn(256, 2048)`，未知宽高返 [DEFAULT_IMAGE_TOKENS]。 */
    fun estimateImageTokens(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return DEFAULT_IMAGE_TOKENS
        val approx = (width.toLong() * height.toLong()) / 750L
        return approx.coerceIn(MIN_IMAGE_TOKENS.toLong(), MAX_IMAGE_TOKENS.toLong()).toInt()
    }

    /** 长截图识别：长短边比 ≥ 3.0 且长边 ≥ 1500px，用于触发温和轻提示。 */
    fun isLongScreenshot(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val longest = maxOf(width, height)
        val shortest = minOf(width, height)
        return longest >= LONG_SCREENSHOT_MIN_LONG_EDGE &&
            (longest.toFloat() / shortest.toFloat()) >= LONG_SCREENSHOT_RATIO
    }

    /** 视觉模型安全比例护栏：短边 ≥ 28px 且长宽比 ≤ 20:1；不满足时跳过直传 ImageUrl 改退化为文本摘要防 400。 */
    fun isWithinVisionAspectGuard(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val longest = maxOf(width, height)
        val shortest = minOf(width, height)
        return shortest >= MIN_VISION_SHORT_EDGE &&
            (longest.toFloat() / shortest.toFloat()) <= MAX_VISION_ASPECT_RATIO
    }

    data class MessagesEstimate(val chars: Int, val tokens: Int)

    /** 统计整组 `ChatMessageDto` 的文本字符数与总 Token（包含 `contentParts` 里的图片/语音视觉估值）。 */
    fun estimateMessages(messages: List<ChatMessageDto>): MessagesEstimate {
        var chars = 0
        var tokens = 0
        for (msg in messages) {
            val parts = msg.contentParts
            if (parts != null) {
                for (part in parts) {
                    when (part) {
                        is ChatContentPart.Text -> {
                            chars += part.text.length
                            tokens += TokenEstimator.estimate(part.text)
                        }
                        is ChatContentPart.ImageUrl -> tokens += DEFAULT_IMAGE_TOKENS
                        is ChatContentPart.InputAudio -> tokens += DEFAULT_AUDIO_TOKENS
                    }
                }
            } else {
                val text = msg.content.orEmpty()
                chars += text.length
                tokens += TokenEstimator.estimate(text)
            }
        }
        return MessagesEstimate(chars = chars, tokens = tokens)
    }

    /**
     * 供 `HotSessionPolicy.estimateHistoryTokens` 估算单条历史消息 Token：
     * - 最近窗口内附挂原图的图片消息按 [DEFAULT_IMAGE_TOKENS] + 可选配文核算；
     * - 更早退化图片（及纯文本备份还原行）按渲染后摘要文本核算。
     */
    fun estimateHistoryMessageTokens(
        message: MessageEntity,
        countAsAttachedImage: Boolean,
    ): Int {
        if (countAsAttachedImage && message.imageRelativePath != null) {
            val caption = message.content.trim()
                .takeUnless { it == MessageContentSentinels.IMAGE_PLACEHOLDER }
                .orEmpty()
            return DEFAULT_IMAGE_TOKENS + TokenEstimator.estimate(caption)
        }
        if (ImageDualSummaryParser.isImageMessageRow(message)) {
            return TokenEstimator.estimate(
                MemoryService.renderImageSemantics(message.content, message.mediaMemorySummary),
            )
        }
        return TokenEstimator.estimate(message.content)
    }
}
