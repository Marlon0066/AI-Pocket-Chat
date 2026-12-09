package com.situ.aichat.ui.chat

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.situ.aichat.util.WallpaperBlur
import com.situ.aichat.util.WallpaperStore
import com.situ.aichat.util.trimForMemoryLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val WALLPAPER_DARK_THRESHOLD = 0.55f
internal const val WALLPAPER_ASSEMBLED_CACHE_SIZE = 4

/**
 * 聊天壁纸内存态（chunk3·契约 §3/§4）：清晰图(全屏背景) + 磨砂图(暖陶毛玻璃栏复用；琉璃不需磨砂时为 null) +
 * 顶/底/中段条带亮度（玻璃栏「亮度自适应」按背后那块壁纸选深/浅染色与字色）。
 * 仅在 chatWallpaperPath 非空时构造；为空则整族不渲染、聊天逐像素保持现状（§3.4）。
 */
internal data class ChatWallpaper(
    val sharp: ImageBitmap,
    val frosted: ImageBitmap?,
    val topDark: Boolean,
    val bottomDark: Boolean,
    /** 琉璃卷三：顶 / 底条带的 Rec.601 平均亮度原值；暖陶只读上面两个布尔。 */
    val topLuma: Float,
    val bottomLuma: Float,
    /** 卷四：中段 68% 条带（顶 / 底 16% 之间）的 Rec.601 平均亮度；泡下时间戳按它选色。 */
    val midLuma: Float,
)

private data class CachedChatWallpaper(
    val sharpRef: Bitmap,
    val frostedRef: Bitmap?,
    val wallpaper: ChatWallpaper,
)

private val assembledWallpaperCache = LruCache<String, CachedChatWallpaper>(WALLPAPER_ASSEMBLED_CACHE_SIZE).also { cache ->
    WallpaperStore.registerCacheLifecycle(
        onDelete = { path -> cache.remove(path) },
        onTrimMemory = { level -> cache.trimForMemoryLevel(level) },
        onEvict = { path -> cache.remove(path) },
    )
}

internal fun hasAssembledWallpaperCachedForTest(path: String): Boolean =
    assembledWallpaperCache.get(path) != null

internal fun getOrAssembleChatWallpaper(
    path: String,
    sharp: Bitmap,
    frosted: Bitmap?,
    needFrosted: Boolean,
): ChatWallpaper {
    val cached = assembledWallpaperCache.get(path)
    if (cached != null &&
        cached.sharpRef === sharp &&
        (!needFrosted || (cached.frostedRef === frosted && cached.wallpaper.frosted != null))
    ) {
        return cached.wallpaper
    }
    val effectiveFrosted = if (needFrosted) frosted else null
    val built = assembleChatWallpaper(sharp, effectiveFrosted)
    assembledWallpaperCache.put(path, CachedChatWallpaper(sharp, effectiveFrosted, built))
    return built
}

internal suspend fun loadChatWallpaper(
    path: String,
    needFrosted: Boolean = true,
): ChatWallpaper? = withContext(Dispatchers.IO) {
    val sharp = WallpaperStore.load(path) ?: return@withContext null
    val frosted = if (needFrosted) WallpaperStore.loadFrosted(path) ?: return@withContext null else null
    getOrAssembleChatWallpaper(path, sharp, frosted, needFrosted)
}

/**
 * 同步取暖缓存壁纸（卷一 §3.1）：先校验 [WallpaperStore] 引用仍在缓存，再仅读 [assembledWallpaperCache]
 * 已组装好的条目（O(1) 返回同实例）；未组装时直接返回 null，绝不在主线程调用 [assembleChatWallpaper]
 * 扫描条带亮度，由调用侧异步走 [loadChatWallpaper] 在 IO 线程组装并回填。
 */
internal fun peekChatWallpaper(
    path: String?,
    needFrosted: Boolean = true,
): ChatWallpaper? {
    if (path.isNullOrEmpty()) return null
    val sharp = WallpaperStore.peekSharp(path) ?: return null
    val frosted = if (needFrosted) WallpaperStore.peekFrosted(path) ?: return null else null
    val cached = assembledWallpaperCache.get(path) ?: return null
    return if (
        cached.sharpRef === sharp &&
        (!needFrosted || (cached.frostedRef === frosted && cached.wallpaper.frosted != null))
    ) {
        cached.wallpaper
    } else {
        null
    }
}

/** 由清晰+可选磨砂位图组装 [ChatWallpaper]（零拷贝条带亮度）——[loadChatWallpaper] 与 [peekChatWallpaper] 共用。 */
internal fun assembleChatWallpaper(sharp: Bitmap, frosted: Bitmap? = null): ChatWallpaper {
    val stripH = (sharp.height * 0.16f).toInt().coerceAtLeast(1)
    val topLuma = WallpaperBlur.averageLuminance(sharp, startY = 0, endY = stripH)
    val midEnd = (sharp.height - stripH).coerceAtLeast(stripH + 1).coerceAtMost(sharp.height)
    val midLuma = WallpaperBlur.averageLuminance(sharp, startY = stripH, endY = midEnd)
    val bottomLuma = WallpaperBlur.averageLuminance(sharp, startY = sharp.height - stripH, endY = sharp.height)
    val topDark = topLuma < WALLPAPER_DARK_THRESHOLD
    val bottomDark = bottomLuma < WALLPAPER_DARK_THRESHOLD
    return ChatWallpaper(
        sharp = sharp.asImageBitmap(),
        frosted = frosted?.asImageBitmap(),
        topDark = topDark,
        bottomDark = bottomDark,
        topLuma = topLuma,
        bottomLuma = bottomLuma,
        midLuma = midLuma,
    )
}
