package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.ui.story.ReaderDialog
import com.situ.aichat.ui.story.StoryMinimalContinueLogic
import com.situ.aichat.ui.story.StoryReaderNav
import com.situ.aichat.ui.story.StoryReaderSheetsState

// 琉璃阅读器极简章末内容层（故事重构卷二 §4.6）：彻底拆除选项、快评、建议完结卡、⋯ 行与旧推进区。

private val LIULI_END_CARD_MODIFIER = READER_ITEM_MODIFIER.padding(top = 32.dp, bottom = 12.dp)

internal fun LazyListScope.liuliStoryReaderEndItems(
    chapter: StoryChapterEntity?,
    story: StoryEntity?,
    nav: StoryReaderNav,
    isGenerating: Boolean,
    isDark: Boolean,
    sheets: StoryReaderSheetsState,
    callbacks: LiuliReaderCallbacks,
) {
    val ch = chapter ?: return
    if (StoryMinimalContinueLogic.showContinueCard(true, nav.isLatestChapter, isGenerating, story?.status)) {
        item(key = "minimalContinue#${ch.id}") {
            LiuliStoryMinimalContinueCard(
                chapterId = ch.id,
                chapterNumber = ch.chapterNumber,
                isDark = isDark,
                canRewrite = nav.canRewrite,
                canViewPreviousDraft = nav.canViewPreviousDraft,
                onContinue = callbacks.onContinueNext,
                onRewrite = { sheets.dialog.value = ReaderDialog.RewriteConfirm },
                onViewPreviousDraft = { sheets.showPreviousDraft = true },
                onWriteEnding = { sheets.dialog.value = ReaderDialog.EndingPicker },
                modifier = LIULI_END_CARD_MODIFIER,
            )
        }
    } else if (StoryMinimalContinueLogic.showCompletedCard(true, nav.isLatestChapter, isGenerating, story?.status)) {
        item(key = "minimalCompleted#${ch.id}") {
            LiuliStoryCompletedContinueCard(
                isDark = isDark,
                canViewPreviousDraft = nav.canViewPreviousDraft,
                onContinueArc = callbacks.onContinueArc,
                onViewPreviousDraft = { sheets.showPreviousDraft = true },
                modifier = LIULI_END_CARD_MODIFIER,
            )
        }
    }
}
