package com.situ.aichat.ui.chat

import android.util.Log
import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.chat.image.ImageDualSummaryParser
import com.situ.aichat.chat.image.ImageMemorySummaryService
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.diagnostics.LogTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 纯文本聊天模型「借眼」与 A↔B 热切换协作者（图纸 §3.3）。
 *
 * - 当 `chatConfigHasVision == true`（`NATIVE_VISION`）：直接零延迟返回空结果（不等待识图、不重复注入【细节】）；
 * - 当 `chatConfigHasVision == false`（`BRIDGE_VISION` 或 `NONE`）：
 *   1. 若 `IMAGE_UNDERSTANDING` 解析配置具备视觉，且本轮 `turnUserMessageUuids` 存在尚无【细节】的图片消息，
 *      最多 [BRIDGE_MAX_CONCURRENCY]（3）路并发、总超时 [BRIDGE_VISION_TIMEOUT_MS]（12s）带本轮用户配文焦点同步补看；
 *   2. 超时或失败的图片在 [ImageDetailCache] 记为 `failed = true`，绝不阻塞死锁也不让纯文本模型瞎编；
 *   3. 收集窗口内最近 [MAX_BRIDGE_DETAIL_IMAGES]（3）张图片（及本轮所有图片）的【细节】或失败态，
 *      实现多模态 A → 纯文本 B 热切换零等待承接。
 */
@Singleton
class TurnVisionBridge @Inject constructor(
    private val apiConfigRepo: ApiConfigRepository,
    private val imageMemorySummaryService: ImageMemorySummaryService,
    private val imageDetailCache: ImageDetailCache,
) {

    data class VisionBridgeResult(
        val imageDetails: Map<String, String> = emptyMap(),
        val failedImageUuids: Set<String> = emptySet(),
        val pureTextVisionBridge: Boolean = false,
    )

    suspend fun prepareForTurn(
        history: List<MessageEntity>,
        turnUserMessageUuids: Set<String>,
        chatConfigHasVision: Boolean,
        conversationUuid: String,
        characterUuid: String,
        characterName: String,
        inOfflineMode: Boolean = false,
        currentOfflineSessionId: String? = null,
        onSummaryReady: (suspend (String) -> Unit)? = null,
    ): VisionBridgeResult {
        if (chatConfigHasVision) return VisionBridgeResult()

        val imageHistory = history.filter {
            it.roleRaw == "user" &&
                ImageDualSummaryParser.isImageMessageRow(it) &&
                TurnMediaAttachments.promptEligible(it, inOfflineMode, currentOfflineSessionId)
        }
        if (imageHistory.isEmpty()) return VisionBridgeResult()

        val currentTurnImages = imageHistory.filter {
            it.messageUUID in turnUserMessageUuids && it.imageRelativePath != null
        }

        val bridgeVisionAvailable =
            apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING)?.visionEnabled == true

        if (bridgeVisionAvailable && currentTurnImages.isNotEmpty()) {
            val needSummary = currentTurnImages.filter { msg ->
                val cached = imageDetailCache.get(msg.messageUUID)
                cached == null || cached.failed || cached.detail.isBlank()
            }
            if (needSummary.isNotEmpty()) {
                val focusText = extractTurnFocusText(history, turnUserMessageUuids)
                summarizeConcurrently(
                    targets = needSummary,
                    focusText = focusText,
                    conversationUuid = conversationUuid,
                    characterUuid = characterUuid,
                    characterName = characterName,
                    onSummaryReady = onSummaryReady,
                )
            }
        }

        // 窗口内最近 3 张图 + 本轮所有刚发图均进入细节/失败映射；第 4 张及更早退回短编号简述
        val recentWindowUuids = imageHistory.takeLast(MAX_BRIDGE_DETAIL_IMAGES).mapTo(LinkedHashSet()) { it.messageUUID }
        val candidateImages = imageHistory.filter {
            it.messageUUID in recentWindowUuids || it.messageUUID in turnUserMessageUuids
        }

        val details = LinkedHashMap<String, String>()
        val failed = LinkedHashSet<String>()
        for (msg in candidateImages) {
            val entry = imageDetailCache.get(msg.messageUUID)
            when {
                entry != null && !entry.failed && entry.detail.isNotBlank() -> {
                    details[msg.messageUUID] = entry.detail
                }
                entry?.failed == true -> {
                    failed += msg.messageUUID
                }
                msg.mediaMemorySummary.isNotBlank() -> {
                    details[msg.messageUUID] = msg.mediaMemorySummary
                }
                msg.messageUUID in turnUserMessageUuids && bridgeVisionAvailable -> {
                    failed += msg.messageUUID
                }
            }
        }

        return VisionBridgeResult(
            imageDetails = details,
            failedImageUuids = failed,
            pureTextVisionBridge = details.isNotEmpty() || failed.isNotEmpty(),
        )
    }

    private suspend fun summarizeConcurrently(
        targets: List<MessageEntity>,
        focusText: String?,
        conversationUuid: String,
        characterUuid: String,
        characterName: String,
        onSummaryReady: (suspend (String) -> Unit)?,
    ) {
        val semaphore = Semaphore(BRIDGE_MAX_CONCURRENCY)
        val completed = withTimeoutOrNull(BRIDGE_VISION_TIMEOUT_MS) {
            coroutineScope {
                targets.map { msg ->
                    async {
                        semaphore.withPermit {
                            val path = msg.imageRelativePath ?: return@withPermit
                            val trace = LogTrace.forMessage(conversationUuid, characterUuid, msg.messageUUID)
                            val dual = try {
                                withContext(trace) {
                                    imageMemorySummaryService.summarizeWithFocus(
                                        messageUuid = msg.messageUUID,
                                        imagePath = path,
                                        characterName = characterName,
                                        focusText = focusText,
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "借眼识图异常 uuid=${msg.messageUUID}: ${e.message}")
                                imageDetailCache.putFailed(msg.messageUUID)
                                null
                            }
                            if (dual != null) {
                                runCatching { onSummaryReady?.invoke(msg.messageUUID) }
                            }
                        }
                    }
                }.awaitAll()
            }
            true
        }
        if (completed == null) {
            Log.w(TAG, "借眼识图触发 ${BRIDGE_VISION_TIMEOUT_MS}ms 超时，未完成图片标记为加载失败态")
        }
        // 超时或失败后仍无有效细节的当轮图统一标 failed，确保纯文本模型绝不瞎编
        for (msg in targets) {
            val entry = imageDetailCache.get(msg.messageUUID)
            if (entry == null || entry.detail.isBlank()) {
                imageDetailCache.putFailed(msg.messageUUID)
            }
        }
    }

    internal fun extractTurnFocusText(
        history: List<MessageEntity>,
        turnUserMessageUuids: Set<String>,
    ): String? {
        val texts = history.mapNotNull { msg ->
            if (msg.messageUUID !in turnUserMessageUuids) return@mapNotNull null
            val trimmed = msg.content.trim()
            if (trimmed.isEmpty() || trimmed == MessageContentSentinels.IMAGE_PLACEHOLDER) return@mapNotNull null
            trimmed
        }
        return texts.joinToString(" ").trim().take(120).ifEmpty { null }
    }

    companion object {
        private const val TAG = "TurnVisionBridge"
        const val BRIDGE_VISION_TIMEOUT_MS = 12_000L
        const val BRIDGE_MAX_CONCURRENCY = 3
        const val MAX_BRIDGE_DETAIL_IMAGES = 3

        /** 纯文本借眼末尾守卫文案（委托单源 [ImageDualSummaryParser]，保兼容与单向分层）。 */
        internal const val GUARD_NORMAL = ImageDualSummaryParser.BRIDGE_GUARD_NORMAL
        internal const val GUARD_FAILED = ImageDualSummaryParser.BRIDGE_GUARD_FAILED

        internal fun buildBridgeGuardPrompt(hasDetails: Boolean, hasFailed: Boolean): String =
            ImageDualSummaryParser.buildBridgeGuardPrompt(hasDetails, hasFailed)
    }
}
