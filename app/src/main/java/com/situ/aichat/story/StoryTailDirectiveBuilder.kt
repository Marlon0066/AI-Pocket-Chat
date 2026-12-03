package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.PersonalitySpectrum
import com.situ.aichat.data.model.RelationshipQuality

/**
 * 首章 / 续章 / 重写 / 大结局动态尾针 `user` 消息构建器（故事重构卷一 §4.3–§4.5 · 零依赖纯函数）。
 *
 * 绝不注入参考聊天记录、章末三档快评、大纲节拍或章末选项指令。
 */
internal object StoryTailDirectiveBuilder {

    const val DYNAMIC_WORLD_INFO_HEADER = "## 本章触发的世界书设定（仅在剧情自然涉及时融入，不要生硬科普）"
    const val VECTOR_RECALL_HEADER = "## 相关往事回忆"

    /** 场景 6 热前缀流式续写令（§4.5 / §9① 逐字锁定）。 */
    const val HOT_CONTINUATION_USER_PROMPT: String =
        "上一条输出在句子中间被截断了。请直接从最后一个字之后自然续写，直到这个场景完整收束为止。不要重复已有文字，不要重新输出标题，不要添加任何说明。"

    /** 场景 1 首章动态尾针（§4.3 逐字锁定）。 */
    fun buildFirstChapterTail(
        story: StoryEntity,
        openingDirection: String? = null,
        protagonistSpectrum: PersonalitySpectrum? = null,
        protagonistQuality: RelationshipQuality? = null,
        dynamicWorldInfo: String? = null,
        rewriteInstruction: String? = null,
    ): String {
        val lines = mutableListOf<String>()

        // 1. 角色初始状态参考（仅第一章）
        StoryPromptSections.appendInitialDynamicState(lines, protagonistSpectrum, protagonistQuality)

        // 2. 本章触发的世界书设定（动态层）
        dynamicWorldInfo?.trim()?.takeIf { it.isNotEmpty() }?.let { dyn ->
            lines.add(DYNAMIC_WORLD_INFO_HEADER)
            lines.add(dyn)
            lines.add("")
        }

        // 3. 开篇指令
        val dir = openingDirection?.trim()?.takeIf { it.isNotEmpty() }
        if (dir == null) {
            lines.add("请开始创作第 1 章。")
        } else {
            lines.add("请开始创作第 1 章。用户亲笔指定了开篇走向（最高优先，必须落实）：")
            lines.add("「$dir」")
        }
        lines.add("")

        // 4. 本章要点
        val (minWords, maxWords) = StoryWritingTechniques.chapterLengthRange(story.chapterLengthPreference)
        lines.add("本章要点（务必落实）：")
        lines.add("- 目标字数 ${minWords}-${maxWords} 字，在此范围内找到自然的场景结尾收束")
        lines.add("- 开头 3 句话直接切入正在发生的动作或反常细节，不要用大段背景说明书开场")
        lines.add("- 第一行按「# 标题」输出章名，空一行后直接写纯正文")

        // 5. 若重写首章，末尾追加重写指令块
        if (rewriteInstruction != null) {
            lines.add("")
            lines.add(buildRewriteBlock(chapterNumber = 1, rewriteInstruction = rewriteInstruction))
        }

        return lines.joinToString("\n").trim()
    }

    /** 场景 2/3/4/5 续章与大结局动态尾针（§4.4 逐字锁定）。 */
    fun buildNextChapterTail(
        story: StoryEntity,
        chapterNumber: Int,
        userDirection: String? = null,
        dynamicWorldInfo: String? = null,
        vectorHits: List<StoryChapterRecallHit> = emptyList(),
        rewriteInstruction: String? = null,
    ): String {
        val lines = mutableListOf<String>()

        // 1. 本章触发的世界书设定（动态层）
        dynamicWorldInfo?.trim()?.takeIf { it.isNotEmpty() }?.let { dyn ->
            lines.add(DYNAMIC_WORLD_INFO_HEADER)
            lines.add(dyn)
            lines.add("")
        }

        // 2. 本地向量往事回捞（Top 3，章号升序）
        if (vectorHits.isNotEmpty()) {
            lines.add(VECTOR_RECALL_HEADER)
            for (hit in vectorHits) {
                lines.add("- 第${hit.chapterNumber}章《${hit.title}》：${hit.summary}")
            }
            lines.add("")
        }

        // 3. 大结局指令 OR 常规续章指令（二选一）
        val endingType = story.requestedEndingType
        if (endingType != null) {
            val (minWords, maxWords) = StoryWritingTechniques.endingChapterLengthRange(story.chapterLengthPreference)
            val endingDirective = when (endingType) {
                StoryEndingType.OPEN ->
                    "结局类型：开放式结局——情感线给出让人回味的收束，保留想象空间。"
                StoryEndingType.CUSTOM -> {
                    val detail = story.requestedEndingDetail?.trim().orEmpty()
                    if (detail.isNotEmpty()) {
                        "结局类型：用户指定方向——「$detail」（尊重该方向并自然收束关键伏笔）。"
                    } else {
                        "结局类型：用户指定方向"
                    }
                }
                else ->
                    "结局类型：AI 自由发挥——收束核心伏笔与角色弧线，给出饱满的情感落点。"
            }
            lines.add("## 这是最终章（大结局）")
            lines.add(endingDirective)
            lines.add("- 这是第 $chapterNumber 章，也是最终章；目标字数 ${minWords}-${maxWords} 字（常规章 1.5 倍，从容收束不赶工）")
            lines.add("- 回应开篇与前文关键伏笔，给主要角色有说服力的归宿")
            lines.add("- 最后一段留一个余味悠长的画面或对白；第一行按「# 标题」输出章名，空一行后直接写纯正文")
        } else {
            val dir = userDirection?.trim()?.takeIf { it.isNotEmpty() }
            if (dir == null) {
                lines.add("请自然承接上一章结尾的场景与情绪，继续创作第 $chapterNumber 章。顺着前文的人物动机、未解线索与当下处境自主向前推进剧情，不要原地踏步。")
            } else {
                lines.add("请继续创作第 $chapterNumber 章。用户亲笔指定了本章的剧情走向（最高优先，必须落实）：")
                lines.add("「$dir」")
            }
            lines.add("")
            val (minWords, maxWords) = StoryWritingTechniques.chapterLengthRange(story.chapterLengthPreference)
            lines.add("本章要点（务必落实）：")
            lines.add("- 目标字数 ${minWords}-${maxWords} 字，找到自然的场景结尾收束，留出让人想看下一章的余韵或钩子")
            lines.add("- 开头紧接上一章结尾，不要复述上一章已写内容；第一行按「# 标题」输出章名，空一行后直接写纯正文")
        }

        // 4. 重写指令块（场景 4）
        if (rewriteInstruction != null) {
            lines.add("")
            lines.add(buildRewriteBlock(chapterNumber = chapterNumber, rewriteInstruction = rewriteInstruction))
        }

        return lines.joinToString("\n").trim()
    }

    /** 场景 4 重写指令块（§4.5 逐字锁定）。 */
    fun buildRewriteBlock(chapterNumber: Int, rewriteInstruction: String): String {
        val lines = mutableListOf(
            "## 重写指令",
            "用户对上一次生成的第 $chapterNumber 章不满意，请在保持前文连贯的基础上，创作一个全新的版本，不要重复上一版的桥段安排。",
        )
        val trimmed = rewriteInstruction.trim()
        if (trimmed.isNotEmpty()) {
            lines.add("用户的补充要求：「$trimmed」")
        }
        return lines.joinToString("\n")
    }
}
