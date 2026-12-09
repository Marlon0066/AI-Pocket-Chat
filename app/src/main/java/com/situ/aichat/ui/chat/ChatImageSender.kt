package com.situ.aichat.ui.chat

import android.content.Context
import android.net.Uri
import com.situ.aichat.R
import com.situ.aichat.chat.image.ImageMemorySummaryService
import com.situ.aichat.chat.image.ImageTokenEstimator
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.diagnostics.LogTrace
import com.situ.aichat.offline.outgoingOfflineSessionId
import com.situ.aichat.util.ContentImageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 发图落库链（自 [AssistantTurnController] 抽出）：
 * - `sendMutex` 串行化连续快速选图批，配合单调递增时间戳防乱序与竞态；
 * - 流式采样解码 + 透明白底落盘（原图 1568px + 缩略图 1024px）；
 * - 检测长截图（比例 ≥ 3:1 且长边 ≥ 1500px）经 [infoToastFlow] 给一次温和轻提示；
 * - 若 [storeUserMessage] 落库抛错，立刻回滚删除刚落盘的原图与缩略图防孤儿文件；
 * - 多模态原生模式（非借眼）在后台协程串行做双层识图与向量嵌入（不阻塞 1.8s 合并窗）；
 *   纯文本借眼模式由 [shouldDeferSummaryToTurnBridge] 跳过抢跑，交 `TurnVisionBridge` 在回合前带焦点统一补看。
 */
internal class ChatImageSender(
    private val appContext: Context,
    private val conversationUuid: String,
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val imageMemorySummaryService: ImageMemorySummaryService,
    private val errorFlow: MutableStateFlow<String?>,
    /** 控制器的单事务落库（消息 + 会话预览/保鲜）。 */
    private val storeUserMessage: suspend (MessageEntity, String, Boolean) -> Unit,
    /** 控制器的受理尾段（嵌入 + 火花 + 通知反馈 + 入合并等待窗）。 */
    private val acceptStoredUserMessage: suspend (MessageEntity, String) -> Unit,
    /** 摘要落库后按 uuid 重取最新实体并嵌入（图片向量必须等摘要，跳过推迟闸）。 */
    private val embedImageMessage: suspend (String) -> Unit,
    /** 温和轻提示通道（长截图提示走此通道，复用暖陶/琉璃既有 SnackbarHost）。 */
    private val infoToastFlow: MutableStateFlow<String?>? = null,
    /** true = 当前为纯文本借眼模式（BRIDGE_VISION），不抢跑无焦点后台识图。 */
    private val shouldDeferSummaryToTurnBridge: () -> Boolean = { false },
) {
    private val sendMutex = Mutex()
    private var lastTimestamp = 0L

    suspend fun send(scope: CoroutineScope, uris: List<Uri>) = sendMutex.withLock {
        val convo = conversationRepo.get(conversationUuid) ?: return@withLock
        val characterName = characterRepo.get(convo.characterUuid)?.name.orEmpty()
        val offlineSessionId = outgoingOfflineSessionId(convo.isInOfflineMode, convo.currentOfflineSessionId)
        var lastStored: MessageEntity? = null
        var hasLongScreenshot = false
        val pendingSummaries = mutableListOf<Pair<String, String>>() // uuid → 原图路径

        for (uri in uris) {
            val stored = ContentImageStore.saveWithThumbnail(appContext, uri)
            if (stored == null) {
                errorFlow.value = appContext.getString(R.string.chat_image_save_failed)
                continue
            }
            if (ImageTokenEstimator.isLongScreenshot(stored.sourceWidth, stored.sourceHeight)) {
                hasLongScreenshot = true
            }
            val ts = maxOf(System.currentTimeMillis(), lastTimestamp + 1L)
            lastTimestamp = ts
            val message = MessageEntity(
                messageUUID = UUID.randomUUID().toString(),
                conversationUuid = conversationUuid,
                roleRaw = "user",
                content = MessageContentSentinels.IMAGE_PLACEHOLDER,
                timestamp = ts,
                imageRelativePath = stored.path,
                imageThumbnailRelativePath = stored.thumbnailPath,
                isOfflineMode = offlineSessionId != null,
                offlineSessionId = offlineSessionId,
            )
            try {
                storeUserMessage(message, MessageContentSentinels.IMAGE_PLACEHOLDER, offlineSessionId != null)
            } catch (e: CancellationException) {
                ContentImageStore.delete(stored.path)
                ContentImageStore.delete(stored.thumbnailPath)
                throw e
            } catch (e: Exception) {
                ContentImageStore.delete(stored.path)
                ContentImageStore.delete(stored.thumbnailPath)
                throw e
            }
            lastStored = message
            pendingSummaries += message.messageUUID to stored.path
        }

        if (hasLongScreenshot) {
            infoToastFlow?.value = appContext.getString(R.string.chat_image_long_screenshot_tip)
        }

        // 原生视觉态后台串行跑双层识图（填 DB 简述 + ImageDetailCache 细节 → 嵌入）；
        // 纯文本借眼态不抢跑无焦点异步，由 TurnVisionBridge 在合并窗结束时带用户配文焦点同步补看。
        if (pendingSummaries.isNotEmpty() && !shouldDeferSummaryToTurnBridge()) {
            scope.launch {
                for ((uuid, path) in pendingSummaries) {
                    runCatching {
                        withContext(LogTrace.forMessage(conversationUuid, convo.characterUuid, uuid)) {
                            imageMemorySummaryService.summarize(uuid, path, characterName)
                        }
                    }.onFailure {
                        android.util.Log.w(TAG, "图片摘要失败(不影响主流程): ${it.message}")
                    }
                    runCatching { embedImageMessage(uuid) }
                        .onFailure { android.util.Log.w(TAG, "图片嵌入失败(不影响主流程): ${it.message}") }
                }
            }
        }

        // 受理只做一次（多张 = 一个发送动作）：入窗一次，由合并等待窗并成一轮回复。
        lastStored?.let { acceptStoredUserMessage(it, MessageContentSentinels.IMAGE_PLACEHOLDER) }
    }

    private companion object {
        const val TAG = "ChatImageSender"
    }
}
