package com.situ.aichat.ui.story

import androidx.annotation.StringRes
import com.situ.aichat.R
import com.situ.aichat.story.StoryStatus

/**
 * 极简章末推进卡与完结续篇卡显示门及文案推导纯函数（故事重构卷二 §3.4）。
 *
 * 暖陶与琉璃两张脸共用唯一事实源，避免双脸在边界条件上漂移。
 */
internal object StoryMinimalContinueLogic {

    fun showContinueCard(
        chapterExists: Boolean,
        isLatestChapter: Boolean,
        isGenerating: Boolean,
        storyStatus: String?,
    ): Boolean = chapterExists && isLatestChapter && !isGenerating && storyStatus != StoryStatus.COMPLETED

    fun showCompletedCard(
        chapterExists: Boolean,
        isLatestChapter: Boolean,
        isGenerating: Boolean,
        storyStatus: String?,
    ): Boolean = chapterExists && isLatestChapter && !isGenerating && storyStatus == StoryStatus.COMPLETED

    fun nextChapterNumber(currentChapterNumber: Int): Int = (currentChapterNumber + 1).coerceAtLeast(1)

    @StringRes
    fun primaryActionLabelRes(directionInput: String): Int =
        if (directionInput.trim().isNotEmpty()) R.string.story_continue_by_direction_n
        else R.string.story_continue_next_chapter_n
}
