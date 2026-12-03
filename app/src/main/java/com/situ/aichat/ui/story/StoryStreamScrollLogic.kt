package com.situ.aichat.ui.story

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 底部宽容带阈值（dp）：用户手指上滑超过此距离即立刻锁定不抢滚动条（故事重构卷二 §3.2）。 */
internal const val STREAM_BOTTOM_THRESHOLD_DP = 80

/**
 * 直播流视图分流纯函数（故事重构卷二 §3.2）。
 *
 * 仅当存在活跃生成、读者停在最新章（或空书首章）且未主动切去翻旧章时，纸面直接渲染正在写作的直播正文。
 */
internal fun shouldShowLiveStream(
    hasActiveGeneration: Boolean,
    isOnLatestOrEmpty: Boolean,
    userDismissedLive: Boolean,
): Boolean = hasActiveGeneration && isOnLatestOrEmpty && !userDismissedLive

/**
 * 判断列表是否处于底部宽容带内（故事重构卷二 §3.2）。
 *
 * [LazyListLayoutInfo] 为纯接口，可在纯 JVM 单测中构造 fake 几何精确锁定边界。
 */
internal fun isNearListBottom(layoutInfo: LazyListLayoutInfo, thresholdPx: Int): Boolean {
    val total = layoutInfo.totalItemsCount
    if (total <= 0) return true
    val last = layoutInfo.visibleItemsInfo.lastOrNull() ?: return true
    if (last.index < total - 1) return false
    val readableBottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    return (last.offset + last.size) - readableBottom <= thresholdPx
}

/**
 * 不抢滚动条流式跟随纯状态机（故事重构卷二 §3.2）。
 *
 * - 进入直播首帧默认开启自动跟底（[autoFollow] = true）；
 * - 一旦用户手动上滑离开底部宽容带，[autoFollow] 立刻翻为 false，后续新字到达严禁自动滚动，
 *   改为亮起右下角「↓ 新内容」胶囊（[hasUnreadBelow] = true）；
 * - 用户自行滑回底部静止或点击「↓ 新内容」后恢复自动跟底并隐去胶囊。
 */
@Stable
internal class StoryStreamScrollState {
    var autoFollow: Boolean by mutableStateOf(true)
        private set

    var hasUnreadBelow: Boolean by mutableStateOf(false)
        private set

    /** 正在执行用户点击「↓ 新内容」后的程序化回底动画，期间忽略中间帧 `isScrollInProgress && !nearBottom` 防自撤跟底。 */
    private var programmaticJumpInFlight: Boolean = false

    fun resetForNewStream() {
        programmaticJumpInFlight = false
        autoFollow = true
        hasUnreadBelow = false
    }

    fun onScrollSnapshot(isScrollInProgress: Boolean, nearBottom: Boolean) {
        if (isScrollInProgress && !nearBottom) {
            if (!programmaticJumpInFlight) {
                autoFollow = false
            }
        } else if (nearBottom && !isScrollInProgress) {
            autoFollow = true
            hasUnreadBelow = false
        }
    }

    /** 新流式文本到达时调用：返回 true 表示允许温和跟底，false 表示严禁滚动并亮起浮标。 */
    fun onLiveContentGrew(): Boolean = if (autoFollow) {
        hasUnreadBelow = false
        true
    } else {
        hasUnreadBelow = true
        false
    }

    fun onTapJumpToLatest() {
        autoFollow = true
        hasUnreadBelow = false
    }

    /** 程序化回底开始：锁定跳跃态，避免动画首帧尚未到达底部时被快照误判为用户手动上滑。 */
    fun beginJumpToLatest() {
        programmaticJumpInFlight = true
        autoFollow = true
        hasUnreadBelow = false
    }

    /** 程序化回底结束（无论正常完成或协程取消），恢复手势上滑监听。 */
    fun endJumpToLatest() {
        programmaticJumpInFlight = false
    }
}
