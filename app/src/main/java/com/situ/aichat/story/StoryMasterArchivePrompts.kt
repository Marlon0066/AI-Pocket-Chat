package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.prompt.TokenEstimator

/**
 * 方案 A · 每 N 章《故事总档》+ 本周期各章一句话索引整理模板、装包与解析器（故事重构卷一 §4.6 / §6 · 零依赖纯函数）。
 *
 * 与 [StoryMasterArchiveService] 构成单源耦合：
 * - [CHAPTER_INDEX_DELIMITER] 分隔「上半部 4 段《故事总档》」与「下半部 `第N章：一句话梗概`」；
 * - [SECTION_CHARACTERS] 与 [FADED_LINE_PREFIX] 驱动角色点名防丢闸（fail-open，绝不误杀）。
 */
internal object StoryMasterArchivePrompts {

    const val CHAPTER_INDEX_DELIMITER = "---CHAPTER_INDEX---"
    const val SECTION_CHARACTERS = "【人物状态档案】"
    const val FADED_LINE_PREFIX = "已淡出："
    const val CONSOLIDATION_FALLBACK_EDGE_CHARS = 600
    const val PACK_FULL_RECENT_CHAPTERS = 3
    const val ARCHIVE_REJECT_CHAR_LIMIT = 6_000

    private val CHAPTER_INDEX_LINE_REGEX = Regex("""^[-•*]?\s*第(\d+)章[：:]\s*(.+)$""")
    private val ARCHIVE_NAME_LINE_REGEX = Regex("""^-\s*([^｜|]+)[｜|]""")
    private val SECTION_HEADING_REGEX = Regex("""^【.+】$""")
    private val NAME_LENGTH_WINDOW = 2..12

    data class ArchiveParseResult(
        val archiveBody: String,
        val chapterIndexes: Map<Int, String>,
    )

    /** 方案 A 整理 `messages[0]` 系统提示词（§4.6 / §9① 逐字锁定）。 */
    fun buildSystemPrompt(genre: String): String = listOf(
        "你是资深故事档案编辑。请将「已有《故事总档》」与「本周期新增章节」合并更新为一份精炼、准确、前后一致的新版《故事总档》，并在末尾按固定分隔符附带本周期每章的一句话索引。",
        "这是一部「$genre」故事，请保留撑起该题材核心体验的情感与关系线索。",
        "",
        "## 第一部分：新版《故事总档》（按以下四段输出，无内容的段可省略，总字数控制在 1800-2800 字）：",
        "【剧情脉络】",
        "按时间线分阶段概述至今已发生的关键事件与转折（标注章号，如「第5章渡口交接」），只写已发生的客观事实，绝不猜测或规划未来走向。",
        "",
        SECTION_CHARACTERS,
        "- 主要角色：- 名字｜身份与关键特征｜与主角当前关系及心理状态｜关键往事一句｜最后出场：第N章",
        "- 次要角色：- 名字｜一句话身份｜最后出场：第N章",
        "- 已淡出：超过 15 章未出场的次要角色合并为一行「${FADED_LINE_PREFIX}名字（身份·第M章后未出场）、……」",
        "",
        "【未解伏笔与线索】",
        "- 未回收：- 伏笔内容（埋设：第N章｜状态：未回收）",
        "- 已了结：合并为一行「已了结：伏笔短语（第A章→第B章）、……」",
        "",
        "【关系与场景台账】",
        "- [里程碑] 已确立的重大关系事实（永不删减、只进不退，带章号）",
        "- [近况] 近期相处模式与态度细节（保留最近 15 条）",
        "- [场面记录] 已写过的重点场景地点与特点（保留最近 20 条，避免后续重样）",
        "",
        "## 防磨损铁律",
        "1. 在本周期新增章节中「没有出场」的角色，其原有档案行必须原样照抄，禁止缩写或删除",
        "2. 已有档案中的每个角色名都必须保留在对应段落中，一个不许丢",
        "3. 信息冲突时以章号更晚的章节为准",
        "",
        "## 第二部分：本周期各章一句话索引（用于往事语义检索）",
        "在总档写完后，另起一行输出分隔符：",
        CHAPTER_INDEX_DELIMITER,
        "然后为本周期新增的每一章各输出一行（50-80 字，含具体人名、地点与关键事件）：",
        "第N章：一句话客观梗概",
        "除上述两部分外不要输出任何解释或多余前后缀。",
    ).joinToString("\n")

    /** 方案 A 整理 `messages[1]` 用户输入消息（§4.6 逐字锁定，自动按 `0.78` 预算选择全正文或防爆首尾装包）。 */
    fun buildUserPrompt(
        roleNames: List<String>,
        existingArchive: String?,
        lastArchiveChapter: Int,
        periodChapters: List<StoryChapterEntity>,
        fullTextBudgetTokens: Int,
    ): String {
        val sorted = periodChapters.sortedBy { it.chapterNumber }
        val fromChapter = sorted.firstOrNull()?.chapterNumber ?: (lastArchiveChapter + 1)
        val toChapter = sorted.lastOrNull()?.chapterNumber ?: fromChapter
        val roleNamesText = roleNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString("、")
            .ifEmpty { "（暂无预设核心角色）" }
        val existingText = existingArchive?.trim()?.takeIf { it.isNotEmpty() } ?: "（首次整理，尚无旧总档）"
        val packed = packPeriodChapters(sorted, fullTextBudgetTokens)

        return listOf(
            "### 参演核心角色名册",
            roleNamesText,
            "",
            "### 已有《故事总档》（截至第 $lastArchiveChapter 章）",
            existingText,
            "",
            "### 本周期新增章节（第 ${fromChapter}–${toChapter} 章）",
            packed,
            "",
            "请按格式输出更新后的新版《故事总档》及本周期各章一句话索引。",
        ).joinToString("\n")
    }

    /**
     * 装包本周期章节：
     * - 估算 token <= [fullTextBudgetTokens] → 100% 完整正文直喂（默认 120K × 0.78 = 93,600，10 章 × 8,000 字无损直喂）；
     * - 超预算 → 末 [PACK_FULL_RECENT_CHAPTERS]（3）章 100% 全文，更早章取首尾各 [CONSOLIDATION_FALLBACK_EDGE_CHARS]（600）字。
     */
    fun packPeriodChapters(
        periodChapters: List<StoryChapterEntity>,
        fullTextBudgetTokens: Int,
    ): String {
        val sorted = periodChapters.sortedBy { it.chapterNumber }
        if (sorted.isEmpty()) return ""
        val sanitizedList = sorted.map { ch -> ch to StoryTextSanitizer.sanitize(ch.content) }
        val fullBlocks = sanitizedList.map { (ch, body) -> formatPackedBlock(ch, body) }
        val fullJoined = fullBlocks.joinToString("\n\n")
        if (TokenEstimator.estimate(fullJoined) <= fullTextBudgetTokens) {
            return fullJoined
        }

        val fullKeepStartIndex = (sanitizedList.size - PACK_FULL_RECENT_CHAPTERS).coerceAtLeast(0)
        val edgeLimit = CONSOLIDATION_FALLBACK_EDGE_CHARS * 2 + 100
        return sanitizedList.mapIndexed { idx, (ch, body) ->
            val packedBody = if (idx >= fullKeepStartIndex || body.length <= edgeLimit) {
                body
            } else {
                body.take(CONSOLIDATION_FALLBACK_EDGE_CHARS) +
                    "\n……（中略）……\n" +
                    body.takeLast(CONSOLIDATION_FALLBACK_EDGE_CHARS)
            }
            formatPackedBlock(ch, packedBody)
        }.joinToString("\n\n")
    }

    /** 拆分总档整理输出：剥 `<think>` 后按 `---CHAPTER_INDEX---` 拆出上半部总档与下半部各章索引（缺分隔符不失败）。 */
    fun parseArchiveAndIndex(rawOutput: String): ArchiveParseResult {
        val cleaned = StoryTextCleaning.cleanContentThinkingTags(rawOutput).trim()
        if (cleaned.isEmpty()) return ArchiveParseResult("", emptyMap())

        val delimIdx = cleaned.indexOf(CHAPTER_INDEX_DELIMITER)
        if (delimIdx < 0) {
            return ArchiveParseResult(archiveBody = cleaned, chapterIndexes = emptyMap())
        }

        val archiveBody = cleaned.substring(0, delimIdx).trim()
        val indexSection = cleaned.substring(delimIdx + CHAPTER_INDEX_DELIMITER.length)
        val indexMap = linkedMapOf<Int, String>()
        for (rawLine in indexSection.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val match = CHAPTER_INDEX_LINE_REGEX.matchEntire(line) ?: continue
            val chapterNum = match.groupValues[1].toIntOrNull() ?: continue
            val summary = match.groupValues[2].trim()
            if (summary.isNotEmpty()) {
                indexMap[chapterNum] = summary
            }
        }
        return ArchiveParseResult(archiveBody = archiveBody, chapterIndexes = indexMap)
    }

    /**
     * 从旧《故事总档》的「【人物状态档案】」段提取受保护角色名（fail-open，不抛异常、不误杀单字或格式说明）。
     */
    fun extractProtectedNames(archive: String?): Set<String> {
        if (archive.isNullOrBlank()) return emptySet()
        val names = linkedSetOf<String>()
        var inCharacterSection = false
        for (rawLine in archive.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (SECTION_HEADING_REGEX.matches(line)) {
                inCharacterSection = (line == SECTION_CHARACTERS)
                continue
            }
            if (!inCharacterSection) continue

            if (line.startsWith(FADED_LINE_PREFIX)) {
                val payload = line.removePrefix(FADED_LINE_PREFIX)
                for (token in payload.split('、', '，', ',')) {
                    val candidate = token.substringBefore('（').substringBefore('(').trim()
                    if (isValidCharacterName(candidate)) names += candidate
                }
                continue
            }

            val match = ARCHIVE_NAME_LINE_REGEX.find(line) ?: continue
            val candidate = match.groupValues[1].trim()
            if (isValidCharacterName(candidate)) {
                names += candidate
            }
        }
        return names
    }

    /** 返回旧总档中受保护但未出现在新总档里的角色名列表（空列表 = 点名全命中）。 */
    fun missingProtectedNames(existingArchive: String?, newArchive: String): List<String> =
        extractProtectedNames(existingArchive).filterNot { newArchive.contains(it) }

    private fun isValidCharacterName(candidate: String): Boolean {
        if (candidate.length !in NAME_LENGTH_WINDOW) return false
        if (candidate == "名字" || candidate.startsWith("主要角色") || candidate.startsWith("次要角色")) return false
        return true
    }

    private fun formatPackedBlock(chapter: StoryChapterEntity, body: String): String =
        "#### 第${chapter.chapterNumber}章《${chapter.title}》\n$body"
}
