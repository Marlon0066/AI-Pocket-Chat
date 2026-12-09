package com.situ.aichat.chat.image

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.util.ThinkTagStripper
import java.util.Locale

/**
 * 永久图片短编号单源：展示形态恒为 `#img_<6位小写十六进制>`（例如 `#img_a3f8b2`）。
 * 卷一用于历史退场图片文本锚定，卷三 Agent `view_image` 用 [matches] 反查原图。
 */
object ImageShortId {
    const val PREFIX = "#img_"
    private const val HEX_LENGTH = 6

    fun of(messageUuid: String): String {
        val hex = extractHex(messageUuid)
        return "$PREFIX$hex"
    }

    fun matches(messageUuid: String, candidate: String): Boolean {
        val target = extractHex(messageUuid)
        val normalized = candidate.trim()
            .lowercase(Locale.ROOT)
            .removePrefix("#")
            .removePrefix("img_")
            .replace("-", "")
            .take(HEX_LENGTH)
        return target.isNotEmpty() && target == normalized
    }

    private fun extractHex(uuid: String): String =
        uuid.trim().replace("-", "").lowercase(Locale.ROOT).take(HEX_LENGTH)
}

/** 双层识图解析结果：[brief] 落 Room `mediaMemorySummary`，[detail] 落 [ImageDetailCache]。 */
data class DualImageSummary(
    val brief: String,
    val detail: String,
)

/**
 * 双层识图输出解析器 + 纯文本备份图片行单源谓词 + 历史/失效图文本格式化器。
 *
 * 锁定段头：`【简述】` / `【细节】`；保底 [brief] 长度 ≥ 8（当正文充足时）以跨过
 * `VectorMemoryService.MIN_CONTENT_LENGTH = 8` 向量嵌入门槛。
 */
object ImageDualSummaryParser {
    const val BRIEF_HEADER = "【简述】"
    const val DETAIL_HEADER = "【细节】"
    private const val MIN_BRIEF_LENGTH = 8
    private const val FALLBACK_BRIEF_MAX_CHARS = 60
    private const val FALLBACK_DETAIL_MAX_CHARS = 260

    fun parse(raw: String): DualImageSummary {
        val cleaned = ThinkTagStripper.strip(raw).trim()
        if (cleaned.isEmpty()) return DualImageSummary(brief = "", detail = "")

        val briefIdx = cleaned.indexOf(BRIEF_HEADER)
        val detailIdx = cleaned.indexOf(DETAIL_HEADER)

        var brief = ""
        var detail = ""

        when {
            briefIdx >= 0 && detailIdx >= 0 -> {
                if (briefIdx < detailIdx) {
                    brief = cleanSection(cleaned.substring(briefIdx + BRIEF_HEADER.length, detailIdx))
                    detail = cleanSection(cleaned.substring(detailIdx + DETAIL_HEADER.length))
                } else {
                    detail = cleanSection(cleaned.substring(detailIdx + DETAIL_HEADER.length, briefIdx))
                    brief = cleanSection(cleaned.substring(briefIdx + BRIEF_HEADER.length))
                }
            }
            briefIdx >= 0 -> {
                val body = cleanSection(cleaned.substring(briefIdx + BRIEF_HEADER.length))
                brief = firstLineOrPrefix(body)
                detail = body.take(FALLBACK_DETAIL_MAX_CHARS)
            }
            detailIdx >= 0 -> {
                val body = cleanSection(cleaned.substring(detailIdx + DETAIL_HEADER.length))
                detail = body.take(FALLBACK_DETAIL_MAX_CHARS)
                brief = detail.take(FALLBACK_BRIEF_MAX_CHARS)
            }
            else -> {
                detail = cleaned.take(FALLBACK_DETAIL_MAX_CHARS)
                brief = firstLineOrPrefix(cleaned)
            }
        }

        if (brief.length < MIN_BRIEF_LENGTH && detail.isNotEmpty()) {
            brief = detail.take(FALLBACK_BRIEF_MAX_CHARS)
        }
        if (detail.isEmpty() && brief.isNotEmpty()) {
            detail = brief
        }
        return DualImageSummary(brief = brief, detail = detail)
    }

    /**
     * 纯文本备份（`includeMedia = false`）还原后的老图片行没有本地 `imageRelativePath`，
     * 但仍保留 `[图片]` 哨兵与非空 `mediaMemorySummary`；单源识别避免下游裸漏 `[图片]`。
     */
    fun isTextOnlyRestoredImage(content: String, mediaMemorySummary: String): Boolean =
        content.trim() == MessageContentSentinels.IMAGE_PLACEHOLDER && mediaMemorySummary.isNotBlank()

    fun isImageMessageRow(message: MessageEntity): Boolean =
        message.imageRelativePath != null ||
            isTextOnlyRestoredImage(message.content, message.mediaMemorySummary)

    /** 历史退场或加载失败图片的文本占位（带永久短编号，禁用系统记录/XML 包装防触发检测器）。 */
    fun formatDegradedImageText(
        content: String,
        mediaMemorySummary: String,
        messageUuid: String,
        failed: Boolean = false,
    ): String {
        val trimmedContent = content.trim()
        val isPlaceholder = trimmedContent.isEmpty() || trimmedContent == MessageContentSentinels.IMAGE_PLACEHOLDER
        if (failed) {
            return if (isPlaceholder) {
                "发送了一张图片（图片加载失败，暂时看不到画面）"
            } else {
                "$trimmedContent（附带一张图片，但图片加载失败，暂时看不到画面）"
            }
        }
        return MemoryService.renderImageSemantics(
            content = content,
            mediaMemorySummary = mediaMemorySummary,
            shortId = ImageShortId.of(messageUuid),
        )
    }

    /** 纯文本借眼末尾守卫文案（图纸 §3.3 逐字锁定；放于 chat/image 层避免 prompt 反向依赖 ui）。 */
    const val BRIDGE_GUARD_NORMAL =
        "上方照片的画面描述即为你亲眼看到的内容，请像真的看到照片一样自然聊天；不要说「我看不到图片/根据文字描述」，也不要编造未提及的细节。"
    const val BRIDGE_GUARD_FAILED =
        "若某张图片标明加载失败看不到画面，请自然告诉对方图片没刷出来，绝不要猜测或编造图片内容。"

    fun buildBridgeGuardPrompt(hasDetails: Boolean, hasFailed: Boolean): String = when {
        hasDetails && hasFailed -> "$BRIDGE_GUARD_NORMAL\n$BRIDGE_GUARD_FAILED"
        hasFailed -> BRIDGE_GUARD_FAILED
        else -> BRIDGE_GUARD_NORMAL
    }

    private fun cleanSection(raw: String): String =
        raw.trimStart(':', '：', ' ', '\t', '\r', '\n').trim()

    private fun firstLineOrPrefix(text: String): String {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return firstLine.ifEmpty { text }.take(FALLBACK_BRIEF_MAX_CHARS)
    }
}
