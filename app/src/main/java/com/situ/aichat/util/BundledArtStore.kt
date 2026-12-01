package com.situ.aichat.util

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 内嵌水彩插画（`assets/`）只读降采样解码与内存缓存（24 MB `LruCache`）。
 *
 * 沿用 [ImageScaler] 两段式降采样，不引入任何第三方图片库；淘汰与 [onTrimMemory] 时**绝不调用
 * `bitmap.recycle()`**，避免 Compose 仍持有显示中位图时触发 use-after-free，交由 GC 回收。
 */
object BundledArtStore {
    private const val CACHE_BYTES = 24 * 1024 * 1024 // 24 MB

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun cacheKey(assetPath: String, maxEdgePx: Int): String = "$assetPath@$maxEdgePx"

    /** 纯内存暖读，命中即返、零 IO。 */
    fun peek(assetPath: String, maxEdgePx: Int): Bitmap? {
        if (assetPath.isEmpty() || maxEdgePx <= 0) return null
        return cache.get(cacheKey(assetPath, maxEdgePx))
    }

    /** 异步加载并降采样到 [maxEdgePx]；命中缓存直接同步返回。 */
    suspend fun load(context: Context, assetPath: String, maxEdgePx: Int): Bitmap? {
        if (assetPath.isEmpty() || maxEdgePx <= 0) return null
        cache.get(cacheKey(assetPath, maxEdgePx))?.let { return it }
        return withContext(Dispatchers.IO) {
            loadBlocking(context, assetPath, maxEdgePx)
        }
    }

    /** 同步加载并写入缓存；资产缺失或损坏时静默返回 null 不抛异常。 */
    fun loadBlocking(context: Context, assetPath: String, maxEdgePx: Int): Bitmap? {
        if (assetPath.isEmpty() || maxEdgePx <= 0) return null
        val key = cacheKey(assetPath, maxEdgePx)
        cache.get(key)?.let { return it }
        val bytes = runCatching {
            context.assets.open(assetPath).use { it.readBytes() }
        }.getOrNull() ?: return null
        val decoded = runCatching { ImageScaler.decodeSampled(bytes, maxEdgePx) }.getOrNull()
            ?: return null
        val scaled = runCatching { ImageScaler.scaleToMaxEdge(decoded, maxEdgePx) }.getOrElse {
            decoded.recycle()
            return null
        }
        if (scaled !== decoded) decoded.recycle()
        cache.put(key, scaled)
        return scaled
    }

    /** 系统内存压力时收缩缓存（evict 不 recycle）。 */
    fun onTrimMemory(level: Int) = cache.trimForMemoryLevel(level)
}
