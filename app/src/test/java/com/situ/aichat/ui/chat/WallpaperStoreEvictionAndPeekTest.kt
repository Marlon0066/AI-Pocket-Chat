package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Color as AColor
import com.situ.aichat.util.WallpaperBlur
import com.situ.aichat.util.WallpaperStore
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T1-2（卷一 §3.1 / E2）：
 * 1. `WallpaperStore.SHARP_CACHE_BYTES == 48MB`、`WALLPAPER_ASSEMBLED_CACHE_SIZE == 4`；
 * 2. `sharpCache` 因容量逐出旧壁纸时，联动清理 `assembledWallpaperCache`，零孤儿强引用；
 * 3. `peekChatWallpaper` 在仅 `sharpCache` 命中而未组装时返回 `null` 且绝不触发主线程亮度扫描。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WallpaperStoreEvictionAndPeekTest {

    @Before
    @Suppress("DEPRECATION")
    fun setUp() {
        WallpaperStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    }

    @After
    @Suppress("DEPRECATION")
    fun tearDown() {
        unmockkObject(WallpaperBlur)
        WallpaperStore.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    }

    @Test
    fun lockedCacheConstants_matchBlueprint() {
        assertEquals(48 * 1024 * 1024, WallpaperStore.SHARP_CACHE_BYTES)
        assertEquals(4, WALLPAPER_ASSEMBLED_CACHE_SIZE)
    }

    @Test
    fun sharpCacheEviction_synchronouslyEvictsAssembledEntry() {
        // 每张 2048×2048 ARGB_8888 = 16MB；48MB 最多容 3 张，放入第 4 张必将第 1 张从 sharpCache 逐出。
        val bmp1 = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        val bmp2 = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        val bmp3 = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        val bmp4 = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)

        WallpaperStore.putSharpForTest("wp-evict-1", bmp1)
        getOrAssembleChatWallpaper("wp-evict-1", bmp1, frosted = null, needFrosted = false)
        assertTrue(hasAssembledWallpaperCachedForTest("wp-evict-1"))

        WallpaperStore.putSharpForTest("wp-evict-2", bmp2)
        WallpaperStore.putSharpForTest("wp-evict-3", bmp3)
        // 3 张共 48MB（不调用 peekSharp("wp-evict-1")，保持 wp-evict-1 位于 LRU 最旧端）
        assertTrue(hasAssembledWallpaperCachedForTest("wp-evict-1"))

        // 第 4 张挤出最旧的 wp-evict-1 → assembledWallpaperCache 须同步逐出，不留孤儿强引用
        WallpaperStore.putSharpForTest("wp-evict-4", bmp4)
        assertNull("第 4 张 16MB 放入后第 1 张须从 sharpCache 逐出", WallpaperStore.peekSharp("wp-evict-1"))
        assertFalse("sharpCache 逐出必须联动移除 assembledWallpaperCache", hasAssembledWallpaperCachedForTest("wp-evict-1"))
    }

    @Test
    fun peekChatWallpaper_neverRunsLuminanceOnMiss_andHitsO1WhenAssembled() {
        val path = "wp-peek-no-main-luma"
        val sharp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(AColor.WHITE) }
        WallpaperStore.putSharpForTest(path, sharp)

        mockkObject(WallpaperBlur)
        assertNull("未组装时 peekChatWallpaper 必须返回 null", peekChatWallpaper(path, needFrosted = false))
        verify(exactly = 0) { WallpaperBlur.averageLuminance(any(), any(), any()) }
        unmockkObject(WallpaperBlur)

        // 组装入缓存后再 peek：O(1) 返回同实例且不再算亮度
        val built = getOrAssembleChatWallpaper(path, sharp, frosted = null, needFrosted = false)
        mockkObject(WallpaperBlur)
        val hit = peekChatWallpaper(path, needFrosted = false)
        assertSame(built, hit)
        verify(exactly = 0) { WallpaperBlur.averageLuminance(any(), any(), any()) }
    }
}
