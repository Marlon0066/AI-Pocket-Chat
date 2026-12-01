package com.situ.aichat.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WallpaperBlur.boxBlur] 纯函数单测（毛玻璃模糊核·无 Android 依赖）。锁定：均匀场不变 / 单点扩散并变暗 /
 * 对称性 / radius<1 空操作 / 通道独立。打包后玻璃栏靠它出磨砂，错了质感全毁，故钉死。
 */
class WallpaperBlurTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(c: Int) = (c ushr 16) and 0xFF
    private fun alpha(c: Int) = (c ushr 24) and 0xFF

    @Test
    fun uniformFieldStaysUnchanged() {
        val w = 6
        val h = 5
        val color = argb(255, 128, 130, 132)
        val px = IntArray(w * h) { color }
        WallpaperBlur.boxBlur(px, w, h, 2, 3)
        px.forEach { assertEquals("均匀场模糊后须不变", color, it) }
    }

    @Test
    fun radiusBelowOneIsNoOp() {
        val w = 4
        val h = 4
        val px = IntArray(w * h) { if (it == 0) argb(255, 255, 255, 255) else argb(255, 0, 0, 0) }
        val before = px.copyOf()
        WallpaperBlur.boxBlur(px, w, h, 0, 3)
        assertArrayEquals("radius<1 须空操作", before, px)
    }

    @Test
    fun passesBelowOneIsNoOp() {
        val w = 4
        val h = 4
        val px = IntArray(w * h) { argb(255, it * 10, 0, 0) }
        val before = px.copyOf()
        WallpaperBlur.boxBlur(px, w, h, 2, 0)
        assertArrayEquals("passes<1 须空操作", before, px)
    }

    @Test
    fun singleBrightPointSpreadsDimsAndStaysSymmetric() {
        val w = 9
        val h = 9
        val px = IntArray(w * h) { argb(255, 0, 0, 0) }
        val center = 4 * w + 4
        px[center] = argb(255, 255, 255, 255)
        WallpaperBlur.boxBlur(px, w, h, 2, 1)

        // 中心被摊薄（< 255）但仍 > 0；相邻被点亮（> 0）。
        assertTrue("中心应变暗", red(px[center]) in 1..254)
        assertTrue("右邻应被点亮", red(px[4 * w + 5]) > 0)

        // 可分离对称核 + 对称输入 → 输出关于中心对称（水平 & 垂直，整数除法对称位等价）。
        assertEquals(red(px[4 * w + 3]), red(px[4 * w + 5]))
        assertEquals(red(px[3 * w + 4]), red(px[5 * w + 4]))

        // alpha 全程 255（不透明照片不该被模糊出半透明）。
        px.forEach { assertEquals(255, alpha(it)) }
    }

    @Test
    fun channelsAreIndependent() {
        // 纯红场模糊后仍纯红（绿/蓝恒 0），证明通道不串色。
        val w = 5
        val h = 5
        val px = IntArray(w * h) { argb(255, 200, 0, 0) }
        px[2 * w + 2] = argb(255, 0, 0, 0)
        WallpaperBlur.boxBlur(px, w, h, 1, 2)
        px.forEach { c ->
            assertEquals("绿通道须恒 0", 0, (c ushr 8) and 0xFF)
            assertEquals("蓝通道须恒 0", 0, c and 0xFF)
        }
    }

    @Test
    fun slidingWindowMatchesNaiveBoxBlurBitForBit() {
        // T1-3（图纸 §7）：固定种子伪随机非均匀图（含 1×1、窄高、宽矮、常规尺寸）与独立朴素 O(W×H×R) 参考核逐位比对。
        val rng = java.util.Random(20261129L)
        val shapes = listOf(1 to 1, 3 to 17, 17 to 3, 25 to 20)
        val radii = listOf(1, 5, 16)
        val passesList = listOf(1, 3)

        for ((w, h) in shapes) {
            val base = IntArray(w * h) {
                argb(rng.nextInt(256), rng.nextInt(256), rng.nextInt(256), rng.nextInt(256))
            }
            for (radius in radii) {
                for (passes in passesList) {
                    val actual = base.copyOf()
                    val expected = base.copyOf()
                    WallpaperBlur.boxBlur(actual, w, h, radius, passes)
                    naiveBoxBlur(expected, w, h, radius, passes)
                    assertArrayEquals(
                        "w=$w h=$h r=$radius passes=$passes 滑窗结果须与朴素核逐像素全等",
                        expected,
                        actual,
                    )
                }
            }
        }
    }

    private fun naiveBoxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        val tmp = IntArray(pixels.size)
        val window = radius * 2 + 1
        repeat(passes) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var a = 0; var r = 0; var g = 0; var b = 0
                    for (k in -radius..radius) {
                        val c = pixels[y * width + (x + k).coerceIn(0, width - 1)]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                    }
                    tmp[y * width + x] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                }
            }
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var a = 0; var r = 0; var g = 0; var b = 0
                    for (k in -radius..radius) {
                        val c = tmp[(y + k).coerceIn(0, height - 1) * width + x]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                    }
                    pixels[y * width + x] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                }
            }
        }
    }
}
