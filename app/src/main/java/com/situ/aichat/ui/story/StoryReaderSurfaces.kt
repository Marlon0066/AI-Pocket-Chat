package com.situ.aichat.ui.story

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.story.StoryProseBlock
import com.situ.aichat.story.StoryReaderTypography

// 阅读器两张脸共用的极简纸面列表项（落库章 + 流式直播态）+ 精简弹层态与弹层整块（卷二 §2.2）。

private val PAPER_COLUMN_MODIFIER = Modifier
    .widthIn(max = StoryReaderLayout.maxContentWidth)
    .fillMaxWidth()
    .padding(horizontal = StoryReaderLayout.horizontalPadding)

/** 落库章纸面列表项（紧凑章头 → 上回说到 → 纯纸本段落/极简分隔线）。 */
internal fun LazyListScope.storyReaderPaperItems(
    currentChapter: StoryChapterEntity?,
    storyId: String?,
    recapSummary: String?,
    blocks: List<StoryProseBlock>,
    isDark: Boolean,
    typography: StoryReaderTypography,
) {
    val chapterKey = currentChapter?.id
    item(key = "cover") {
        ChapterCover(
            chapter = currentChapter,
            isDark = isDark,
            modifier = Modifier
                .widthIn(max = StoryReaderLayout.maxContentWidth)
                .padding(horizontal = StoryReaderLayout.horizontalPadding),
        )
    }
    recapSummary?.let { summary ->
        item(key = "recap") {
            var recapExpanded by rememberSaveable(storyId, chapterKey) { mutableStateOf(true) }
            Box(
                Modifier
                    .widthIn(max = StoryReaderLayout.maxContentWidth)
                    .padding(horizontal = StoryReaderLayout.horizontalPadding)
                    .padding(bottom = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                StoryRecapStrip(
                    summary = summary,
                    expanded = recapExpanded,
                    isDark = isDark,
                    onToggle = { recapExpanded = it },
                )
            }
        }
    }
    items(blocks, key = { "$chapterKey#${it.id}" }) { block ->
        when (val kind = block.kind) {
            is StoryProseBlock.Kind.Paragraph -> StoryProseParagraph(
                text = kind.text,
                isFirstParagraph = block.isFirstParagraph,
                isDark = isDark,
                typography = typography,
                modifier = PAPER_COLUMN_MODIFIER,
            )
            StoryProseBlock.Kind.Divider -> StoryProseDivider(
                isDark = isDark,
                modifier = PAPER_COLUMN_MODIFIER,
            )
        }
    }
}

/** 流式直播态纸面列表项（直播紧凑章头 → 准备态轻提示或流式段落 + 末段脉冲墨点）。 */
internal fun LazyListScope.storyReaderLivePaperItems(
    chapterNumber: Int,
    liveTitle: String?,
    phaseLabel: String,
    liveBlocks: List<StoryProseBlock>,
    isDark: Boolean,
    typography: StoryReaderTypography,
    accentColor: Color,
    onGoToChat: () -> Unit,
) {
    item(key = "liveCover") {
        ChapterCover(
            chapter = null,
            isDark = isDark,
            isLiveStreaming = true,
            liveChapterNumber = chapterNumber,
            liveTitle = liveTitle,
            liveAccentColor = accentColor,
            onGoToChat = onGoToChat,
            modifier = Modifier
                .widthIn(max = StoryReaderLayout.maxContentWidth)
                .padding(horizontal = StoryReaderLayout.horizontalPadding),
        )
    }
    if (liveBlocks.isEmpty()) {
        item(key = "livePreparing") {
            StoryLivePreparingHint(
                phaseLabel = phaseLabel,
                isDark = isDark,
                dotColor = accentColor,
                modifier = PAPER_COLUMN_MODIFIER,
            )
        }
    } else {
        itemsIndexed(liveBlocks, key = { _, block -> "live#$chapterNumber#${block.id}" }) { index, block ->
            val isLast = index == liveBlocks.lastIndex
            when (val kind = block.kind) {
                is StoryProseBlock.Kind.Paragraph -> StoryProseParagraph(
                    text = kind.text,
                    isFirstParagraph = block.isFirstParagraph,
                    isDark = isDark,
                    typography = typography,
                    showLiveCursor = isLast,
                    cursorColor = accentColor,
                    modifier = PAPER_COLUMN_MODIFIER,
                )
                StoryProseBlock.Kind.Divider -> StoryProseDivider(
                    isDark = isDark,
                    modifier = PAPER_COLUMN_MODIFIER,
                )
            }
        }
    }
}

/** 阅读器页内弹层态（精简后仅留 5 支对话框 + 「上一版」弹层）。 */
@Stable
internal class StoryReaderSheetsState {
    val dialog: MutableState<ReaderDialog?> = mutableStateOf(null)
    var showPreviousDraft by mutableStateOf(false)
}

@Composable
internal fun rememberStoryReaderSheetsState(): StoryReaderSheetsState = remember { StoryReaderSheetsState() }

/** 阅读器弹层与对话框整块（上一版弹层 + 错误提示弹窗 + 5 支精简对话框）。 */
@Composable
internal fun StoryReaderSheets(
    sheets: StoryReaderSheetsState,
    viewModel: StoryReaderViewModel,
    currentChapter: StoryChapterEntity?,
    previousDraft: StoryChapterDraft?,
    error: StoryReaderError?,
    haptics: StoryReaderHaptics,
    face: StoryReaderSheetFace = StoryReaderWarmSheetFace,
) {
    previousDraft?.takeIf { sheets.showPreviousDraft }?.let { draft ->
        face.PreviousDraftSheet(
            draft = draft,
            onRestore = { sheets.showPreviousDraft = false; haptics.light(); viewModel.restorePreviousDraft() },
            onDismiss = { sheets.showPreviousDraft = false },
        )
    }

    StoryReaderAlerts(error = error, viewModel = viewModel, face = face)

    StoryReaderDialogHost(
        dialogState = sheets.dialog,
        currentChapter = currentChapter,
        viewModel = viewModel,
        face = face,
    )
}
