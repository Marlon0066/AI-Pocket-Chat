package com.situ.aichat.ui.story

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-2（故事重构卷二 §7）：直播流分流、底部宽容带判定与不抢滚动条纯状态机测试。
 */
class StoryStreamScrollLogicTest {

    @Test
    fun streamBottomThresholdConstantIsLockedAt80Dp() {
        assertEquals(80, STREAM_BOTTOM_THRESHOLD_DP)
    }

    @Test
    fun shouldShowLiveStreamTruthTable() {
        assertTrue(shouldShowLiveStream(hasActiveGeneration = true, isOnLatestOrEmpty = true, userDismissedLive = false))
        assertFalse(shouldShowLiveStream(hasActiveGeneration = false, isOnLatestOrEmpty = true, userDismissedLive = false))
        assertFalse(shouldShowLiveStream(hasActiveGeneration = true, isOnLatestOrEmpty = false, userDismissedLive = false))
        assertFalse(shouldShowLiveStream(hasActiveGeneration = true, isOnLatestOrEmpty = true, userDismissedLive = true))
        assertFalse(shouldShowLiveStream(hasActiveGeneration = false, isOnLatestOrEmpty = false, userDismissedLive = true))
    }

    @Test
    fun isNearListBottomChecksThresholdAndLastItemBoundary() {
        // viewportEndOffset = 800, afterContentPadding = 100 → readableBottom = 700, thresholdPx = 80
        assertTrue(isNearListBottom(fakeLayout(emptyList(), total = 0), thresholdPx = 80))
        // 非末项可见 → 必为 false
        assertFalse(
            isNearListBottom(
                fakeLayout(listOf(item(index = 3, offset = 400, size = 200)), total = 6),
                thresholdPx = 80,
            ),
        )
        // 末项底边 = 780，恰好超出 readableBottom 80px（<= 80）→ 仍在底带内
        assertTrue(
            isNearListBottom(
                fakeLayout(listOf(item(index = 5, offset = 580, size = 200)), total = 6),
                thresholdPx = 80,
            ),
        )
        // 末项底边 = 781，超出 81px（> 80）→ 已脱离底带
        assertFalse(
            isNearListBottom(
                fakeLayout(listOf(item(index = 5, offset = 581, size = 200)), total = 6),
                thresholdPx = 80,
            ),
        )
    }

    @Test
    fun scrollStateDetachesOnUserScrollUpAndNeverStealsScrollbar() {
        val state = StoryStreamScrollState()
        assertTrue(state.autoFollow)
        assertFalse(state.hasUnreadBelow)
        assertTrue(state.onLiveContentGrew())
        assertFalse(state.hasUnreadBelow)

        // 用户手动上滑离开底部 → 立即脱离跟底
        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        assertFalse(state.autoFollow)

        // 后续新内容不断到达 → 严禁跟底，亮起「↓ 新内容」浮标
        assertFalse(state.onLiveContentGrew())
        assertTrue(state.hasUnreadBelow)
        assertFalse(state.autoFollow)

        // 停在半腰静止不会误恢复
        state.onScrollSnapshot(isScrollInProgress = false, nearBottom = false)
        assertFalse(state.autoFollow)
        assertTrue(state.hasUnreadBelow)

        // 用户自行滚回底部且手指停稳 → 自动恢复跟底并消掉浮标
        state.onScrollSnapshot(isScrollInProgress = false, nearBottom = true)
        assertTrue(state.autoFollow)
        assertFalse(state.hasUnreadBelow)
        assertTrue(state.onLiveContentGrew())
    }

    @Test
    fun tapJumpToLatestAndResetRestoreAutoFollow() {
        val state = StoryStreamScrollState()
        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        assertFalse(state.onLiveContentGrew())
        assertTrue(state.hasUnreadBelow)

        state.onTapJumpToLatest()
        assertTrue(state.autoFollow)
        assertFalse(state.hasUnreadBelow)

        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        state.onLiveContentGrew()
        state.resetForNewStream()
        assertTrue(state.autoFollow)
        assertFalse(state.hasUnreadBelow)
    }

    @Test
    fun programmaticJumpIgnoresMidFlightScrollAndRestoresManualDetachAfterEnd() {
        val state = StoryStreamScrollState()
        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        assertFalse(state.onLiveContentGrew())
        assertTrue(state.hasUnreadBelow)

        // 点击「↓ 新内容」启动程序化回底：中途列表尚未到达底部时，绝不能把自己打回 autoFollow = false
        state.beginJumpToLatest()
        assertTrue(state.autoFollow)
        assertFalse(state.hasUnreadBelow)

        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        assertTrue("程序化回底动画中不得被误判为用户上滑", state.autoFollow)
        assertTrue("回底途中来新字仍应保持跟底且不闪回浮标", state.onLiveContentGrew())
        assertFalse(state.hasUnreadBelow)

        // 跳跃结束后恢复真实用户上滑脱离
        state.endJumpToLatest()
        state.onScrollSnapshot(isScrollInProgress = true, nearBottom = false)
        assertFalse("跳跃结束后用户再次上滑应立刻脱离跟底", state.autoFollow)
        assertFalse(state.onLiveContentGrew())
        assertTrue(state.hasUnreadBelow)
    }

    private fun item(index: Int, offset: Int, size: Int): LazyListItemInfo = object : LazyListItemInfo {
        override val index = index
        override val offset = offset
        override val size = size
        override val key: Any = index
        override val contentType: Any? = null
    }

    private fun fakeLayout(items: List<LazyListItemInfo>, total: Int): LazyListLayoutInfo = object : LazyListLayoutInfo {
        override val visibleItemsInfo = items
        override val totalItemsCount = total
        override val viewportStartOffset = 0
        override val viewportEndOffset = 800
        override val afterContentPadding = 100
    }
}
