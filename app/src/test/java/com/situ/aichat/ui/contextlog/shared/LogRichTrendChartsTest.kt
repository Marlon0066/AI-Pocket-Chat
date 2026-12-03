package com.situ.aichat.ui.contextlog.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-6（状态与日志重构·卷一 §7 · E10）：
 * 点击坐标反推日下标、纵轴 3/6/15 刻度取整、单调三次贝塞尔极端折返控制点严格钳位在 [minY, maxY]。
 */
class LogRichTrendChartsTest {

    @Test
    fun columnIndexAtX_mapsBoundsAndRejectsAxisOrInvalidInput() {
        assertNull(columnIndexAtX(10f, totalWidth = 320f, axisWidth = 32f, count = 7))
        assertNull(columnIndexAtX(321f, totalWidth = 320f, axisWidth = 32f, count = 7))
        assertNull(columnIndexAtX(100f, totalWidth = 320f, axisWidth = 32f, count = 0))

        // 绘图区 [32, 312] 宽 280，7 列每列宽 40
        assertEquals(0, columnIndexAtX(32f, totalWidth = 312f, axisWidth = 32f, count = 7))
        assertEquals(0, columnIndexAtX(71.9f, totalWidth = 312f, axisWidth = 32f, count = 7))
        assertEquals(1, columnIndexAtX(72f, totalWidth = 312f, axisWidth = 32f, count = 7))
        assertEquals(6, columnIndexAtX(312f, totalWidth = 312f, axisWidth = 32f, count = 7))
    }

    @Test
    fun niceCeilRich_isAlwaysDivisibleBy3() {
        assertEquals(3L, niceCeilRich(0))
        assertEquals(3L, niceCeilRich(3))
        assertEquals(6L, niceCeilRich(4))
        assertEquals(15L, niceCeilRich(12))
        assertEquals(150_000L, niceCeilRich(117_000))
        assertEquals(600_000L, niceCeilRich(382_000))
        for (v in listOf(0L, 1L, 17L, 999L, 123_456L, 2_500_000L)) {
            assertEquals("三等分恒为整数", 0L, niceCeilRich(v) % 3L)
        }
    }

    @Test
    fun monotonicCubicSegments_clampsExtremeZeroHundredZeroInsideBounds() {
        val minY = 20f
        val maxY = 120f
        // 对应 0% -> 100% -> 0% -> 100% 剧烈折返（屏幕坐标 y=maxY 是 0%，y=minY 是 100%）
        val points = listOf(
            40f to maxY,
            80f to minY,
            120f to maxY,
            160f to minY,
        )
        val segments = monotonicCubicSegments(points, minY = minY, maxY = maxY)
        assertEquals(3, segments.size)
        for (seg in segments) {
            assertTrue("cp1.y=${seg.cp1.second} 不得越界 [$minY, $maxY]", seg.cp1.second in minY..maxY)
            assertTrue("cp2.y=${seg.cp2.second} 不得越界 [$minY, $maxY]", seg.cp2.second in minY..maxY)
        }
        assertTrue(monotonicCubicSegments(listOf(40f to 60f), minY, maxY).isEmpty())
    }

    @Test
    fun richAxisLabel_avoidsRepeatedZeroForSmallChineseTotals() {
        assertEquals("0", richAxisLabel(0L, 3L, chineseUnits = true))
        assertEquals("1", richAxisLabel(1L, 3L, chineseUnits = true))
        assertEquals("200", richAxisLabel(200L, 600L, chineseUnits = true))
        assertEquals("1", richAxisLabel(10_000L, 30_000L, chineseUnits = true))
        assertEquals("2k", richAxisLabel(2_000L, 6_000L, chineseUnits = false))
    }
}
