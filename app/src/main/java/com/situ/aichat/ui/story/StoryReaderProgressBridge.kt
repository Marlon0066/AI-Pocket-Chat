package com.situ.aichat.ui.story

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import com.situ.aichat.story.StoryProseBlock
import com.situ.aichat.story.StoryReadingProgress

/**
 * 阅读进度的 layoutInfo 取参层（视口底边模型）。
 *
 * 纯计算在 [StoryReadingProgress]；本层只回答两问：视口底边现在压在第几项的百分之几？完全越过了哪一项？
 * 无状态纯几何——[LazyListLayoutInfo] 均为接口，fake 即可纯 JVM 单测。
 */
internal object StoryReaderProgressBridge {

    /**
     * 底部胶囊百分比：视口底边扫过的项占总项数之比。
     * 滚到底时最后项完整可见（fraction 精确 = 1）→ 恒 100；布局前空列表 → 0。
     */
    fun percent(li: LazyListLayoutInfo): Int {
        val last = li.visibleItemsInfo.lastOrNull() ?: return 0
        val fraction = if (last.size <= 0) 1f else (readableBottom(li) - last.offset).toFloat() / last.size
        return StoryReadingProgress.percent(last.index, fraction, li.totalItemsCount)
    }

    /**
     * 底部胶囊剩余分钟：视口底边完全越过的正文块算已读，剩余块按字数估时。
     * [hasRecap] =「上回说到」回顾条是否在列——在则正文块从 index 2 起，否则 1（封面恒 0）。
     */
    fun remainingMinutes(li: LazyListLayoutInfo, hasRecap: Boolean, blocks: List<StoryProseBlock>): Int {
        val consumed = consumedBodyBlocks(li, hasRecap, blocks.size)
        val remainingChars = blocks.drop(consumed).sumOf { proseBlockTextLength(it) }
        return StoryReadingProgress.remainingMinutes(remainingChars)
    }

    private fun consumedBodyBlocks(li: LazyListLayoutInfo, hasRecap: Boolean, bodyCount: Int): Int {
        val bottom = readableBottom(li)
        val lastPassed = li.visibleItemsInfo.lastOrNull { it.offset + it.size <= bottom }?.index
            ?: ((li.visibleItemsInfo.firstOrNull()?.index ?: 0) - 1)
        val bodyStart = if (hasRecap) 2 else 1
        return StoryReadingProgress.consumedBodyBlocks(lastPassed, bodyStart, bodyCount)
    }

    /** 可读区底边（内容坐标系）：视口末端刨掉给悬浮胶囊留的底部 contentPadding。 */
    private fun readableBottom(li: LazyListLayoutInfo): Int = li.viewportEndOffset - li.afterContentPadding

    /** 纯纸本块的可读字数（分隔线无字数）。 */
    private fun proseBlockTextLength(block: StoryProseBlock): Int = when (val k = block.kind) {
        is StoryProseBlock.Kind.Paragraph -> k.text.length
        StoryProseBlock.Kind.Divider -> 0
    }
}
