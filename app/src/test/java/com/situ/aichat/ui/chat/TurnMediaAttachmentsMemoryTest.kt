package com.situ.aichat.ui.chat

import android.content.ComponentCallbacks2
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-6（卷二 §3.3 / E10）：验证 [TurnMediaAttachments] 字节预算 LRU（图片 6MB / 音频 4MB）
 * 与系统 `onTrimMemory` 三档收缩策略。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TurnMediaAttachmentsMemoryTest {

    @Before
    fun setUp() = TurnMediaAttachments.clearCacheForTest()

    @After
    fun tearDown() = TurnMediaAttachments.clearCacheForTest()

    @Test
    fun imageCache_enforcesSixMegabyteBudget_byEvictingOldest() {
        assertEquals(6 * 1024 * 1024, TurnMediaAttachments.IMAGE_ENCODE_CACHE_BYTES)
        // 每条 1_250_000 字符 ≈ 2.5MB（UTF-16 2 字节/char），2 条 = 5MB <= 6MB，第 3 条挤掉最早一条。
        val chunk = "A".repeat(1_250_000)
        TurnMediaAttachments.putImageCacheForTest("img-1", chunk)
        TurnMediaAttachments.putImageCacheForTest("img-2", chunk)
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-1"))
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-2"))

        TurnMediaAttachments.putImageCacheForTest("img-3", chunk)
        assertNull("第 3 张超 6MB 预算时应淘汰最久未用的 img-1", TurnMediaAttachments.peekImageCacheForTest("img-1"))
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-2"))
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-3"))
        assertTrue(TurnMediaAttachments.imageCacheBytesForTest() <= TurnMediaAttachments.IMAGE_ENCODE_CACHE_BYTES)
    }

    @Test
    fun audioCache_enforcesFourMegabyteBudget_byEvictingOldest() {
        assertEquals(4 * 1024 * 1024, TurnMediaAttachments.AUDIO_ENCODE_CACHE_BYTES)
        // 每条 750_000 字符 ≈ 1.5MB，2 条 = 3MB <= 4MB，第 3 条挤掉最早一条。
        val chunk = "B".repeat(750_000)
        TurnMediaAttachments.putAudioCacheForTest("aud-1", chunk)
        TurnMediaAttachments.putAudioCacheForTest("aud-2", chunk)
        TurnMediaAttachments.putAudioCacheForTest("aud-3", chunk)

        assertNull("第 3 段超 4MB 预算时应淘汰最久未用的 aud-1", TurnMediaAttachments.peekAudioCacheForTest("aud-1"))
        assertNotNull(TurnMediaAttachments.peekAudioCacheForTest("aud-2"))
        assertNotNull(TurnMediaAttachments.peekAudioCacheForTest("aud-3"))
        assertTrue(TurnMediaAttachments.audioCacheBytesForTest() <= TurnMediaAttachments.AUDIO_ENCODE_CACHE_BYTES)
    }

    @Test
    @Suppress("DEPRECATION")
    fun onTrimMemory_respectsUiHidden_backgroundHalf_andModerateClear() {
        val imgChunk = "I".repeat(1_200_000) // ~2.4MB
        val audChunk = "A".repeat(700_000)   // ~1.4MB
        TurnMediaAttachments.putImageCacheForTest("img-old", imgChunk)
        TurnMediaAttachments.putImageCacheForTest("img-new", imgChunk)
        TurnMediaAttachments.putAudioCacheForTest("aud-old", audChunk)
        TurnMediaAttachments.putAudioCacheForTest("aud-new", audChunk)

        TurnMediaAttachments.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-old"))
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-new"))
        assertNotNull(TurnMediaAttachments.peekAudioCacheForTest("aud-old"))
        assertNotNull(TurnMediaAttachments.peekAudioCacheForTest("aud-new"))

        TurnMediaAttachments.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertNull("BACKGROUND 档应将图片缓存裁半（≤3MB）并驱逐旧项", TurnMediaAttachments.peekImageCacheForTest("img-old"))
        assertNotNull(TurnMediaAttachments.peekImageCacheForTest("img-new"))
        assertNull("BACKGROUND 档应将音频缓存裁半（≤2MB）并驱逐旧项", TurnMediaAttachments.peekAudioCacheForTest("aud-old"))
        assertNotNull(TurnMediaAttachments.peekAudioCacheForTest("aud-new"))

        TurnMediaAttachments.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        assertNull(TurnMediaAttachments.peekImageCacheForTest("img-new"))
        assertNull(TurnMediaAttachments.peekAudioCacheForTest("aud-new"))
        assertEquals(0, TurnMediaAttachments.imageCacheBytesForTest())
        assertEquals(0, TurnMediaAttachments.audioCacheBytesForTest())
    }
}
