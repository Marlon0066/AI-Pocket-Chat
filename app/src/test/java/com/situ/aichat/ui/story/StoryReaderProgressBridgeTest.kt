package com.situ.aichat.ui.story

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import com.situ.aichat.story.StoryProseBlock
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T2：进度取参桥的几何用例（视口底边模型 · 纯纸本 [StoryProseBlock] 单口）。
 *
 * 公共几何：viewportEndOffset=800、底部胶囊 contentPadding=96 → 可读底边 = 704（内容坐标系）。
 * 列表 12 项 = 封面(0) + 正文 9 块(1..9) + 章末区(10..11)；正文每块 400 字（= 1 分钟/块）。
 */
class StoryReaderProgressBridgeTest {

    private val body = List(9) { i ->
        StoryProseBlock(id = i, kind = StoryProseBlock.Kind.Paragraph("字".repeat(400)), isFirstParagraph = i == 0)
    }

    @Test fun `scrolled to bottom with short end-zone items reports full and zero minutes`() {
        val li = fakeLayout(
            items = listOf(item(6, -50, 100), item(7, 50, 100), item(8, 150, 100), item(9, 250, 150), item(10, 400, 120), item(11, 520, 184)),
            total = 12,
        )
        assertEquals(100, StoryReaderProgressBridge.percent(li))
        assertEquals(0, StoryReaderProgressBridge.remainingMinutes(li, hasRecap = false, blocks = body))
    }

    @Test fun `at top only the seen sliver counts and all body remains`() {
        val li = fakeLayout(items = listOf(item(0, 0, 600), item(1, 600, 200)), total = 12)
        assertEquals(12, StoryReaderProgressBridge.percent(li))
        assertEquals(9, StoryReaderProgressBridge.remainingMinutes(li, hasRecap = false, blocks = body))
    }

    @Test fun `recap strip shifts body start so consumed blocks do not overcount`() {
        val li = fakeLayout(items = listOf(item(2, 0, 500), item(3, 500, 204)), total = 13)
        assertEquals(7, StoryReaderProgressBridge.remainingMinutes(li, hasRecap = true, blocks = body))
    }

    @Test fun `empty layout degrades to zero percent and full estimate`() {
        val li = fakeLayout(items = emptyList(), total = 0)
        assertEquals(0, StoryReaderProgressBridge.percent(li))
        assertEquals(9, StoryReaderProgressBridge.remainingMinutes(li, hasRecap = false, blocks = body))
    }

    @Test fun `single oversized block spanning viewport falls back to previous items`() {
        val li = fakeLayout(items = listOf(item(3, -1200, 2000)), total = 12)
        assertEquals(32, StoryReaderProgressBridge.percent(li))
        assertEquals(7, StoryReaderProgressBridge.remainingMinutes(li, hasRecap = false, blocks = body))
    }

    @Test fun `zero height last item counts as fully read`() {
        val li = fakeLayout(items = listOf(item(10, 500, 200), item(11, 704, 0)), total = 12)
        assertEquals(100, StoryReaderProgressBridge.percent(li))
    }

    @Test fun `prose blocks overload deducts read paragraphs ignores dividers and honors recap offset`() {
        val blocks = listOf(
            StoryProseBlock(0, StoryProseBlock.Kind.Paragraph("字".repeat(400)), isFirstParagraph = true),
            StoryProseBlock(1, StoryProseBlock.Kind.Divider),
            StoryProseBlock(2, StoryProseBlock.Kind.Paragraph("字".repeat(800))),
            StoryProseBlock(3, StoryProseBlock.Kind.Paragraph("字".repeat(400))),
        )
        val noRecap = fakeLayout(items = listOf(item(1, 0, 300), item(2, 300, 100), item(3, 400, 500)), total = 6)
        assertEquals(3, StoryReaderProgressBridge.remainingMinutes(noRecap, hasRecap = false, blocks = blocks))

        val withRecap = fakeLayout(items = listOf(item(2, 0, 400), item(3, 400, 400)), total = 7)
        assertEquals(3, StoryReaderProgressBridge.remainingMinutes(withRecap, hasRecap = true, blocks = blocks))

        val atBottom = fakeLayout(items = listOf(item(4, 300, 200), item(5, 500, 204)), total = 6)
        assertEquals(0, StoryReaderProgressBridge.remainingMinutes(atBottom, hasRecap = false, blocks = blocks))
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
        override val afterContentPadding = 96
    }
}
