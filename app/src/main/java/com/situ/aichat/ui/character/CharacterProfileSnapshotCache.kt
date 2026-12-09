package com.situ.aichat.ui.character

import android.content.ComponentCallbacks2
import com.situ.aichat.data.local.entity.CharacterEntity

/**
 * 角色资料页首帧纯数据只读快照（卷二 §3.2）：仅用于进页 Frame 0 避免白屏/空壳，
 * 绝不作为写库、备份或业务决策的真理源；Room 首次发射立即覆盖。
 *
 * 零 Bitmap，JVM 安全 [LinkedHashMap] LRU（上限 [MAX_ENTRIES] = 4），全读写同步锁保护。
 */
internal object CharacterProfileSnapshotCache {

    internal const val MAX_ENTRIES = 4

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, CharacterEntity>(MAX_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CharacterEntity>?): Boolean =
            size > MAX_ENTRIES
    }

    fun put(character: CharacterEntity) {
        synchronized(lock) {
            cache[character.uuid] = character
        }
    }

    fun peek(characterUuid: String): CharacterEntity? = synchronized(lock) {
        cache[characterUuid]
    }

    fun evict(characterUuid: String) {
        synchronized(lock) {
            cache.remove(characterUuid)
        }
    }

    fun evictAll() {
        synchronized(lock) {
            cache.clear()
        }
    }

    /** 系统内存压力收缩：UI_HIDDEN 保留，BACKGROUND/RUNNING_LOW 裁半至 2 槽，MODERATE/RUNNING_CRITICAL 全清。 */
    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int) {
        synchronized(lock) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    cache.clear()
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    val target = MAX_ENTRIES / 2
                    val iter = cache.entries.iterator()
                    while (cache.size > target && iter.hasNext()) {
                        iter.next()
                        iter.remove()
                    }
                }
            }
        }
    }

    internal fun clearForTest() = evictAll()
}
