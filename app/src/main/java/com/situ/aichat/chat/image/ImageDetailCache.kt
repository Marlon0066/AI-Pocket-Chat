package com.situ.aichat.chat.image

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 聊天图片双层识图的【细节】内存 LRU 缓存（零 Room 迁移方案）。
 *
 * 按 `messageUUID` 索引，保存最近 [IMAGE_DETAIL_CACHE_MAX]（30）张图片的详尽客观描述、
 * 落盘宽高与加载失败态：
 * - 多模态聊天模型 A 发图后后台异步把【细节】写入此处；用户热切换至纯文本模型 B 时可直接零等待承接；
 * - 纯文本借眼模式由 `TurnVisionBridge` 在回合前同步补看后写入；
 * - 删除消息 / 清理会话 / 覆盖导入旧角色时同步调用 [evict] / [evictAll]，守「彻底遗忘」红线。
 */
@Singleton
class ImageDetailCache @Inject constructor() {

    data class ImageDetailEntry(
        val detail: String,
        val failed: Boolean = false,
        val width: Int = 0,
        val height: Int = 0,
        val updatedAt: Long = System.currentTimeMillis(),
    )

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, ImageDetailEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ImageDetailEntry>?,
        ): Boolean = size > IMAGE_DETAIL_CACHE_MAX
    }

    fun putSuccess(
        uuid: String,
        detail: String,
        width: Int = 0,
        height: Int = 0,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        if (uuid.isBlank() || detail.isBlank()) return
        synchronized(lock) {
            cache[uuid] = ImageDetailEntry(
                detail = detail.trim(),
                failed = false,
                width = width,
                height = height,
                updatedAt = updatedAt,
            )
        }
    }

    fun putFailed(uuid: String, updatedAt: Long = System.currentTimeMillis()) {
        if (uuid.isBlank()) return
        synchronized(lock) {
            cache[uuid] = ImageDetailEntry(
                detail = "",
                failed = true,
                updatedAt = updatedAt,
            )
        }
    }

    fun get(uuid: String): ImageDetailEntry? {
        if (uuid.isBlank()) return null
        return synchronized(lock) { cache[uuid] }
    }

    fun evict(uuid: String) {
        if (uuid.isBlank()) return
        synchronized(lock) { cache.remove(uuid) }
    }

    fun evictAll(uuids: Collection<String>) {
        if (uuids.isEmpty()) return
        synchronized(lock) {
            for (uuid in uuids) cache.remove(uuid)
        }
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }

    companion object {
        /** 锁定容量：内存最多保留最近 30 张图片细节。 */
        const val IMAGE_DETAIL_CACHE_MAX = 30
    }
}
