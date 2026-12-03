package com.situ.aichat.ui.liuli.story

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryPlainProseParser
import com.situ.aichat.story.StoryProseBlock
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.liuli.page.LiuliBottomScrollEdge
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliTopScrollEdge
import com.situ.aichat.ui.liuli.page.liuliPageEdgeBelowStatus
import com.situ.aichat.ui.story.ReaderDialog
import com.situ.aichat.ui.story.StoryMoodBackground
import com.situ.aichat.ui.story.StoryMoodPalette
import com.situ.aichat.ui.story.StoryReaderHaptics
import com.situ.aichat.ui.story.StoryReaderNav
import com.situ.aichat.ui.story.StoryReaderSheetsState
import com.situ.aichat.ui.story.StoryReadingOverlay
import com.situ.aichat.ui.story.StoryStreamScrollEffect
import com.situ.aichat.ui.story.StoryStreamScrollState
import com.situ.aichat.ui.story.jumpToLiveReaderEnd
import com.situ.aichat.ui.story.rememberStoryProseProgress
import com.situ.aichat.ui.story.rememberStoryReaderChromeState
import com.situ.aichat.ui.story.shouldShowLiveStream
import com.situ.aichat.ui.story.storyReaderLivePaperItems
import com.situ.aichat.ui.story.storyReaderNav
import com.situ.aichat.ui.story.storyReaderPaperItems
import com.situ.aichat.ui.story.storyReaderSeekIndex
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch

/**
 * 琉璃故事阅读器主体（故事重构卷二：极简纯纸本 + 流式直播直出 + 不抢滚动条 + 极简章末推进卡）。
 *
 * 根部只读低频状态；高频 `liveContent` 下沉至 [LiuliStoryPaperList] 隔离顶/底外框与弹层重组。
 */
@Composable
internal fun LiuliStoryReaderBody(
    data: LiuliReaderData,
    generation: State<StoryGenerationTaskManager.GenerationProgress?>,
    blocks: List<StoryProseBlock>,
    typography: StoryReaderTypography,
    listState: LazyListState,
    sheets: StoryReaderSheetsState,
    haptics: StoryReaderHaptics,
    callbacks: LiuliReaderCallbacks,
    dialogs: @Composable () -> Unit = {},
) {
    val dark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val story = data.story
    val chapter = data.currentChapter

    val isGenerating by remember { derivedStateOf { generation.value != null } }
    val liveChapterNumber by remember { derivedStateOf { generation.value?.chapterNumber } }
    val hasLiveContent by remember { derivedStateOf { !generation.value?.liveContent.isNullOrBlank() } }

    var userDismissedLive by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(liveChapterNumber) { if (liveChapterNumber != null) userDismissedLive = false }

    val isOnLatestOrEmpty = data.chapters.isEmpty() || data.currentChapterId == data.chapters.lastOrNull()?.id
    val isViewingLiveStream = shouldShowLiveStream(
        hasActiveGeneration = isGenerating,
        isOnLatestOrEmpty = isOnLatestOrEmpty,
        userDismissedLive = userDismissedLive,
    )
    LaunchedEffect(isViewingLiveStream) { callbacks.onSetViewingLiveStream(isViewingLiveStream) }

    val streamScrollState = remember { StoryStreamScrollState() }
    val nav = storyReaderNav(data.chapters, data.currentChapterId, chapter, story?.status, isGenerating, data.hasPreviousDraft)
    val dockNav = if (isViewingLiveStream) {
        nav.copy(hasPrev = data.chapters.isNotEmpty(), hasNext = false, showContinueArc = false)
    } else {
        nav
    }
    val progress = rememberStoryProseProgress(
        listState = listState,
        blocks = if (isViewingLiveStream) emptyList() else blocks,
        hasRecap = !isViewingLiveStream && data.recapSummary != null,
    )
    val chrome = rememberStoryReaderChromeState(chapter?.id, listState)
    val isPreparingLive = isViewingLiveStream && !hasLiveContent
    val capsuleVisible = chrome.visible || chrome.menuOpen || isPreparingLive
    val dockVisible = chrome.visible || chrome.seeking
    val bottomEdgeAbove = when {
        !isViewingLiveStream && (isGenerating || data.readyChapter != null) -> READER_DOCK_RESERVE + 48.dp + LiuliPageGeometry.edgeTail
        dockVisible -> READER_DOCK_BOTTOM + READER_DOCK_HEIGHT + LiuliPageGeometry.edgeTail
        else -> LiuliPageGeometry.pageBottom
    }

    val onPrevChapter: () -> Unit = {
        if (isViewingLiveStream && data.chapters.isNotEmpty()) {
            if (data.currentChapterId == data.chapters.last().id) {
                userDismissedLive = true
            } else {
                userDismissedLive = true
                callbacks.onPrev()
            }
        } else {
            callbacks.onPrev()
        }
    }

    LiuliGlassHost(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(Modifier.fillMaxSize()) {
                StoryMoodBackground(dark)
                StoryReadingOverlay(dark)
                LiuliStoryPaperList(
                    data = data,
                    generation = generation,
                    blocks = blocks,
                    typography = typography,
                    isDark = dark,
                    isViewingLiveStream = isViewingLiveStream,
                    isGenerating = isGenerating,
                    nav = nav,
                    listState = listState,
                    streamScrollState = streamScrollState,
                    sheets = sheets,
                    callbacks = callbacks,
                    statusBarTop = statusBarTop,
                    navBarBottom = navBarBottom,
                    onToggleChrome = { chrome.toggle() },
                )
            }
            dialogs()
        },
        overlay = {
            LiuliTopScrollEdge(
                statusBarTop,
                belowStatus = liuliPageEdgeBelowStatus(collapsed = capsuleVisible, hasSubBar = false),
                wash = StoryMoodPalette.colors(dark).first(),
            )
            LiuliBottomScrollEdge(navBarBottom, aboveNav = bottomEdgeAbove, wash = StoryMoodPalette.colors(dark).last())

            LiuliStoryNewContentPill(
                visible = isViewingLiveStream && streamScrollState.hasUnreadBelow,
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
                val activeNum = liveChapterNumber
                if (activeNum != null) {
                    LiuliStoryLiveStatusPill(
                        chapterNumber = activeNum,
                        onWatchLive = {
                            haptics.light()
                            userDismissedLive = false
                            data.chapters.lastOrNull()?.id?.let(callbacks.onJumpToChapter)
                        },
                        onGoToChat = callbacks.onGoToChat,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 72.dp),
                    )
                } else {
                    data.readyChapter?.let { ready ->
                        LiuliStoryReadyButton(
                            ready = ready,
                            onOpen = callbacks.onOpenReadyChapter,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 72.dp),
                        )
                    }
                }
            }

            LiuliStoryReaderDock(
                visible = dockVisible,
                nav = dockNav,
                progress = progress,
                seekEnabled = chapter != null || isViewingLiveStream,
                onPrev = onPrevChapter,
                onNext = callbacks.onNext,
                onContinueArc = callbacks.onContinueArc,
                onSeek = { f ->
                    chrome.seeking = true
                    val index = storyReaderSeekIndex(f, listState.layoutInfo.totalItemsCount)
                    if (index >= 0) scope.launch { listState.scrollToItem(index) }
                },
                onSeekEnd = { chrome.seeking = false },
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            LiuliStoryReaderCapsule(
                visible = capsuleVisible,
                storyTitle = story?.title,
                chapter = chapter,
                fontSizeIndex = data.fontSizeIndex,
                onBack = callbacks.onBack,
                onOpenBookHub = story?.id?.let { sid -> { callbacks.onOpenBookHub(sid) } },
                onEditChapterSummary = if (chapter != null && !isViewingLiveStream) {
                    { sheets.dialog.value = ReaderDialog.ChapterSummary }
                } else {
                    null
                },
                onSetFontSizeIndex = callbacks.onSetFontSizeIndex,
                onMenuExpandedChange = { chrome.menuOpen = it },
                liveChapterNumber = if (isViewingLiveStream) liveChapterNumber else null,
            )
        },
    )
}

@Composable
private fun LiuliStoryPaperList(
    data: LiuliReaderData,
    generation: State<StoryGenerationTaskManager.GenerationProgress?>,
    blocks: List<StoryProseBlock>,
    typography: StoryReaderTypography,
    isDark: Boolean,
    isViewingLiveStream: Boolean,
    isGenerating: Boolean,
    nav: StoryReaderNav,
    listState: LazyListState,
    streamScrollState: StoryStreamScrollState,
    sheets: StoryReaderSheetsState,
    callbacks: LiuliReaderCallbacks,
    statusBarTop: Dp,
    navBarBottom: Dp,
    onToggleChrome: () -> Unit,
) {
    val gen = if (isViewingLiveStream) generation.value else null
    val liveBlocks = remember(gen?.liveContent) {
        gen?.liveContent?.let(StoryPlainProseParser::parse).orEmpty()
    }
    StoryStreamScrollEffect(
        isViewingLiveStream = isViewingLiveStream,
        liveChapterNumber = gen?.chapterNumber,
        liveContentLength = gen?.liveContent?.length ?: 0,
        listState = listState,
        scrollState = streamScrollState,
        liveBlockCount = liveBlocks.size,
    )
    val liveAccent = AppTheme.colors.accent.text

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) },
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(top = statusBarTop + 60.dp, bottom = navBarBottom + READER_DOCK_RESERVE + 40.dp),
    ) {
        if (isViewingLiveStream && gen != null) {
            storyReaderLivePaperItems(
                chapterNumber = gen.chapterNumber,
                liveTitle = gen.liveTitle,
                phaseLabel = gen.phase,
                liveBlocks = liveBlocks,
                isDark = isDark,
                typography = typography,
                accentColor = liveAccent,
                onGoToChat = callbacks.onGoToChat,
            )
        } else {
            storyReaderPaperItems(
                currentChapter = data.currentChapter,
                storyId = data.story?.id,
                recapSummary = data.recapSummary,
                blocks = blocks,
                isDark = isDark,
                typography = typography,
            )
            liuliStoryReaderEndItems(
                chapter = data.currentChapter,
                story = data.story,
                nav = nav,
                isGenerating = isGenerating,
                isDark = isDark,
                sheets = sheets,
                callbacks = callbacks,
            )
        }
    }
}
