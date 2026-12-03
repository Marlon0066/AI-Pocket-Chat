package com.situ.aichat.story

/**
 * 渲染前最终安全网：清除老章遗留的半角/全角原始方括号标签与尾部 `---METADATA---` 残渣。
 *
 * **只在显示路径生效，绝不写回 DB**：4 个消费点（阅读器纯纸本块 / 世界书扫描 / 档案摘要 / TXT 导出）
 * 一处改动全部受益，历史已落库的坏章立刻在显示层变干净。不含残渣的文本输出逐字节不变。
 */
internal object StoryTextSanitizer {

    /** 半角方括号标签：可选 `/` + 字母/下划线开头标识符 + 可选 `:值`（Android ICU 安全）。 */
    private val tagPattern = Regex("""\[/?[a-zA-Z_][a-zA-Z0-9_]*(?::[^\]]*)?\]""")

    /** 全角方括号旧标签（如 `［text:whisper］`、`［/text］` · Android ICU 安全）。 */
    private val fullwidthTagPattern = Regex(
        """［\s*/?[a-zA-Z_][a-zA-Z0-9_]*(?:[:：][^］]*)?］""",
        RegexOption.IGNORE_CASE,
    )

    private val separatorPatterns = listOf(
        "---METADATA---",
        "---metadata---",
        "---Metadata---",
        "===METADATA===",
        "— METADATA —",
        "METADATA:",
        "METADATA",
    )

    /** 历史退役 METADATA 35 个英文字段白名单（专用于剥离无分隔符老章尾部残渣，绝不收录中文词以免误伤正文）。 */
    internal val legacyMetadataKeyWhitelist: Set<String> = setOf(
        "title", "teaser", "mood", "summary",
        "currentarc", "current_arc", "characterstates", "character_states",
        "openthreads", "open_threads", "nextchapterbeats", "next_chapter_beats",
        "haschoice", "has_choice", "choiceprompt", "choice_prompt",
        "choicea", "choiceb", "choicec", "choiced",
        "choice_a", "choice_b", "choice_c", "choice_d",
        "choiceoptions", "choice_options", "options",
        "isending", "is_ending",
        "intimacyupdates", "intimacy_updates",
        "sceneendstate", "scene_end_state",
        "scenetag", "scene_tag",
    )

    fun sanitize(text: String): String {
        val withoutTags = tagPattern.replace(fullwidthTagPattern.replace(text, ""), "")
        return stripTrailingMetadata(withoutTags)
            .replace("\n\n\n", "\n\n")
            .trim()
    }

    /**
     * 渲染层尾部元数据残渣剥离（只在显示路径用，绝不写回 DB）：
     * 1. 分隔符命中且元数据侧首个非空行是白名单英文字段行 → 取正文部分；
     * 2. 无分隔符但尾部连续行全为白名单英文字段/疑似分隔符/空行且切完仍有正文 → 取正文部分；
     * 3. 均未命中 → 原样返回。
     */
    internal fun stripTrailingMetadata(text: String): String {
        val (contentPart, metadataPart) = splitByMetadataSeparator(text)
        if (metadataPart != null) {
            val firstMetaLine = metadataPart.lines().firstOrNull { it.isNotBlank() }?.trim()
            if (firstMetaLine != null && isWhitelistedFieldLine(firstMetaLine)) return contentPart.trim()
        }
        val (trailingContent, trailingMetadata) = splitByTrailingMetadataBlock(text)
        if (trailingMetadata != null) return trailingContent
        return text
    }

    private fun splitByMetadataSeparator(text: String): Pair<String, String?> {
        for (separator in separatorPatterns) {
            val idx = text.indexOf(separator, ignoreCase = true)
            if (idx >= 0) {
                val content = text.substring(0, idx)
                val metadata = text.substring(idx + separator.length)
                if (metadata.trim().isNotEmpty()) return content to metadata
            }
        }
        return text to null
    }

    private fun splitByTrailingMetadataBlock(text: String): Pair<String, String?> {
        val lines = text.lines()
        var blockStart = -1
        var sawFieldLine = false
        var index = lines.lastIndex
        while (index >= 0) {
            val line = lines[index].trim()
            when {
                line.isEmpty() -> Unit
                isWhitelistedFieldLine(line) -> {
                    blockStart = index
                    sawFieldLine = true
                }
                isMetadataSeparatorLine(line) -> blockStart = index
                else -> break
            }
            index--
        }
        if (!sawFieldLine || blockStart < 0) return text to null
        val content = lines.subList(0, blockStart).joinToString("\n").trim()
        if (content.isEmpty()) return text to null
        return content to lines.subList(blockStart, lines.size).joinToString("\n")
    }

    private fun isWhitelistedFieldLine(trimmedLine: String): Boolean {
        val halfIdx = trimmedLine.indexOf(':')
        val fullIdx = trimmedLine.indexOf('：')
        val colonIdx = when {
            halfIdx < 0 -> fullIdx
            fullIdx < 0 -> halfIdx
            else -> minOf(halfIdx, fullIdx)
        }
        if (colonIdx < 0) return false
        val cleanedKey = trimmedLine.substring(0, colonIdx)
            .trim()
            .trim('-', '*', '•', '"', '\'', '“', '”', ' ')
            .lowercase()
        return cleanedKey in legacyMetadataKeyWhitelist
    }

    private fun isMetadataSeparatorLine(trimmedLine: String): Boolean {
        val stripped = trimmedLine
            .filterNot { it == '-' || it == '=' || it == '—' || it == ' ' || it == '\t' }
            .lowercase()
        return stripped == "metadata" || stripped == "metadata:"
    }
}
