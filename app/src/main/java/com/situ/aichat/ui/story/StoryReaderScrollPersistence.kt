package com.situ.aichat.ui.story

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.situ.aichat.data.local.entity.StoryChapterEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// ── 阅读器章节内滚动位置持久化（恢复 / 防抖保存 / 切章 flush 三效应）──
// 「接近顶部不保存」阈值与 iOS 映射见 story/StoryScrollRestoreLogic；存取经 StoryReaderViewModel 委托 store。
// 卷二 §2.2：新增 [skipResetChapterId] / [onConsumeSkipReset]——直播写完无缝交接给落库章时跳过 scrollToItem(0, 0) 保读者原位。

@Composable
internal fun StoryReaderScrollPersistence(
    chapterKey: String?,
    currentChapter: StoryChapterEntity?,
    listState: LazyListState,
    viewModel: StoryReaderViewModel,
    skipResetChapterId: String? = null,
    onConsumeSkipReset: () -> Unit = {},
) {
    // 滚动恢复（仅首个打开的章节）/ 直播交接免回顶 / 普通切章滚到顶。
    var resumedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(chapterKey) {
        val ch = currentChapter ?: return@LaunchedEffect
        val isLiveHandoff = skipResetChapterId != null && skipResetChapterId == ch.id
        if (!resumedOnce) {
            resumedOnce = true
            if (isLiveHandoff) {
                onConsumeSkipReset()
            } else {
                val pos = viewModel.loadScroll(ch.id)
                if (pos != null) {
                    delay(80)
                    listState.scrollToItem(pos.index, pos.offset)
                }
            }
        } else if (isLiveHandoff) {
            onConsumeSkipReset()
        } else {
            listState.scrollToItem(0, 0)
        }
    }
    // 滚动防抖保存（停 1s 落盘，crash 安全）。
    LaunchedEffect(chapterKey) {
        val ch = currentChapter ?: return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collectLatest { (index, offset) ->
                delay(1_000)
                viewModel.saveScroll(ch.id, index, offset)
            }
    }
    // 切章/离开立刻落盘当前章滚动（flush，= iOS flushScrollOffsetForChapter）。
    DisposableEffect(chapterKey) {
        onDispose {
            chapterKey?.let { viewModel.saveScroll(it, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
        }
    }
}
