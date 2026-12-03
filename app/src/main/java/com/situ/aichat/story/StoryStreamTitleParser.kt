package com.situ.aichat.story

/**
 * 纯正文协议 `# 标题` 首行解析与正文净化（故事重构卷一 §3.5 · 零依赖纯函数）。
 *
 * 与 [StoryStaticBaseBuilder.PURE_PROSE_OUTPUT_FORMAT] 构成同包单源协议：
 * - 流式期：首行以 `#` 开头且尚未收到 `\n` 时返回 `pendingTitleLine = true` 防半截标题闪烁；
 * - 落库期：漏标题 fail-safe 兜底 `第${chapterNumber}章`，并剥离 `<think>` 与旧 `[tag:...]` 残渣。
 */
internal object StoryStreamTitleParser {

    const val MAX_TITLE_CHARS = 40

    /** 兼容 `# 标题` / `## 标题` / `### 标题`（仅基础 ASCII 语法，Android ICU 完全兼容）。 */
    private val TITLE_LINE_REGEX = Regex("""^#{1,3}\s*(.+)$""")

    data class LiveParse(
        val title: String?,
        val body: String,
        val pendingTitleLine: Boolean,
    )

    data class FinalParse(
        val title: String,
        val body: String,
    )

    /** 流式期间增量解析：返回当前已稳定的标题、净化正文及是否仍在等待首行换行。 */
    fun parseLive(rawStreamText: String): LiveParse {
        val cleaned = StoryTextCleaning.cleanContentThinkingTags(rawStreamText).trimStart('\r', '\n')
        if (cleaned.isEmpty()) return LiveParse(title = null, body = "", pendingTitleLine = false)

        val nl = cleaned.indexOf('\n')
        if (nl < 0) {
            if (cleaned.trimStart().startsWith("#")) {
                return LiveParse(title = null, body = "", pendingTitleLine = true)
            }
            return LiveParse(
                title = null,
                body = StoryTextSanitizer.sanitize(cleaned),
                pendingTitleLine = false,
            )
        }

        val firstLine = cleaned.substring(0, nl).trim()
        val match = TITLE_LINE_REGEX.matchEntire(firstLine)
        if (match != null) {
            val extractedTitle = match.groupValues[1].trim().take(MAX_TITLE_CHARS).ifEmpty { null }
            val body = StoryTextSanitizer.sanitize(cleaned.substring(nl + 1))
            return LiveParse(title = extractedTitle, body = body, pendingTitleLine = false)
        }
        return LiveParse(
            title = null,
            body = StoryTextSanitizer.sanitize(cleaned),
            pendingTitleLine = false,
        )
    }

    /** 生成结束落库解析：提取最终标题（缺失兜底 `第N章`）与净化后纯正文。 */
    fun finalizeTitleAndBody(rawFullText: String, chapterNumber: Int): FinalParse {
        val live = parseLive(rawFullText)
        val fallbackTitle = "第${chapterNumber}章"
        if (live.pendingTitleLine) {
            val singleLine = StoryTextCleaning.cleanContentThinkingTags(rawFullText).trim()
            val match = TITLE_LINE_REGEX.matchEntire(singleLine)
            val title = match?.groupValues?.get(1)?.trim()?.take(MAX_TITLE_CHARS)?.ifEmpty { null }
                ?: fallbackTitle
            return FinalParse(title = title, body = "")
        }
        val title = live.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
        return FinalParse(title = title, body = live.body)
    }
}
