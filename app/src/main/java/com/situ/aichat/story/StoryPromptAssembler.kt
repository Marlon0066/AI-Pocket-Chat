package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.prompt.TokenEstimator

/**
 * 故事重构 v2 主创作流消息数组组装器（场景 1–6 + HTTP 400 半窗无损缩窗 · 零依赖纯函数）。
 *
 * 严格保证多模型通用协议不变量：
 * 1. `messages[0]` 恒为 `system`（绝对静止底座），全局有且仅有此 1 条 `system`；
 * 2. 其余消息严格 `user ↔ assistant` 交替，且末尾必为 `user`（零 `assistant prefill`）；
 * 3. 热窗内优先原样回放 `sentUserPrompt`，老章无该字段时用确定性兜底句，正文经 `StoryTextSanitizer` 剥净旧标签。
 */
internal object StoryPromptAssembler {

    /** 场景 2/3/4/5 冻结总档桥 `user` 消息（§4.2 / §9① 逐字锁定）。 */
    fun buildArchiveBridgeUserMessage(masterArchive: String, lastArchiveChapter: Int): String {
        val lines = listOf(
            "## 故事总档（截至第 $lastArchiveChapter 章的已发生事实 · 必须严格保持前后一致）",
            "",
            masterArchive.trim(),
            "",
            "以上为截至第 $lastArchiveChapter 章的故事总档。下面一条消息是第 $lastArchiveChapter 章的完整正文，请阅读后从其结尾自然承接后续章节：",
        )
        return lines.joinToString("\n")
    }

    /** HTTP 400 缩窗或衔接章缺失时的总档桥兜底：准确标注实际承接的锚点章号，避免把近期章误标成旧水位章。 */
    private fun buildShrunkArchiveBridgeUserMessage(
        masterArchive: String,
        lastArchiveChapter: Int,
        anchorChapterNumber: Int,
    ): String {
        val lines = listOf(
            "## 故事总档（截至第 $lastArchiveChapter 章的已发生事实 · 必须严格保持前后一致）",
            "",
            masterArchive.trim(),
            "",
            "以上为截至第 $lastArchiveChapter 章的故事总档。受上下文窗口限制仅保留最近章节，下面一条消息是第 $anchorChapterNumber 章的完整正文，请阅读后从其结尾自然承接后续章节：",
        )
        return lines.joinToString("\n")
    }

    /** 将历史热窗章节格式化为 `assistant` 纯正文回放消息（剥离旧方括号标签与残余 METADATA）。 */
    fun formatChapterAsAssistantMessage(chapter: StoryChapterEntity): String {
        val cleanBody = StoryTextSanitizer.sanitize(chapter.content)
        val cleanTitle = chapter.title.trim()
        return if (cleanTitle.isEmpty()) cleanBody else "# $cleanTitle\n\n$cleanBody"
    }

    /** 老章 `sentUserPrompt` 缺失时的确定性兜底 `user` 提示（确保进程重启前后前缀一致）。 */
    fun fallbackChapterUserPrompt(chapterNumber: Int): String =
        if (chapterNumber <= 1) {
            "请开始创作第 1 章。"
        } else {
            "请自然承接上一章结尾的场景与情绪，继续创作第 $chapterNumber 章。"
        }

    /**
     * 组装主创作流消息数组（覆盖场景 1 首章 / 场景 2 同周期续章 / 场景 3 换周期第 N+1 章 /
     * 场景 4 重写最新章 / 场景 5 单章大结局）。
     */
    fun assembleCreationMessages(
        staticBase: String,
        story: StoryEntity,
        hotWindowChapters: List<StoryChapterEntity>,
        tailUserPrompt: String,
    ): List<ChatMessageDto> {
        val messages = mutableListOf(ChatMessageDto(role = "system", content = staticBase))
        val sorted = hotWindowChapters.sortedBy { it.chapterNumber }

        if (sorted.isEmpty()) {
            messages += ChatMessageDto(role = "user", content = tailUserPrompt)
            return messages
        }

        val archive = story.storyMasterArchive?.trim()?.takeIf { it.isNotEmpty() }
        val watermark = story.lastArchiveChapter

        if (archive != null && watermark > 0) {
            val bridgeChapter = sorted.firstOrNull { it.chapterNumber == watermark }
            if (bridgeChapter != null) {
                messages += ChatMessageDto(role = "user", content = buildArchiveBridgeUserMessage(archive, watermark))
                messages += ChatMessageDto(role = "assistant", content = formatChapterAsAssistantMessage(bridgeChapter))
                for (ch in sorted) {
                    if (ch.chapterNumber <= watermark) continue
                    messages += ChatMessageDto(role = "user", content = replayUserPromptOf(ch))
                    messages += ChatMessageDto(role = "assistant", content = formatChapterAsAssistantMessage(ch))
                }
            } else {
                // 衔接章缺失或 HTTP 400 缩窗后以保留的最早一章作锚点，准确标注实际章号并保持严格 U ↔ A 交替
                val anchor = sorted.first()
                messages += ChatMessageDto(
                    role = "user",
                    content = buildShrunkArchiveBridgeUserMessage(archive, watermark, anchor.chapterNumber),
                )
                messages += ChatMessageDto(role = "assistant", content = formatChapterAsAssistantMessage(anchor))
                for (ch in sorted.drop(1)) {
                    messages += ChatMessageDto(role = "user", content = replayUserPromptOf(ch))
                    messages += ChatMessageDto(role = "assistant", content = formatChapterAsAssistantMessage(ch))
                }
            }
        } else {
            for (ch in sorted) {
                messages += ChatMessageDto(role = "user", content = replayUserPromptOf(ch))
                messages += ChatMessageDto(role = "assistant", content = formatChapterAsAssistantMessage(ch))
            }
        }

        messages += ChatMessageDto(role = "user", content = tailUserPrompt)
        return messages
    }

    /** 场景 6：输出截断时的热前缀多轮流式续写（完整复享之前全部热缓存前缀）。 */
    fun assembleContinuationMessages(
        baseCreationMessages: List<ChatMessageDto>,
        partialAssistantOutput: String,
    ): List<ChatMessageDto> = baseCreationMessages + listOf(
        ChatMessageDto(role = "assistant", content = partialAssistantOutput),
        ChatMessageDto(role = "user", content = StoryTailDirectiveBuilder.HOT_CONTINUATION_USER_PROMPT),
    )

    /**
     * HTTP 400 上下文超长自愈：按 [targetBudgetTokens] 从最新章倒序保尽量多的热章（强制至少保最新 1 章全文），
     * 保留静止底座 +《故事总档》（若有）+ 本章尾针，严格保持 `S → U ↔ A → U` 交替。
     */
    fun assembleShrunkForOverflow(
        staticBase: String,
        story: StoryEntity,
        hotWindowChapters: List<StoryChapterEntity>,
        tailUserPrompt: String,
        targetBudgetTokens: Int,
    ): List<ChatMessageDto> {
        val sorted = hotWindowChapters.sortedBy { it.chapterNumber }
        if (sorted.size <= 1) {
            return assembleCreationMessages(staticBase, story, sorted, tailUserPrompt)
        }

        val archive = story.storyMasterArchive?.trim()?.takeIf { it.isNotEmpty() }
        val archiveTokens = if (archive != null && story.lastArchiveChapter > 0) {
            TokenEstimator.estimate(buildArchiveBridgeUserMessage(archive, story.lastArchiveChapter))
        } else {
            0
        }
        val fixedTokens = TokenEstimator.estimate(staticBase) + TokenEstimator.estimate(tailUserPrompt) + archiveTokens
        var remaining = (targetBudgetTokens - fixedTokens).coerceAtLeast(0)

        val keptReversed = mutableListOf<StoryChapterEntity>()
        for (idx in sorted.indices.reversed()) {
            val ch = sorted[idx]
            val chTokens = TokenEstimator.estimate(replayUserPromptOf(ch)) +
                TokenEstimator.estimate(formatChapterAsAssistantMessage(ch))
            if (keptReversed.isEmpty() || chTokens <= remaining) {
                keptReversed += ch
                remaining = (remaining - chTokens).coerceAtLeast(0)
            } else {
                break
            }
        }
        val kept = keptReversed.asReversed()
        return assembleCreationMessages(staticBase, story, kept, tailUserPrompt)
    }

    private fun replayUserPromptOf(chapter: StoryChapterEntity): String =
        chapter.sentUserPrompt?.takeIf { it.isNotBlank() }
            ?: fallbackChapterUserPrompt(chapter.chapterNumber)
}
