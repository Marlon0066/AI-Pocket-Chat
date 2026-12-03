package com.situ.aichat.ui.story

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.diagnostics.perf.FrameSceneObserver
import com.situ.aichat.diagnostics.perf.PerfScenes
import com.situ.aichat.story.StoryPlainProseParser
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch

/**
 * 暖陶故事阅读器主屏（故事重构卷二：极简纯纸本阅读舞台 + 不抢滚动条流式直出 + 1 步章末推进卡）。
 */
@Composable
fun StoryReaderScreen(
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
    val activeGeneration by viewModel.activeGeneration.collectAsStateWithLifecycle()
    val readyChapter by viewModel.readyChapter.collectAsStateWithLifecycle()
    val handedOffLiveChapterId by viewModel.handedOffLiveChapterId.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val fontSizeIndex by viewModel.fontSizeIndex.collectAsStateWithLifecycle()
    val recapSummary by viewModel.recapSummary.collectAsStateWithLifecycle()
    val previousDraft by viewModel.previousDraft.collectAsStateWithLifecycle()
    val typography = remember(fontSizeIndex) { StoryReaderTypography.forIndex(fontSizeIndex) }

    val isDark = LocalIsDarkTheme.current
    val haptics = rememberStoryReaderHaptics()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    StoryReaderEffects(
        viewModel = viewModel,
        currentChapter = currentChapter,
        listState = listState,
        skipResetChapterId = handedOffLiveChapterId,
        onConsumeSkipReset = viewModel::consumeLiveHandoff,
    )

    val chapterKey = currentChapter?.id
    val proseBlocks = rememberStoryProseBlocks(currentChapter)
    val liveChapterNumber = activeGeneration?.chapterNumber
    var userDismissedLive by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(liveChapterNumber) { if (liveChapterNumber != null) userDismissedLive = false }

    val isOnLatestOrEmpty = chapters.isEmpty() || currentChapterId == chapters.lastOrNull()?.id
    val isViewingLiveStream = shouldShowLiveStream(
        hasActiveGeneration = activeGeneration != null,
        isOnLatestOrEmpty = isOnLatestOrEmpty,
        userDismissedLive = userDismissedLive,
    )
    LaunchedEffect(isViewingLiveStream) { viewModel.setViewingLiveStream(isViewingLiveStream) }

    val liveBlocks = remember(activeGeneration?.liveContent) {
        activeGeneration?.liveContent?.let(StoryPlainProseParser::parse).orEmpty()
    }
    val streamScrollState = remember { StoryStreamScrollState() }
    StoryStreamScrollEffect(
        isViewingLiveStream = isViewingLiveStream,
        liveChapterNumber = liveChapterNumber,
        liveContentLength = activeGeneration?.liveContent?.length ?: 0,
        listState = listState,
        scrollState = streamScrollState,
        liveBlockCount = liveBlocks.size,
    )

    val activeBlocks = if (isViewingLiveStream) liveBlocks else proseBlocks
    val progress = rememberStoryProseProgress(listState, activeBlocks, hasRecap = !isViewingLiveStream && recapSummary != null)
    val chrome = rememberStoryReaderChromeState(chapterKey, listState)
    val sheets = rememberStoryReaderSheetsState()
    var dialog by sheets.dialog

    val isGenerating = activeGeneration != null
    val isPreparingLive = isViewingLiveStream && liveBlocks.isEmpty()
    val nav = storyReaderNav(chapters, currentChapterId, currentChapter, story?.status, isGenerating, previousDraft != null)

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val onPrevChapter: () -> Unit = {
        if (isViewingLiveStream && chapters.isNotEmpty()) {
            if (currentChapterId == chapters.last().id) {
                userDismissedLive = true
            } else {
                userDismissedLive = true
                viewModel.goPrevious()
            }
        } else {
            viewModel.goPrevious()
        }
    }

    Box(Modifier.fillMaxSize()) {
        StoryMoodBackground(isDark)
        StoryReadingOverlay(isDark)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { chrome.toggle() }) },
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = statusBarTop + 60.dp, bottom = 108.dp + navBarBottom),
        ) {
            val gen = activeGeneration
            if (isViewingLiveStream && gen != null) {
                storyReaderLivePaperItems(
                    chapterNumber = gen.chapterNumber,
                    liveTitle = gen.liveTitle,
                    phaseLabel = gen.phase,
                    liveBlocks = liveBlocks,
                    isDark = isDark,
                    typography = typography,
                    accentColor = StoryReaderLayout.menuAccentColor(isDark),
                    onGoToChat = onGoToChat,
                )
            } else {
                storyReaderPaperItems(
                    currentChapter = currentChapter,
                    storyId = story?.id,
                    recapSummary = recapSummary,
                    blocks = proseBlocks,
                    isDark = isDark,
                    typography = typography,
                )
                storyMinimalContinueItem(
                    chapter = currentChapter,
                    isLatestChapter = nav.isLatestChapter,
                    isGenerating = isGenerating,
                    storyStatus = story?.status,
                    isDark = isDark,
                    canRewrite = nav.canRewrite,
                    canViewPreviousDraft = nav.canViewPreviousDraft,
                    onContinue = viewModel::continueNextChapter,
                    onRewrite = { dialog = ReaderDialog.RewriteConfirm },
                    onViewPreviousDraft = { sheets.showPreviousDraft = true },
                    onWriteEnding = { dialog = ReaderDialog.EndingPicker },
                    onContinueArc = viewModel::continueCompletedStory,
                )
            }
        }

        StoryNewContentPill(
            visible = isViewingLiveStream && streamScrollState.hasUnreadBelow,
            isDark = isDark,
            onClick = {
                haptics.light()
                scope.launch { jumpToLiveReaderEnd(listState, streamScrollState) }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 72.dp),
        )

        if (!isViewingLiveStream) {
            val gen = activeGeneration
            if (gen != null) {
                StoryLiveStatusPill(
                    chapterNumber = gen.chapterNumber,
                    isDark = isDark,
                    onWatchLive = {
                        haptics.light()
                        userDismissedLive = false
                        chapters.lastOrNull()?.id?.let(viewModel::goToChapter)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 72.dp),
                )
            } else {
                readyChapter?.let { ready ->
                    StoryReadyPill(
                        ready = ready,
                        isDark = isDark,
                        onOpen = { haptics.light(); viewModel.openReadyChapter() },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 72.dp),
                    )
                }
            }
        }

        BottomCapsule(
            hasPrev = if (isViewingLiveStream) chapters.isNotEmpty() else nav.hasPrev,
            hasNext = if (isViewingLiveStream) false else nav.hasNext,
            showContinueArc = !isViewingLiveStream && nav.showContinueArc,
            progressPercent = progress.percent.value,
            remainingMinutes = progress.remainingMinutes.value,
            visible = chrome.visible,
            onPrev = onPrevChapter,
            onNext = viewModel::goNext,
            onContinueArc = viewModel::continueCompletedStory,
            isDark = isDark,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )

        AnimatedVisibility(
            visible = chrome.visible || chrome.menuOpen || isPreparingLive,
            enter = fadeIn(tween(250)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopBar(
                chapter = currentChapter,
                storyTitle = story?.title,
                isDark = isDark,
                fontSizeIndex = fontSizeIndex,
                onBack = onBack,
                onOpenBookHub = story?.id?.let { sid -> { onOpenBookHub(sid) } },
                onEditChapterSummary = if (currentChapter != null && !isViewingLiveStream) {
                    { dialog = ReaderDialog.ChapterSummary }
                } else {
                    null
                },
                onSetFontSizeIndex = { haptics.selection(); viewModel.setFontSizeIndex(it) },
                onMenuExpandedChange = { chrome.menuOpen = it },
                liveChapterNumber = if (isViewingLiveStream) liveChapterNumber else null,
            )
        }
    }

    StoryReaderSheets(
        sheets = sheets,
        viewModel = viewModel,
        currentChapter = currentChapter,
        previousDraft = previousDraft,
        error = error,
        haptics = haptics,
    )
}
