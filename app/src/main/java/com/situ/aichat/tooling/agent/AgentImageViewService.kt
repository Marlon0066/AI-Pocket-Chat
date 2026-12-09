package com.situ.aichat.tooling.agent

import com.situ.aichat.chat.image.ImageShortId
import com.situ.aichat.chat.image.ImageTokenEstimator
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.util.ContentImageStore
import com.situ.aichat.util.ThinkTagStripper
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * `view_image` 统一视觉子调用执行器（图纸 §2.1 / §3.4 / §9）：
 * - 严格按当前会话 `characterUuid` 定位原图，支持 `#img_<6位>` 精确匹配或关键词回退；
 * - 读原图前先经卷一极端长宽比护栏（[ImageTokenEstimator.isWithinVisionAspectGuard]）；
 * - 优先使用 `CHAT` 视觉配置，否则路由至 `IMAGE_UNDERSTANDING` 视觉配置，
 *   经 [ContextLogService.completion]（`LogSource.IMAGE_UNDERSTANDING`）返回纯文本客观观察，绝不把 `ImageUrl` 写回主会话；
 * - 零导入 `ui.*`。
 */
@Singleton
class AgentImageViewService internal constructor(
    private val messageDao: MessageDao,
    private val apiConfigRepository: ApiConfigRepository,
    private val contextLog: ContextLogService,
    private val readDimensions: suspend (String?) -> Pair<Int, Int>?,
    private val loadDataUri: suspend (String?) -> String?,
) {
    @Inject
    constructor(
        messageDao: MessageDao,
        apiConfigRepository: ApiConfigRepository,
        contextLog: ContextLogService,
    ) : this(
        messageDao = messageDao,
        apiConfigRepository = apiConfigRepository,
        contextLog = contextLog,
        readDimensions = defaultReadDimensions(),
        loadDataUri = defaultLoadDataUri(),
    )

    internal suspend fun viewImage(
        characterUuid: String,
        characterName: String,
        args: ViewImageArgs,
    ): String {
        val candidates = messageDao.findImageMessagesForCharacter(characterUuid, IMAGE_SCAN_LIMIT)
        if (candidates.isEmpty()) return NOT_FOUND_GUIDANCE

        val target = locateTarget(candidates, args) ?: return NOT_FOUND_GUIDANCE
        val path = target.imageRelativePath?.trim()?.ifEmpty { null }
            ?: return missingFileFallback(target.mediaMemorySummary)

        val dims = readDimensions(path)
        if (dims != null && !ImageTokenEstimator.isWithinVisionAspectGuard(dims.first, dims.second)) {
            return aspectGuardFallback(target.mediaMemorySummary)
        }

        val dataUri = loadDataUri(path) ?: return missingFileFallback(target.mediaMemorySummary)
        val visionConfig = resolveVisionConfig() ?: return FALLBACK_UNAVAILABLE

        val messages = listOf(
            ChatMessageDto(role = "system", content = VISION_SUBCALL_SYSTEM_PROMPT),
            ChatMessageDto(
                role = "user",
                content = null,
                contentParts = listOf(
                    ChatContentPart.ImageUrl(dataUri),
                    ChatContentPart.Text("请仔细查看这张图片并回答：${args.question}"),
                ),
            ),
        )

        val raw = try {
            withTimeout(VIEW_IMAGE_TIMEOUT_MS) {
                contextLog.completion(
                    source = LogSource.IMAGE_UNDERSTANDING,
                    characterName = characterName,
                    config = visionConfig,
                    messages = messages,
                    temperature = VIEW_IMAGE_TEMPERATURE,
                    maxTokens = VIEW_IMAGE_MAX_TOKENS,
                )
            }
        } catch (_: TimeoutCancellationException) {
            return FALLBACK_UNAVAILABLE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return FALLBACK_UNAVAILABLE
        }

        val cleaned = ThinkTagStripper.strip(raw).trim()
        if (cleaned.isEmpty()) return FALLBACK_UNAVAILABLE
        return if (cleaned.length <= MAX_VIEW_OUTPUT_CHARS) cleaned else cleaned.take(MAX_VIEW_OUTPUT_CHARS).trimEnd()
    }

    private fun locateTarget(candidates: List<MessageEntity>, args: ViewImageArgs): MessageEntity? {
        args.imageId?.let { id ->
            candidates.firstOrNull { ImageShortId.matches(it.messageUUID, id) }?.let { return it }
        }
        val query = args.query ?: return null
        return candidates
            .map { msg -> msg to AgentQueryTokenizer.keywordScore(query, "${msg.mediaMemorySummary} ${msg.content}") }
            .filter { it.second >= KEYWORD_MATCH_MIN_SCORE }
            .maxByOrNull { it.second }
            ?.first
    }

    private suspend fun resolveVisionConfig(): ApiConfigValues? {
        val chat = apiConfigRepository.resolveConfigValues(ApiFunction.CHAT)
        if (chat?.visionEnabled == true) return chat
        return apiConfigRepository.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING)
            ?.takeIf { it.visionEnabled }
    }

    private fun missingFileFallback(summary: String): String {
        val clean = summary.trim()
        return if (clean.isNotEmpty()) {
            "原图文件已不在本地，以下是当时保存的图片简述：$clean"
        } else {
            "原图文件已不在本地，且没有保存文字简述。请自然告诉对方这张旧照片暂时找不到了，绝不要编造图片内容。"
        }
    }

    private fun aspectGuardFallback(summary: String): String {
        val clean = summary.trim()
        return if (clean.isNotEmpty()) {
            "该图片长宽比例超出视觉接口安全范围，无法直看原图，以下是当时保存的图片简述：$clean"
        } else {
            "该图片长宽比例过于细长，暂时无法查看原图细节。请自然告诉对方这张图比例太长看不太清，绝不要编造图片内容。"
        }
    }

    companion object {
        const val IMAGE_SCAN_LIMIT = 120
        const val VIEW_IMAGE_TIMEOUT_MS = 12_000L
        const val VIEW_IMAGE_TEMPERATURE = 0.2
        const val VIEW_IMAGE_MAX_TOKENS = 350
        const val MAX_VIEW_OUTPUT_CHARS = 800
        const val KEYWORD_MATCH_MIN_SCORE = 0.20

        const val VISION_SUBCALL_SYSTEM_PROMPT =
            "你是客观的图片细节观察助手。仅根据图片里真实可见的内容，准确、具体地回答提问者关心的细节（如文字、数字、颜色、表情、物品、环境）。不要扮演角色、不要寒暄、不要猜测图片里看不清或不存在的信息；看不清的部分如实说明「看不清」。用简洁中文回答，控制在 200 字以内。"

        const val FALLBACK_UNAVAILABLE =
            "当前未能成功查看原图（视觉接口超时或不可用）。请自然告诉对方这张照片暂时没刷出来，绝不要编造图片内容。"

        const val NOT_FOUND_GUIDANCE =
            "未找到符合条件的图片记录。请自然表示一时没翻到这张照片，绝不要编造图片内容。"

        private fun defaultReadDimensions(): suspend (String?) -> Pair<Int, Int>? = { ContentImageStore.readDimensions(it) }
        private fun defaultLoadDataUri(): suspend (String?) -> String? = { ContentImageStore.loadAsDataUri(it) }
    }
}
