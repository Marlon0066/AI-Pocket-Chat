package com.situ.aichat.util

import android.content.ComponentCallbacks2
import android.util.LruCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-1（卷一 §3.1 / E1）：验证 [trimForMemoryLevel] 等级语义：
 * - `TRIM_MEMORY_UI_HIDDEN (20)` 切出界面保持缓存温热、不清空；
 * - `TRIM_MEMORY_BACKGROUND (40)` 与 `TRIM_MEMORY_RUNNING_LOW (10)` 减半；
 * - `TRIM_MEMORY_RUNNING_CRITICAL (15)`、`TRIM_MEMORY_MODERATE (60)`、`TRIM_MEMORY_COMPLETE (80)` 全清。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageCacheTrimTest {

    private fun filledCache(): LruCache<String, String> =
        LruCache<String, String>(4).apply {
            put("a", "1")
            put("b", "2")
            put("c", "3")
            put("d", "4")
        }

    @Test
    fun uiHidden_keepsAllEntriesIntact() {
        val cache = filledCache()
        cache.trimForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(4, cache.size())
        assertNotNull(cache.get("a"))
        assertNotNull(cache.get("d"))
    }

    @Test
    fun backgroundAndRunningLow_trimCacheToHalf() {
        val bgCache = filledCache()
        @Suppress("DEPRECATION")
        bgCache.trimForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(2, bgCache.size())
        assertNull(bgCache.get("a"))
        assertNull(bgCache.get("b"))
        assertNotNull(bgCache.get("c"))
        assertNotNull(bgCache.get("d"))

        val lowCache = filledCache()
        @Suppress("DEPRECATION")
        lowCache.trimForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(2, lowCache.size())
    }

    @Test
    @Suppress("DEPRECATION")
    fun runningCriticalModerateAndComplete_evictAll() {
        listOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        ).forEach { level ->
            val cache = filledCache()
            cache.trimForMemoryLevel(level)
            assertEquals("level=$level 须清空缓存", 0, cache.size())
        }
    }
}
