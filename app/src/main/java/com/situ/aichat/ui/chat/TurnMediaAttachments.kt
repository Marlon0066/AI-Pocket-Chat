package com.situ.aichat.ui.chat

import android.util.LruCache
import androidx.annotation.VisibleForTesting
import com.situ.aichat.chat.image.ImageTokenEstimator
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.util.AudioStore
import com.situ.aichat.util.ContentImageStore
import com.situ.aichat.util.trimForMemoryLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 一回合的多模态附件预取与 10MB 整包安全阀（图纸 §3.4）：
 * - 当轮多图（≤9）与往轮历史图（≤2，总计 ≤9）分池选取；
 * - 附挂前检查极端长宽比护栏（短边 < 28px 或长宽比 > 20:1 跳过直挂防供应商 400）；
 * - 整包 base64 超 10MB 时阶梯降载：① 退旧语音 → ② 退历史旧图 → ③ 当轮图临时按 1024px 复压（不动原图）→ ④ 保留最新当轮图。
 */
internal object TurnMediaAttachments {

    /** 兼容既有单池常量；分池路径以 [MAX_CURRENT_TURN_IMAGES] / [MAX_HISTORY_IMAGES] 为准。 */
    const val MAX_ATTACHED_IMAGES = 3
    const val MAX_CURRENT_TURN_IMAGES = 9
    const val MAX_HISTORY_IMAGES = 2
    const val MAX_ATTACHED_AUDIO = 3
    const val MAX_TOTAL_MEDIA_BASE64_BYTES = 10 * 1024 * 1024
    const val FALLBACK_MEDIA_EDGE = ContentImageStore.FALLBACK_MEDIA_EDGE

    data class TurnMediaBundle(
        val audioAttachments: Map<String, String>,
        val imageAttachments: Map<String, String>,
    )

    /** 编码结果按 UTF-16 近似字节限额缓存（图纸 §3.3 锁定：图片 6MB / 音频 4MB）。 */
    internal const val IMAGE_ENCODE_CACHE_BYTES = 6 * 1024 * 1024
    internal const val AUDIO_ENCODE_CACHE_BYTES = 4 * 1024 * 1024

    private val imageCache = object : LruCache<String, String>(IMAGE_ENCODE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: String): Int = (value.length * 2).coerceAtLeast(1)
    }
    private val audioCache = object : LruCache<String, String>(AUDIO_ENCODE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: String): Int = (value.length * 2).coerceAtLeast(1)
    }

    /** 响应系统低内存回调，按统一档位收缩或清空图片/音频编码缓存。 */
    fun onTrimMemory(level: Int) {
        imageCache.trimForMemoryLevel(level)
        audioCache.trimForMemoryLevel(level)
    }

    @VisibleForTesting
    internal fun clearCacheForTest() {
        imageCache.evictAll()
        audioCache.evictAll()
    }

    @VisibleForTesting
    internal fun putImageCacheForTest(key: String, value: String) {
        imageCache.put(key, value)
    }

    @VisibleForTesting
    internal fun peekImageCacheForTest(key: String): String? = imageCache.get(key)

    @VisibleForTesting
    internal fun imageCacheBytesForTest(): Int = imageCache.size()

    @VisibleForTesting
    internal fun putAudioCacheForTest(key: String, value: String) {
        audioCache.put(key, value)
    }

    @VisibleForTesting
    internal fun peekAudioCacheForTest(key: String): String? = audioCache.get(key)

    @VisibleForTesting
    internal fun audioCacheBytesForTest(): Int = audioCache.size()

    private fun cacheKey(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        val mtime = runCatching { File(path).takeIf { it.exists() }?.lastModified() ?: 0L }.getOrDefault(0L)
        return if (mtime > 0L) "$path@$mtime" else null
    }

    /** 合并收集本回合语音与图片附件并执行 10MB 整包阶梯安全阀。 */
    suspend fun collectForTurn(
        history: List<MessageEntity>,
        turnUserMessageUuids: Set<String>,
        config: ApiConfigValues,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
        maxTotalBytes: Int = MAX_TOTAL_MEDIA_BASE64_BYTES,
    ): TurnMediaBundle = withContext(Dispatchers.Default) {
        val audioCandidates = if (config.audioInputEnabled) {
            selectAudioCandidates(history, inOfflineMode, currentOfflineSessionId)
        } else {
            emptyList()
        }
        val audioOldToNew = mutableListOf<Pair<String, String>>()
        val pickedAudio = mutableListOf<Pair<String, String>>()
        for (msg in audioCandidates) {
            if (pickedAudio.size >= MAX_ATTACHED_AUDIO) break
            val encoded = loadAudioBase64(msg.audioRelativePath) ?: continue
            pickedAudio += msg.messageUUID to encoded
        }
        // 反转为旧→新，方便安全阀从最旧开始退化
        audioOldToNew.addAll(pickedAudio.asReversed())

        val currentImgOldToNew = mutableListOf<Triple<String, String, String>>() // uuid, path, dataUri
        val historyImgOldToNew = mutableListOf<Pair<String, String>>() // uuid, dataUri
        if (config.visionEnabled) {
            val (currentPool, historyPool) = selectPooledImageCandidates(
                history = history,
                turnUserMessageUuids = turnUserMessageUuids,
                inOfflineMode = inOfflineMode,
                currentOfflineSessionId = currentOfflineSessionId,
            )
            val loadedCurrent = mutableListOf<Triple<String, String, String>>()
            for (msg in currentPool) {
                val path = msg.imageRelativePath ?: continue
                if (!passesAspectGuard(path)) continue
                val uri = loadImageDataUri(path) ?: continue
                loadedCurrent += Triple(msg.messageUUID, path, uri)
            }
            currentImgOldToNew.addAll(loadedCurrent.asReversed())

            val loadedHistory = mutableListOf<Pair<String, String>>()
            for (msg in historyPool) {
                val path = msg.imageRelativePath ?: continue
                if (!passesAspectGuard(path)) continue
                val uri = loadImageDataUri(path) ?: continue
                loadedHistory += msg.messageUUID to uri
            }
            historyImgOldToNew.addAll(loadedHistory.asReversed())
        }

        applyMediaBudget(
            audioOldToNew = audioOldToNew,
            historyImagesOldToNew = historyImgOldToNew,
            currentImagesOldToNew = currentImgOldToNew,
            turnUserMessageUuids = turnUserMessageUuids,
            maxTotalBytes = maxTotalBytes,
            recompressCurrentImage = { _, path ->
                ContentImageStore.loadAsDataUriClamped(path, FALLBACK_MEDIA_EDGE)
            },
        )
    }

    /** 兼容既有单呼入口（默认全归历史池取最近 3 张）。 */
    suspend fun audio(
        history: List<MessageEntity>,
        config: ApiConfigValues,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): Map<String, String> {
        if (!config.audioInputEnabled) return emptyMap()
        return withContext(Dispatchers.Default) {
            val picked = LinkedHashMap<String, String>()
            for (msg in selectAudioCandidates(history, inOfflineMode, currentOfflineSessionId)) {
                if (picked.size >= MAX_ATTACHED_AUDIO) break
                loadAudioBase64(msg.audioRelativePath)?.let { picked[msg.messageUUID] = it }
            }
            picked
        }
    }

    suspend fun images(
        history: List<MessageEntity>,
        config: ApiConfigValues,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): Map<String, String> {
        if (!config.visionEnabled) return emptyMap()
        return withContext(Dispatchers.Default) {
            val picked = LinkedHashMap<String, String>()
            for (msg in selectImageCandidates(history, inOfflineMode, currentOfflineSessionId)) {
                if (picked.size >= MAX_ATTACHED_IMAGES) break
                val path = msg.imageRelativePath ?: continue
                if (!passesAspectGuard(path)) continue
                loadImageDataUri(path)?.let { picked[msg.messageUUID] = it }
            }
            picked
        }
    }

    /**
     * 分池选图（纯函数·按从新到旧返回 `(当轮池, 历史池)`）：
     * 当轮优先最多 [MAX_CURRENT_TURN_IMAGES]（9）张；剩余名额给历史池，历史池最多 [MAX_HISTORY_IMAGES]（2）张，总计 ≤ 9。
     */
    internal fun selectPooledImageCandidates(
        history: List<MessageEntity>,
        turnUserMessageUuids: Set<String>,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): Pair<List<MessageEntity>, List<MessageEntity>> {
        val all = selectImageCandidates(history, inOfflineMode, currentOfflineSessionId)
        val current = all.filter { it.messageUUID in turnUserMessageUuids }.take(MAX_CURRENT_TURN_IMAGES)
        val remaining = (MAX_CURRENT_TURN_IMAGES - current.size).coerceAtLeast(0)
        val histLimit = minOf(MAX_HISTORY_IMAGES, remaining)
        val hist = if (histLimit > 0) {
            all.filter { it.messageUUID !in turnUserMessageUuids }.take(histLimit)
        } else {
            emptyList()
        }
        return current to hist
    }

    /**
     * 10MB 整包阶梯安全阀（可注入复压函数单测，顺序严格按图纸 §3.4 锁定）：
     * ① 从旧到新剔除历史语音（若仍超再剔当轮最旧语音）→
     * ② 从旧到新剔除历史图片 →
     * ③ 对当轮图片临时按 1024px 复压 →
     * ④ 仍超则保留最新的前 N 张当轮图。
     */
    internal suspend fun applyMediaBudget(
        audioOldToNew: List<Pair<String, String>>,
        historyImagesOldToNew: List<Pair<String, String>>,
        currentImagesOldToNew: List<Triple<String, String, String>>,
        turnUserMessageUuids: Set<String>,
        maxTotalBytes: Int = MAX_TOTAL_MEDIA_BASE64_BYTES,
        recompressCurrentImage: suspend (uuid: String, path: String) -> String?,
    ): TurnMediaBundle {
        val audio = audioOldToNew.toMutableList()
        val historyImgs = historyImagesOldToNew.toMutableList()
        val currentImgs = currentImagesOldToNew.toMutableList()

        fun totalBytes(): Int =
            audio.sumOf { it.second.length } +
                historyImgs.sumOf { it.second.length } +
                currentImgs.sumOf { it.third.length }

        // ① 先从旧到新剔除历史语音
        while (totalBytes() > maxTotalBytes) {
            val histIdx = audio.indexOfFirst { it.first !in turnUserMessageUuids }
            if (histIdx >= 0) {
                audio.removeAt(histIdx)
            } else {
                break
            }
        }
        // ② 从旧到新剔除历史图片
        while (totalBytes() > maxTotalBytes && historyImgs.isNotEmpty()) {
            historyImgs.removeAt(0)
        }
        // 若仍超且有当轮语音，优先保当轮图片，先退旧语音
        while (totalBytes() > maxTotalBytes && audio.isNotEmpty()) {
            audio.removeAt(0)
        }
        // ③ 对当轮图片临时按 1024px 复压（只取更小副本，绝不改动磁盘原图）
        if (totalBytes() > maxTotalBytes && currentImgs.isNotEmpty()) {
            for (i in currentImgs.indices) {
                val (uuid, path, originalUri) = currentImgs[i]
                val clamped = recompressCurrentImage(uuid, path)
                if (clamped != null && clamped.length < originalUri.length) {
                    currentImgs[i] = Triple(uuid, path, clamped)
                }
            }
        }
        // ④ 仍超则从最旧开始丢弃当轮图，保留最新的前 N 张
        while (totalBytes() > maxTotalBytes && currentImgs.isNotEmpty()) {
            currentImgs.removeAt(0)
        }

        val audioMap = LinkedHashMap<String, String>(audio.size).apply {
            for ((uuid, b64) in audio) put(uuid, b64)
        }
        val imageMap = LinkedHashMap<String, String>(historyImgs.size + currentImgs.size).apply {
            for ((uuid, uri) in historyImgs) put(uuid, uri)
            for ((uuid, _, uri) in currentImgs) put(uuid, uri)
        }
        return TurnMediaBundle(audioAttachments = audioMap, imageAttachments = imageMap)
    }

    internal fun selectAudioCandidates(
        history: List<MessageEntity>,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): List<MessageEntity> = history.asReversed().filter { msg ->
        msg.roleRaw == "user" &&
            msg.isVoiceMessage &&
            msg.audioRelativePath != null &&
            promptEligible(msg, inOfflineMode, currentOfflineSessionId)
    }

    internal fun selectImageCandidates(
        history: List<MessageEntity>,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): List<MessageEntity> = history.asReversed().filter { msg ->
        msg.roleRaw == "user" &&
            msg.imageRelativePath != null &&
            promptEligible(msg, inOfflineMode, currentOfflineSessionId)
    }

    internal fun turnUserMessageUuids(history: List<MessageEntity>): Set<String> =
        history.asReversed()
            .takeWhile { it.roleRaw != "assistant" }
            .filter { it.roleRaw == "user" }
            .map { it.messageUUID }
            .toSet()

    private suspend fun passesAspectGuard(path: String): Boolean {
        val dims = ContentImageStore.readDimensions(path) ?: return true
        return ImageTokenEstimator.isWithinVisionAspectGuard(dims.first, dims.second)
    }

    private suspend fun loadAudioBase64(path: String?): String? {
        val key = cacheKey(path)
        key?.let { audioCache.get(it) }?.let { return it }
        val bytes = AudioStore.load(path) ?: return null
        val encoded = PromptBuilder.encodeWavBase64(bytes)
        if (key != null) audioCache.put(key, encoded)
        return encoded
    }

    private suspend fun loadImageDataUri(path: String?): String? {
        val key = cacheKey(path)
        key?.let { imageCache.get(it) }?.let { return it }
        val uri = ContentImageStore.loadAsDataUri(path) ?: return null
        if (key != null) imageCache.put(key, uri)
        return uri
    }

    internal fun promptEligible(
        msg: MessageEntity,
        inOfflineMode: Boolean,
        currentOfflineSessionId: String?,
    ): Boolean = if (inOfflineMode) {
        !msg.isOfflineMode || (currentOfflineSessionId != null && msg.offlineSessionId == currentOfflineSessionId)
    } else {
        !msg.isOfflineMode
    }
}
