package com.situ.aichat.story

/**
 * 极简纯纸本阅读器渲染块（故事重构卷二 §3.1）。
 *
 * 彻底摒弃旧版 7 种 `[text:style]` 变色/斜体/抖动特效，仅保留纯衬线段落与极简分隔线，
 * 按非空行切分以支持 8,000 字长章平滑虚拟化与 150ms 流式末段增量重组。
 */
data class StoryProseBlock(
    val id: Int,
    val kind: Kind,
    val isFirstParagraph: Boolean = false,
) {
    sealed interface Kind {
        data class Paragraph(val text: String) : Kind
        data object Divider : Kind
    }
}

/**
 * 纯纸本段落与极简分隔线解析单源（故事重构卷二 §3.1）。
 *
 * 静默剥除老章遗留的半角/全角排版标签与尾部 `---METADATA---` 残渣，
 * 只在显示路径运行，绝不回写数据库。
 */
object StoryPlainProseParser {

    /** 分隔线识别正则（仅使用 Android ICU 与桌面 JVM 共有的基础正则语法）。 */
    private val DIVIDER_LINE_REGEX = Regex(
        """^(?:\*{3,}|-{3,}|─{3,}|—{3,}|•(?:\s*•){2,}|✦(?:\s*✦){2,}|\[\s*scene(?::[^\]]*)?\s*\]|\[\s*chapter_end\s*\])$""",
        RegexOption.IGNORE_CASE,
    )

    /** 老章全角旧标签（如 `［text:whisper］`、`［/text］`）清理正则。 */
    private val LEGACY_FULLWIDTH_TAG_REGEX = Regex(
        """［\s*/?[a-zA-Z_][a-zA-Z0-9_]*(?:[:：][^］]*)?］""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String): List<StoryProseBlock> {
        if (raw.isBlank()) return emptyList()

        val stripped = StoryTextSanitizer.stripTrailingMetadata(raw)
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        val blocks = mutableListOf<StoryProseBlock>()
        var hasFirstParagraph = false

        for (rawLine in stripped.split('\n')) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            if (DIVIDER_LINE_REGEX.matches(trimmed)) {
                if (blocks.isNotEmpty() && blocks.last().kind !is StoryProseBlock.Kind.Divider) {
                    blocks.add(StoryProseBlock(id = 0, kind = StoryProseBlock.Kind.Divider))
                }
                continue
            }

            val withoutFullwidth = LEGACY_FULLWIDTH_TAG_REGEX.replace(trimmed, "")
            val clean = StoryTextSanitizer.sanitize(withoutFullwidth).trim()
            if (clean.isEmpty()) continue

            val isFirst = !hasFirstParagraph
            hasFirstParagraph = true
            blocks.add(
                StoryProseBlock(
                    id = 0,
                    kind = StoryProseBlock.Kind.Paragraph(clean),
                    isFirstParagraph = isFirst,
                ),
            )
        }

        while (blocks.isNotEmpty() && blocks.last().kind is StoryProseBlock.Kind.Divider) {
            blocks.removeAt(blocks.lastIndex)
        }

        return blocks.mapIndexed { index, block -> block.copy(id = index) }
    }
}
