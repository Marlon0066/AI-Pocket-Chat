package com.situ.aichat.ui.character

import android.content.ComponentCallbacks2
import com.situ.aichat.data.local.entity.CharacterEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-5（卷二 §3.2 / E6）：验证 [CharacterProfileSnapshotCache] 的 4 槽 LRU 驱逐、单条/全量失效与三档内存收缩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CharacterProfileSnapshotCacheTest {

    @Before
    fun setUp() = CharacterProfileSnapshotCache.clearForTest()

    @After
    fun tearDown() = CharacterProfileSnapshotCache.clearForTest()

    private fun makeChar(uuid: String, name: String = "角色-$uuid") =
        CharacterEntity(uuid = uuid, name = name, creationDate = 100L)

    @Test
    fun lruCapIsFourAndEvictsLeastRecentlyUsed() {
        assertEquals(4, CharacterProfileSnapshotCache.MAX_ENTRIES)
        for (i in 1..4) {
            CharacterProfileSnapshotCache.put(makeChar("c-$i"))
        }
        // 访问 c-1 使其成为最近使用，最旧变为 c-2
        assertEquals("角色-c-1", CharacterProfileSnapshotCache.peek("c-1")?.name)

        CharacterProfileSnapshotCache.put(makeChar("c-5"))
        assertNull("超过 4 槽后最久未用的 c-2 须被驱逐", CharacterProfileSnapshotCache.peek("c-2"))
        assertNotNull(CharacterProfileSnapshotCache.peek("c-1"))
        assertNotNull(CharacterProfileSnapshotCache.peek("c-3"))
        assertNotNull(CharacterProfileSnapshotCache.peek("c-4"))
        assertNotNull(CharacterProfileSnapshotCache.peek("c-5"))
    }

    @Test
    fun evictSingleAndEvictAllRemoveExpectedEntries() {
        CharacterProfileSnapshotCache.put(makeChar("c-1", "旧名"))
        CharacterProfileSnapshotCache.put(makeChar("c-2", "另一位"))

        CharacterProfileSnapshotCache.evict("c-1")
        assertNull(CharacterProfileSnapshotCache.peek("c-1"))
        assertNotNull(CharacterProfileSnapshotCache.peek("c-2"))

        CharacterProfileSnapshotCache.evictAll()
        assertNull(CharacterProfileSnapshotCache.peek("c-2"))
    }

    @Test
    @Suppress("DEPRECATION")
    fun onTrimMemoryFollowsThreeTiers() {
        for (i in 1..4) {
            CharacterProfileSnapshotCache.put(makeChar("c-$i"))
        }

        // 1) UI_HIDDEN：保留全部 4 槽
        CharacterProfileSnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        for (i in 1..4) {
            assertNotNull("UI_HIDDEN 应保留 c-$i", CharacterProfileSnapshotCache.peek("c-$i"))
        }

        // 2) BACKGROUND：裁半保留最近 2 槽
        CharacterProfileSnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        val remainingAfterBg = (1..4).count { CharacterProfileSnapshotCache.peek("c-$it") != null }
        assertEquals("BACKGROUND 应裁半至 2 槽", 2, remainingAfterBg)

        // 3) MODERATE / RUNNING_CRITICAL：全清
        CharacterProfileSnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
        for (i in 1..4) {
            assertNull("MODERATE 应全清 c-$i", CharacterProfileSnapshotCache.peek("c-$i"))
        }

        CharacterProfileSnapshotCache.put(makeChar("c-9"))
        CharacterProfileSnapshotCache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertNull(CharacterProfileSnapshotCache.peek("c-9"))
    }
}
