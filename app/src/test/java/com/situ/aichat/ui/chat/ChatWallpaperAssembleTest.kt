package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Color as AColor
import com.situ.aichat.util.WallpaperStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T2-1（琉璃 2.0 卷四 §3.8 / §7）：[assembleChatWallpaper] 的中段 68% 条带亮度。100×100 位图：上 16 行、下 16 行一色，
 * 中 68 行另一色——中段亮度只看中间那 68 行，顶 / 底两条互不串。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ChatWallpaperAssembleTest {

    private fun banded(edge: Int, middle: Int): Bitmap {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) {
            val c = if (y < 16 || y >= 84) edge else middle
            bmp.setPixels(IntArray(100) { c }, 0, 100, 0, y, 100, 1)
        }
        return bmp
    }

    @Test fun midLuma_readsOnlyTheMiddleBand_blackMiddle() {
        val w = assembleChatWallpaper(banded(AColor.WHITE, AColor.BLACK), Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        assertTrue("中段应 < 0.02，实得 ${w.midLuma}", w.midLuma < 0.02f)
        assertTrue("顶条应 > 0.98，实得 ${w.topLuma}", w.topLuma > 0.98f)
        assertTrue("底条应 > 0.98，实得 ${w.bottomLuma}", w.bottomLuma > 0.98f)
    }

    @Test fun midLuma_readsOnlyTheMiddleBand_whiteMiddle() {
        val w = assembleChatWallpaper(banded(AColor.BLACK, AColor.WHITE), Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        assertTrue("中段应 > 0.98，实得 ${w.midLuma}", w.midLuma > 0.98f)
        assertTrue("顶条应 < 0.02，实得 ${w.topLuma}", w.topLuma < 0.02f)
    }

    @Test fun needFrostedFalse_producesNullFrostedWithIdenticalLuminance() {
        val sharp = banded(AColor.WHITE, AColor.BLACK)
        val frosted = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val withFrosted = getOrAssembleChatWallpaper("test-wp-frosted-true", sharp, frosted, needFrosted = true)
        val withoutFrosted = getOrAssembleChatWallpaper("test-wp-frosted-false", sharp, frosted, needFrosted = false)

        assertNotNull("needFrosted=true 须携带 frosted", withFrosted.frosted)
        assertNull("needFrosted=false 须不产出 frosted", withoutFrosted.frosted)
        assertEquals(withFrosted.topLuma, withoutFrosted.topLuma, 1e-6f)
        assertEquals(withFrosted.midLuma, withoutFrosted.midLuma, 1e-6f)
        assertEquals(withFrosted.bottomLuma, withoutFrosted.bottomLuma, 1e-6f)
        assertEquals(withFrosted.topDark, withoutFrosted.topDark)
        assertEquals(withFrosted.bottomDark, withoutFrosted.bottomDark)
    }

    @Test fun cacheHitsSameBitmapReferenceAndInvalidatesOnBitmapSwap() {
        val path = "test-wp-cache-ref"
        val sharpA = banded(AColor.WHITE, AColor.BLACK)
        val frostedA = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val first = getOrAssembleChatWallpaper(path, sharpA, frostedA, needFrosted = true)
        val second = getOrAssembleChatWallpaper(path, sharpA, frostedA, needFrosted = true)
        assertSame("同 Bitmap 引用命中缓存须返回同实例", first, second)

        val sharpB = banded(AColor.BLACK, AColor.WHITE)
        val afterSwap = getOrAssembleChatWallpaper(path, sharpB, frostedA, needFrosted = true)
        assertNotSame("更换新 Bitmap 引用后须失效重建", first, afterSwap)
        assertTrue("重建后应反映新图顶条亮度", afterSwap.topLuma < 0.02f)
    }

    @Test fun wallpaperStoreDeleteAndTrimMemory_evictAssembledCache() {
        val path = "/tmp/nonexistent-test-wp-evict.jpg"
        val sharp = banded(AColor.WHITE, AColor.BLACK)
        val frosted = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)

        val beforeDelete = getOrAssembleChatWallpaper(path, sharp, frosted, needFrosted = true)
        WallpaperStore.delete(path)
        val afterDelete = getOrAssembleChatWallpaper(path, sharp, frosted, needFrosted = true)
        assertNotSame("WallpaperStore.delete 后组装缓存须立即失效，不继续强引用旧位图", beforeDelete, afterDelete)

        @Suppress("DEPRECATION")
        WallpaperStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        val afterUiHidden = getOrAssembleChatWallpaper(path, sharp, frosted, needFrosted = true)
        assertSame("UI_HIDDEN(20) 切后台不清空壁纸组装缓存", afterDelete, afterUiHidden)

        @Suppress("DEPRECATION")
        WallpaperStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        val afterTrim = getOrAssembleChatWallpaper(path, sharp, frosted, needFrosted = true)
        assertNotSame("WallpaperStore.onTrimMemory(MODERATE) 后组装缓存须随系统内存压力清空", afterDelete, afterTrim)
    }
}
