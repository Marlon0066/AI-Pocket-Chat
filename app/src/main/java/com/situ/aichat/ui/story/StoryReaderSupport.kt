package com.situ.aichat.ui.story

import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.story.StoryPlainProseParser
import com.situ.aichat.story.StoryProseBlock
import com.situ.aichat.story.StoryStatus
import kotlinx.coroutines.delay

// 阅读器两张脸共用的状态 / 派生量 / 进页事（故事重构卷二 §2.2）。
// 暖陶主屏与琉璃 LiuliStoryReaderScreen 共用唯一事实源，避免双脸行为漂移。

internal data class StoryReaderNav(
    val chapterIndex: Int,
    val isLatestChapter: Boolean,
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val showContinueArc: Boolean,
    val canRewrite: Boolean,
    val canViewPreviousDraft: Boolean,
)

internal fun storyReaderNav(
    chapters: List<StoryChapterEntity>,
    currentChapterId: String,
    currentChapter: StoryChapterEntity?,
    storyStatus: String?,
    isGenerating: Boolean,
    hasPreviousDraft: Boolean,
): StoryReaderNav {
    val chapterIndex = chapters.indexOfFirst { it.id == currentChapterId }
    val isLatestChapter = currentChapter?.id == chapters.lastOrNull()?.id
    return StoryReaderNav(
        chapterIndex = chapterIndex,
        isLatestChapter = isLatestChapter,
        hasPrev = chapterIndex > 0,
        hasNext = chapterIndex in 0 until (chapters.size - 1),
        showContinueArc = chapterIndex == chapters.lastIndex && storyStatus == StoryStatus.COMPLETED,
        canRewrite = isLatestChapter && !isGenerating && chapters.isNotEmpty(),
        canViewPreviousDraft = isLatestChapter && !isGenerating && hasPreviousDraft,
    )
}

/** 极简纯纸本段落块（卷二 §2.2·键 = 章 id + 正文）。 */
@Composable
internal fun rememberStoryProseBlocks(currentChapter: StoryChapterEntity?): List<StoryProseBlock> =
    remember(currentChapter?.id, currentChapter?.content) {
        currentChapter?.let { StoryPlainProseParser.parse(it.content) } ?: emptyList()
    }

/** 进页事：常亮屏、一次性 Toast、章节滚动持久化（接入直播无缝交接免回顶标记）。 */
@Composable
internal fun StoryReaderEffects(
    viewModel: StoryReaderViewModel,
    currentChapter: StoryChapterEntity?,
    listState: LazyListState,
    skipResetChapterId: String?,
    onConsumeSkipReset: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { resId -> Toast.makeText(context, resId, Toast.LENGTH_SHORT).show() }
    }
    StoryReaderScrollPersistence(
        chapterKey = currentChapter?.id,
        currentChapter = currentChapter,
        listState = listState,
        viewModel = viewModel,
        skipResetChapterId = skipResetChapterId,
        onConsumeSkipReset = onConsumeSkipReset,
    )
}

/**
 * 不抢滚动条流式跟随效应（暖陶与琉璃双脸共用·卷二 §3.2）：
 * - 新章起写自动复位 `autoFollow = true`；
 * - 用户上滑超过 80dp 宽容带立即脱离跟底，此后严禁触发任何 `scrollToItem` / `animateScrollToItem`；
 * - 仍在跟底态且未处于手指拖动时，新字到达温和保持末段完整可见。
 */
@Composable
internal fun StoryStreamScrollEffect(
    isViewingLiveStream: Boolean,
    liveChapterNumber: Int?,
    liveContentLength: Int,
    listState: LazyListState,
    scrollState: StoryStreamScrollState,
    liveBlockCount: Int = 0,
) {
    val thresholdPx = with(LocalDensity.current) { STREAM_BOTTOM_THRESHOLD_DP.dp.roundToPx() }
    LaunchedEffect(liveChapterNumber) {
        if (liveChapterNumber != null) scrollState.resetForNewStream()
    }
    LaunchedEffect(isViewingLiveStream, listState, thresholdPx) {
        if (!isViewingLiveStream) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress to isNearListBottom(listState.layoutInfo, thresholdPx) }
            .collect { (scrolling, nearBottom) ->
                scrollState.onScrollSnapshot(isScrollInProgress = scrolling, nearBottom = nearBottom)
            }
    }
    LaunchedEffect(isViewingLiveStream, liveContentLength, liveBlockCount) {
        if (!isViewingLiveStream || liveContentLength <= 0) return@LaunchedEffect
        if (scrollState.onLiveContentGrew() && !listState.isScrollInProgress) {
            // 等当帧新段落完成测量后再读 totalItemsCount，防新段首帧漏滚。
            withFrameNanos {}
            if (scrollState.autoFollow && !listState.isScrollInProgress) {
                val lastIndex = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                listState.scrollToItem(lastIndex, Int.MAX_VALUE / 4)
            }
        }
    }
}

/** 沉浸式工具栏显隐状态机（两张脸共用）。 */
@Stable
internal class StoryReaderChromeState {
    var visible by mutableStateOf(true)
    var userToggled by mutableStateOf(false)
    var menuOpen by mutableStateOf(false)
    var seeking by mutableStateOf(false)

    fun toggle() {
        userToggled = true
        visible = !visible
    }
}

@Composable
internal fun rememberStoryReaderChromeState(chapterKey: String?, listState: LazyListState): StoryReaderChromeState {
    val state = remember { StoryReaderChromeState() }
    val isScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    LaunchedEffect(chapterKey) {
        state.userToggled = false
        state.visible = true
        delay(2_500)
        if (!state.userToggled && !state.menuOpen && !state.seeking) state.visible = false
    }
    LaunchedEffect(isScrolling) { if (isScrolling && !state.seeking) state.visible = false }
    return state
}

/** 阅读进度两量（读点由调用方决定，琉璃把读点下沉进进度坞）。 */
@Stable
internal class StoryReaderProgress(val percent: State<Int>, val remainingMinutes: State<Int>)

@Composable
internal fun rememberStoryProseProgress(
    listState: LazyListState,
    blocks: List<StoryProseBlock>,
    hasRecap: Boolean,
): StoryReaderProgress {
    val percent = remember { derivedStateOf { StoryReaderProgressBridge.percent(listState.layoutInfo) } }
    val remaining = remember(blocks, hasRecap) {
        derivedStateOf { StoryReaderProgressBridge.remainingMinutes(listState.layoutInfo, hasRecap, blocks) }
    }
    return StoryReaderProgress(percent, remaining)
}

/** 平滑滚至列表末项底端（确保长末段的流式新字与脉冲墨点完整可见）。 */
internal suspend fun LazyListState.animateScrollToReaderEnd() {
    val last = (layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
    animateScrollToItem(last, Int.MAX_VALUE / 4)
}

/** 点击「↓ 新内容」回底封装：跳跃期间锁定 `programmaticJumpInFlight` 防快照自撤跟底。 */
internal suspend fun jumpToLiveReaderEnd(
    listState: LazyListState,
    scrollState: StoryStreamScrollState,
) {
    scrollState.beginJumpToLatest()
    try {
        listState.animateScrollToReaderEnd()
    } finally {
        scrollState.endJumpToLatest()
    }
}

/** 进度坞拖到比例 [fraction] → 滚到第几项（顶对齐·纯·T1）；列表没有项 → -1。 */
internal fun storyReaderSeekIndex(fraction: Float, totalItems: Int): Int {
    if (totalItems <= 0) return -1
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    return (f * totalItems).toInt().coerceIn(0, totalItems - 1)
}

/** 顶栏书名纯解析（T1）：加载中（`!loaded` 且无标题）返 `""` 防闪「未命名章节」；已加载且空白才回落 [untitledFallback]。 */
internal fun resolveStoryReaderCapsuleTitle(
    storyTitle: String?,
    loaded: Boolean,
    untitledFallback: String,
): String = when {
    !storyTitle.isNullOrBlank() -> storyTitle
    !loaded -> ""
    else -> untitledFallback
}

/** 顶栏书名兜底：加载中返回空串不闪现，实体已就绪且空白才回落「未命名章节」。 */
@Composable
internal fun storyReaderCapsuleTitle(
    storyTitle: String?,
    loaded: Boolean = storyTitle != null,
): String = resolveStoryReaderCapsuleTitle(
    storyTitle = storyTitle,
    loaded = loaded,
    untitledFallback = stringResource(R.string.story_reader_untitled),
)

/** 顶栏「· 第 N 章」：直播态优先显示正在写的 [chapterNumberOverride]，否则取当前落库章号；均空 → null。 */
@Composable
internal fun storyReaderChapterSuffix(
    chapter: StoryChapterEntity?,
    chapterNumberOverride: Int? = null,
): String? {
    val num = chapterNumberOverride ?: chapter?.chapterNumber ?: return null
    return "· " + stringResource(R.string.story_reader_chapter_n, num)
}
