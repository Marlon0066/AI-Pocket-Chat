package com.situ.aichat.prompt.saver

import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.prompt.ContextSegment
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.prompt.TokenEstimator
import java.time.LocalDate

/**
 * 智能缓存优化的纯函数件（卷二 §3.3）：叙述句改写 + P4 挪位块插入点 + 挪位分段 + 新旧分段名兼容。
 *
 * 只做字符串 / 消息列表变换，不读设置、不查库；挪什么由 [com.situ.aichat.prompt.buildSystemPromptWithSuffixes]
 * 决定，插在哪只在 [PromptBuilder.buildMessages] 一处调用。卷二起挪位块统一落在 **P4**（全部历史与最新
 * 用户消息之后、后置模块之前），既保障突发话题切换回复率又让最新用户消息留在下轮缓存前缀内。
 */
internal object CacheSaverLayout {
    /** 挪位块在上下文日志里的新分段名（卷二 §3.3 / §9 锁定）。 */
    const val SEGMENT_NAME = "每轮会变的内容（智能缓存）"

    /** 升级前老日志的分段名（保留供 [isSavedBlockSegmentName] 向后兼容）。 */
    const val LEGACY_SEGMENT_NAME = "每轮会变的内容（省钱模式）"

    /** 新旧挪位块分段名唯一识别入口（[com.situ.aichat.diagnostics.CacheBreakAnalyzer] 与 `LogMapModel` 共用）。 */
    fun isSavedBlockSegmentName(name: String): Boolean = name == SEGMENT_NAME || name == LEGACY_SEGMENT_NAME

    /** 聊天片段：`[yyyy-MM-dd HH:mm] 说话人：内容`（整条匹配，内容可含换行）。见面 / 档案 / 日子片段的方括号里有「 · 」，天然不匹配。 */
    private val CHAT_SNIPPET = Regex("""\[(\d{4})-(\d{2})-(\d{2}) \d{2}:\d{2}\] ([^：\n]+)：([\s\S]*)""")

    /** 聊天片段 → 叙述句：`6月14日，你说过：「…」`；片段年份 ≠ [today] 年份时写 `2025年6月14日，…`；说话人 = [characterName] → 「你」，否则原名。不匹配原样返回。 */
    fun narrate(snippet: String, characterName: String, today: LocalDate): String {
        val m = CHAT_SNIPPET.matchEntire(snippet) ?: return snippet
        val (y, mo, d, speaker, body) = m.destructured
        val date = (if (y.toInt() == today.year) "" else "${y}年") + "${mo.toInt()}月${d.toInt()}日"
        val who = if (speaker == characterName) "你" else speaker
        return "$date，${who}说过：「$body」"
    }

    /** P4 插入点（卷二 §3.3 锁定）：恒返回 [messages].size（位于全部对话历史与 `@depth` 桶之后、后置模块之前）。 */
    fun insertIndex(messages: List<ChatMessageDto>, historyStart: Int): Int = messages.size

    /** 把 [block] 作为一条 system 插到 [insertIndex]，并往 [segmentSink] 记一段（name = [SEGMENT_NAME]、systemModuleType = null、position = POSITION_HISTORY、字符数 / TokenEstimator.estimate(block)、指纹 = 这条消息的 messageFingerprintOf·复核 R1）。 */
    fun insertBlock(messages: MutableList<ChatMessageDto>, historyStart: Int, block: String, segmentSink: MutableList<ContextSegment>?) {
        val moved = ChatMessageDto(role = PromptBuilder.ROLE_SYSTEM, content = block)
        messages.add(insertIndex(messages, historyStart), moved)
        segmentSink?.add(
            ContextSegment(
                name = SEGMENT_NAME,
                systemModuleType = null,
                charCount = block.length,
                estimatedTokens = TokenEstimator.estimate(block),
                position = ContextSegment.POSITION_HISTORY,
                fingerprint = ContextSegment.messageFingerprintOf(moved),
            ),
        )
    }
}
