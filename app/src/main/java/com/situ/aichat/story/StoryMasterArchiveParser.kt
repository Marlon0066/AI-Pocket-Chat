package com.situ.aichat.story

/**
 * 四段式《故事总档》分段模型（故事重构卷三 §3.2 · 零 Android / 零 Room 纯模型）。
 *
 * [title] 为空串表示前置前言段或用户自由手写无标题兜底段。
 */
data class StoryMasterArchiveSection(
    val title: String,
    val body: String,
)

/**
 * 剧组手账 Tab 1 总档状态与热窗摘要（双脸共用单源推导）。
 */
data class StoryArchiveStatusSummary(
    val latestChapter: Int,
    val lastArchiveChapter: Int,
    val effectiveInterval: Int,
    val chaptersSinceArchive: Int,
    val chaptersUntilNextAuto: Int,
    val hotWindowStartChapter: Int,
    val canManualConsolidate: Boolean,
)

/**
 * 四段式《故事总档》分段解析与热窗/整理倒计时纯函数（故事重构卷三 §3.2）。
 * 与 [StoryMasterArchivePrompts] 四段标题同源对齐，兼容自定义 `【...】` 段落与自由手写文本。
 */
object StoryMasterArchiveParser {

    /** 解析《故事总档》原始文本为有序段落列表（空串返回空表，无标题回单段纯正文）。 */
    fun parseSections(raw: String?): List<StoryMasterArchiveSection> {
        if (raw.isNullOrBlank()) return emptyList()
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val sections = mutableListOf<StoryMasterArchiveSection>()
        var currentTitle: String? = null
        val currentBody = StringBuilder()
        var foundHeading = false

        fun flush() {
            val title = currentTitle.orEmpty()
            val body = currentBody.toString().trim()
            if (title.isNotEmpty() || body.isNotEmpty()) {
                sections += StoryMasterArchiveSection(title = title, body = body)
            }
            currentBody.setLength(0)
        }

        for (line in normalized.lineSequence()) {
            val trimmed = line.trim()
            val closeIdx = if (trimmed.startsWith('【')) trimmed.indexOf('】') else -1
            if (closeIdx > 1) {
                if (foundHeading || currentBody.toString().isNotBlank()) {
                    flush()
                } else {
                    currentBody.setLength(0)
                }
                foundHeading = true
                currentTitle = trimmed.substring(0, closeIdx + 1)
                val trailing = trimmed.substring(closeIdx + 1).trim()
                if (trailing.isNotEmpty()) {
                    currentBody.append(trailing)
                }
            } else {
                if (currentBody.isNotEmpty()) currentBody.append('\n')
                currentBody.append(line)
            }
        }

        if (!foundHeading) {
            val trimmedAll = normalized.trim()
            return if (trimmedAll.isEmpty()) {
                emptyList()
            } else {
                listOf(StoryMasterArchiveSection(title = "", body = trimmedAll))
            }
        }
        flush()
        return sections
    }

    /**
     * 推导单书当前总档整理进度、热窗覆盖起点与手动触发可用性（卷三 §3.2 锁定公式）。
     */
    fun summarize(
        latestChapter: Int,
        lastArchiveChapter: Int,
        storyIntervalOverride: Int?,
        globalInterval: Int,
    ): StoryArchiveStatusSummary {
        val safeLatest = latestChapter.coerceAtLeast(0)
        val safeWatermark = lastArchiveChapter.coerceIn(0, safeLatest)
        val effectiveInterval = StoryContextBudgetPolicy.effectiveArchiveInterval(
            storyOverride = storyIntervalOverride,
            globalInterval = globalInterval,
        )
        val since = (safeLatest - safeWatermark).coerceAtLeast(0)
        val untilNext = (effectiveInterval - since).coerceAtLeast(0)
        val hotStart = when {
            safeLatest == 0 -> 0
            safeWatermark <= 0 -> 1
            else -> safeWatermark
        }
        return StoryArchiveStatusSummary(
            latestChapter = safeLatest,
            lastArchiveChapter = safeWatermark,
            effectiveInterval = effectiveInterval,
            chaptersSinceArchive = since,
            chaptersUntilNextAuto = untilNext,
            hotWindowStartChapter = hotStart,
            canManualConsolidate = safeLatest > 0 && since > 0,
        )
    }
}
