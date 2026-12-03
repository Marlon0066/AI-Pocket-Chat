package com.situ.aichat.story

import com.situ.aichat.util.ThinkTagStripper

/**
 * 清理 LLM 创作输出里的「思考」标签与句末截断检测（纯函数单源）。
 *
 * 思考标签清理转发 [ThinkTagStripper]；句末截断检测自已退役 `StoryGenerationParsing` 内收，
 * 供主创作流判断是否需要热前缀多轮续写。
 */
internal object StoryTextCleaning {

    private val SENTENCE_ENDING_CHARS: Set<Char> = setOf(
        '。', '！', '？', '…', '」', '】', '）',
        '”', '’',
        '.', '!', '?', '"', '\'', ')', ']',
    )

    fun cleanContentThinkingTags(content: String): String = ThinkTagStripper.strip(content)

    /** 检测章节内容是否被截断（未以正常句末标点结尾）；空内容视为截断（true）。 */
    fun isContentTruncated(content: String): Boolean {
        val trimmed = content.trim()
        val lastChar = trimmed.lastOrNull() ?: return true
        return lastChar !in SENTENCE_ENDING_CHARS
    }
}
