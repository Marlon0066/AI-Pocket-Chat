package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.diagnostics.perf.FrameSceneObserver
import com.situ.aichat.diagnostics.perf.PerfScenes
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.ui.story.StoryReadyChapter
import com.situ.aichat.ui.story.StoryReaderEffects
import com.situ.aichat.ui.story.StoryReaderSheets
import com.situ.aichat.ui.story.StoryReaderViewModel
import com.situ.aichat.ui.story.rememberStoryProseBlocks
import com.situ.aichat.ui.story.rememberStoryReaderHaptics
import com.situ.aichat.ui.story.rememberStoryReaderSheetsState

/** 琉璃阅读器要画的数据（无 VM 页入参·测试直接造）。 */
@Immutable
internal data class LiuliReaderData(
    val story: StoryEntity?,
    val chapters: List<StoryChapterEntity>,
    val currentChapter: StoryChapterEntity?,
    val currentChapterId: String,
    val fontSizeIndex: Int,
    val recapSummary: String?,
    val hasPreviousDraft: Boolean,
    val readyChapter: StoryReadyChapter?,
)

/** 琉璃阅读器的全部 VM 回调。 */
internal class LiuliReaderCallbacks(
    val onBack: () -> Unit,
    val onOpenBookHub: (storyId: String) -> Unit,
    val onGoToChat: () -> Unit,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onContinueNext: (String) -> Unit,
    val onContinueArc: () -> Unit,
    val onSetFontSizeIndex: (Int) -> Unit,
    val onOpenReadyChapter: () -> Unit,
    val onJumpToChapter: (String) -> Unit = {},
    val onSetViewingLiveStream: (Boolean) -> Unit = {},
)

/** 琉璃故事阅读器主入口（与暖陶共用同一 VM、纯纸本解析器、流式零跳顶交接与极简章末推进）。 */
@Composable
internal fun LiuliStoryReaderScreen(
    onBack: () -> Unit,
    onGoToChat: () -> Unit,
    onOpenBookHub: (storyId: String) -> Unit,
    viewModel: StoryReaderViewModel = hiltViewModel(),
) {
    FrameSceneObserver(PerfScenes.STORY_READER)
    val story by viewModel.story.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val currentChapter by viewModel.currentChapter.collectAsStateWithLifecycle()
    val currentChapterId by viewModel.currentChapterId.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val fontSizeIndex by viewModel.fontSizeIndex.collectAsStateWithLifecycle()
    val recapSummary by viewModel.recapSummary.collectAsStateWithLifecycle()
    val previousDraft by viewModel.previousDraft.collectAsStateWithLifecycle()
    val readyChapter by viewModel.readyChapter.collectAsStateWithLifecycle()
    val handedOffLiveChapterId by viewModel.handedOffLiveChapterId.collectAsStateWithLifecycle()
    val generation = viewModel.activeGeneration.collectAsStateWithLifecycle()
    val typography = remember(fontSizeIndex) { StoryReaderTypography.forIndex(fontSizeIndex) }

    val haptics = rememberStoryReaderHaptics()
    val listState = rememberLazyListState()
    StoryReaderEffects(
        viewModel = viewModel,
        currentChapter = currentChapter,
        listState = listState,
        skipResetChapterId = handedOffLiveChapterId,
        onConsumeSkipReset = viewModel::consumeLiveHandoff,
    )

    val proseBlocks = rememberStoryProseBlocks(currentChapter)
    val sheets = rememberStoryReaderSheetsState()

    LiuliStoryReaderBody(
        data = LiuliReaderData(
            story = story,
            chapters = chapters,
            currentChapter = currentChapter,
            currentChapterId = currentChapterId,
            fontSizeIndex = fontSizeIndex,
            recapSummary = recapSummary,
            hasPreviousDraft = previousDraft != null,
            readyChapter = readyChapter,
        ),
        generation = generation,
        blocks = proseBlocks,
        typography = typography,
        listState = listState,
        sheets = sheets,
        haptics = haptics,
        callbacks = LiuliReaderCallbacks(
            onBack = onBack,
            onOpenBookHub = onOpenBookHub,
            onGoToChat = onGoToChat,
            onPrev = viewModel::goPrevious,
            onNext = viewModel::goNext,
            onContinueNext = viewModel::continueNextChapter,
            onContinueArc = viewModel::continueCompletedStory,
            onSetFontSizeIndex = { haptics.selection(); viewModel.setFontSizeIndex(it) },
            onOpenReadyChapter = { haptics.light(); viewModel.openReadyChapter() },
            onJumpToChapter = viewModel::goToChapter,
            onSetViewingLiveStream = viewModel::setViewingLiveStream,
        ),
        dialogs = {
            StoryReaderSheets(
                sheets = sheets,
                viewModel = viewModel,
                currentChapter = currentChapter,
                previousDraft = previousDraft,
                error = error,
                haptics = haptics,
                face = LiuliStoryReaderSheetFace,
            )
        },
    )
}
