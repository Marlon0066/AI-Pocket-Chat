package com.situ.aichat.ui.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.util.ImageScaler
import com.situ.aichat.util.trimForMemoryLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 宠物 3D 离屏证件照本地缓存（`filesDir/pet_snapshots/`）与 12MB 进程内 [LruCache]。
 * 文件名纯 ASCII（`${safeUuid}_${kind}_${appearanceHash}.png`），原子写盘、校验合法 PNG 尺寸并清理旧哈希。
 */
object PetSnapshotStore {

    enum class SnapshotKind(val raw: String) {
        PORTRAIT("portrait"),
        FULL("full"),
    }

    private const val DIR_NAME = "pet_snapshots"
    private const val CACHE_BYTES = 12 * 1024 * 1024
    internal const val MAX_BASE64_CHARS = 2 * 1024 * 1024
    private const val MIN_DIM_PX = 64
    private const val MAX_DIM_PX = 1024
    private const val DATA_URL_PREFIX = "data:image/png;base64,"
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = (value.width * value.height * 4).coerceAtLeast(1)
    }

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun onTrimMemory(level: Int) = cache.trimForMemoryLevel(level)

    /**
     * 删除某只宠物的全部 3D 证件照磁盘文件（含 `.png` 与孤儿 `.tmp`）与内存缓存（角色删档前调用，
     * 必须在 FK CASCADE 抹掉 `character_pet` 行之前取得 `petUuid`）。
     */
    fun deleteForPet(context: Context, petUuid: String) {
        if (petUuid.isBlank()) return
        val prefix = "${safeUuid(petUuid)}_"
        var removed = false
        val dir = snapshotDir(context)
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith(prefix)) {
                if (file.delete()) removed = true
            }
        }
        cache.snapshot()?.keys?.forEach { key ->
            if (key.startsWith(prefix) && cache.remove(key) != null) {
                removed = true
            }
        }
        if (removed) _revision.update { it + 1 }
    }

    internal fun safeUuid(petUuid: String): String =
        petUuid.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "pet" }

    internal fun isValidHash(hash: String): Boolean =
        hash.isNotEmpty() && hash.length <= 32 && hash.all { it in '0'..'9' || it in 'a'..'f' }

    internal fun snapshotDir(context: Context): File = File(context.filesDir, DIR_NAME)

    internal fun fileFor(context: Context, petUuid: String, kind: SnapshotKind, appearanceHash: String): File =
        File(snapshotDir(context), "${cacheKey(safeUuid(petUuid), kind, appearanceHash)}.png")

    private fun cacheKey(safeUuid: String, kind: SnapshotKind, appearanceHash: String): String =
        "${safeUuid}_${kind.raw}_${appearanceHash}"

    fun hasSnapshot(context: Context, petUuid: String, appearanceHash: String): Boolean {
        if (petUuid.isBlank() || !isValidHash(appearanceHash)) return false
        val portrait = fileFor(context, petUuid, SnapshotKind.PORTRAIT, appearanceHash)
        val full = fileFor(context, petUuid, SnapshotKind.FULL, appearanceHash)
        return portrait.isFile && portrait.length() > 0L && full.isFile && full.length() > 0L
    }

    internal fun peekPortrait(petUuid: String, appearanceHash: String): ImageBitmap? {
        if (petUuid.isBlank() || !isValidHash(appearanceHash)) return null
        return cache.get(cacheKey(safeUuid(petUuid), SnapshotKind.PORTRAIT, appearanceHash))
    }

    suspend fun loadPortrait(context: Context, pet: CharacterPetEntity): ImageBitmap? =
        loadImage(context, pet.uuid, SnapshotKind.PORTRAIT, PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet)))

    suspend fun loadPortrait(context: Context, petUuid: String, appearanceHash: String): ImageBitmap? =
        loadImage(context, petUuid, SnapshotKind.PORTRAIT, appearanceHash)

    suspend fun loadFull(context: Context, pet: CharacterPetEntity): ImageBitmap? =
        loadImage(context, pet.uuid, SnapshotKind.FULL, PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet)))

    private suspend fun loadImage(
        context: Context,
        petUuid: String,
        kind: SnapshotKind,
        appearanceHash: String,
    ): ImageBitmap? {
        if (petUuid.isBlank() || !isValidHash(appearanceHash)) return null
        val key = cacheKey(safeUuid(petUuid), kind, appearanceHash)
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = fileFor(context, petUuid, kind, appearanceHash)
            if (!file.isFile || file.length() <= 0L) return@withContext null
            val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return@withContext null
            bmp.asImageBitmap().also { cache.put(key, it) }
        }
    }

    /**
     * 供 `PetGlanceWidget.provideGlance` 同步读取 3D 证件照；缺失或异常静默返回 null。
     * [maxEdgePx] `<= 0` 原样解码；`> 0` 时流式两遍采样并缩放至长边不超过上限（绝不放大、防 Android 17 小组件位图超限）。
     */
    fun loadPortraitBitmapSync(
        context: Context,
        petUuid: String,
        appearanceHash: String,
        maxEdgePx: Int = 0,
    ): Bitmap? {
        if (petUuid.isBlank() || !isValidHash(appearanceHash)) return null
        val file = fileFor(context, petUuid, SnapshotKind.PORTRAIT, appearanceHash)
        if (!file.isFile || file.length() <= 0L) return null
        if (maxEdgePx <= 0) {
            return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        return runCatching {
            val sampled = ImageScaler.decodeSampled({ file.inputStream() }, maxEdgePx) ?: return null
            val scaled = ImageScaler.scaleToMaxEdge(sampled.bitmap, maxEdgePx)
            if (scaled !== sampled.bitmap) sampled.bitmap.recycle()
            scaled
        }.getOrNull()
    }

    suspend fun saveSnapshots(
        context: Context,
        petUuid: String,
        appearanceHash: String,
        portraitBase64: String,
        fullBase64: String,
    ): Boolean = withContext(Dispatchers.IO) {
        if (petUuid.isBlank() || !isValidHash(appearanceHash)) return@withContext false
        if (portraitBase64.isBlank() || fullBase64.isBlank()) return@withContext false
        if (portraitBase64.length > MAX_BASE64_CHARS || fullBase64.length > MAX_BASE64_CHARS) return@withContext false

        val portraitBytes = decodeValidatedPng(portraitBase64) ?: return@withContext false
        val fullBytes = decodeValidatedPng(fullBase64) ?: return@withContext false

        val dir = snapshotDir(context)
        if (!dir.exists() && !dir.mkdirs()) return@withContext false

        val cleanedUuid = safeUuid(petUuid)
        val portraitTarget = File(dir, "${cacheKey(cleanedUuid, SnapshotKind.PORTRAIT, appearanceHash)}.png")
        val fullTarget = File(dir, "${cacheKey(cleanedUuid, SnapshotKind.FULL, appearanceHash)}.png")

        if (!writeAtomic(dir, portraitTarget, portraitBytes)) return@withContext false
        if (!writeAtomic(dir, fullTarget, fullBytes)) {
            portraitTarget.delete()
            return@withContext false
        }

        runCatching { BitmapFactory.decodeByteArray(portraitBytes, 0, portraitBytes.size) }
            .getOrNull()
            ?.let { cache.put(cacheKey(cleanedUuid, SnapshotKind.PORTRAIT, appearanceHash), it.asImageBitmap()) }

        cleanupStaleSnapshots(dir, cleanedUuid, appearanceHash)
        _revision.update { it + 1 }
        true
    }

    private fun decodeValidatedPng(base64Input: String): ByteArray? {
        val stripped = base64Input.trim().removePrefix(DATA_URL_PREFIX)
        if (stripped.isEmpty()) return null
        val bytes = runCatching { Base64.decode(stripped, Base64.DEFAULT) }.getOrNull() ?: return null
        if (bytes.size < PNG_MAGIC.size) return null
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return null
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth !in MIN_DIM_PX..MAX_DIM_PX || opts.outHeight !in MIN_DIM_PX..MAX_DIM_PX) return null
        if (opts.outMimeType != null && opts.outMimeType != "image/png") return null
        return bytes
    }

    private fun writeAtomic(dir: File, target: File, bytes: ByteArray): Boolean {
        val tmp = File(dir, "${target.name}.${System.nanoTime()}.tmp")
        return try {
            FileOutputStream(tmp).use { it.write(bytes); it.flush() }
            if (tmp.renameTo(target)) true else { tmp.delete(); false }
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    private fun cleanupStaleSnapshots(dir: File, cleanedUuid: String, activeHash: String) {
        val prefix = "${cleanedUuid}_"
        val activeSuffix = "_${activeHash}.png"
        dir.listFiles()?.forEach { file ->
            if (file.isFile && !file.name.endsWith(".tmp") &&
                file.name.startsWith(prefix) && !file.name.endsWith(activeSuffix)
            ) {
                file.delete()
            }
        }
    }
}
