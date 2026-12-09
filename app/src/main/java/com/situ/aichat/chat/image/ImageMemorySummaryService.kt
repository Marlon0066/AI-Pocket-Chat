package com.situ.aichat.chat.image

import android.util.Log
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.util.ContentImageStore
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 统一双层图片理解服务：
 * - 单次视觉调用同时产出【简述】（30–60 字，落 Room `mediaMemorySummary` 供长期记忆/向量检索）
 *   与【细节】（80–200 字，落 [ImageDetailCache] 供纯文本借眼与 A↔B 热切换零断层承接）；
 * - 视觉配置解析单源：优先 `IMAGE_UNDERSTANDING`（若支持视觉），回退 `CHAT`（若支持视觉），
 *   确保默认配置纯文本、仅聊天显式指派视觉模型 A 时仍照常产出双层描述；
 * - 失败时记录 `ImageDetailCache.putFailed(messageUuid)` 供借眼路径诚实提示、绝不瞎编。
 */
@Singleton
class ImageMemorySummaryService @Inject constructor(
    private val apiConfigRepo: ApiConfigRepository,
    private val messageDao: MessageDao,
    private val contextLog: ContextLogService,
    private val imageDetailCache: ImageDetailCache,
) {

    /**
     * 常规后台摘要入口（无焦点）：调用双层识图，写 DB 简述 + 写内存细节缓存。
     * @return 实际写入 `mediaMemorySummary` 的简述文本（失败返 [FALLBACK_SUMMARY]）。
     */
    suspend fun summarize(messageUuid: String, imagePath: String, characterName: String): String {
        val dual = summarizeWithFocus(
            messageUuid = messageUuid,
            imagePath = imagePath,
            characterName = characterName,
            focusText = null,
        )
        return dual?.brief ?: FALLBACK_SUMMARY
    }

    /**
     * 带可选观察焦点（本轮用户随图文字）的双层识图入口：
     * - 成功：写 `messageDao.updateMediaMemorySummary(messageUuid, parsed.brief)` + `imageDetailCache.putSuccess(...)`；
     * - 失败、无视觉配置或命中极端细长图护栏：仅记 `imageDetailCache.putFailed(messageUuid)` 供借眼路径诚实提示，
     *   绝不覆写清空 DB 中已存在的有效 `mediaMemorySummary`（新图落库默认即空串）。
     */
    suspend fun summarizeWithFocus(
        messageUuid: String,
        imagePath: String,
        characterName: String,
        focusText: String? = null,
        width: Int = 0,
        height: Int = 0,
    ): DualImageSummary? {
        val config = resolveVisionConfig()
        if (config == null) {
            imageDetailCache.putFailed(messageUuid)
            return null
        }
        val dims = if (width > 0 && height > 0) {
            width to height
        } else {
            ContentImageStore.readDimensions(imagePath) ?: (0 to 0)
        }
        if (dims.first > 0 && dims.second > 0 &&
            !ImageTokenEstimator.isWithinVisionAspectGuard(dims.first, dims.second)
        ) {
            Log.w(TAG, "图片触发极端比例护栏(${dims.first}x${dims.second})，跳过上游视觉识图防 400")
            imageDetailCache.putFailed(messageUuid)
            return null
        }
        val dataUri = ContentImageStore.loadAsDataUri(imagePath)
        if (dataUri == null) {
            imageDetailCache.putFailed(messageUuid)
            return null
        }
        val prompt = buildUserPrompt(focusText)
        val raw = try {
            contextLog.completion(
                source = LogSource.IMAGE_UNDERSTANDING,
                characterName = characterName,
                config = config,
                messages = listOf(
                    ChatMessageDto(role = ROLE_SYSTEM, content = SYSTEM_PROMPT),
                    ChatMessageDto(
                        role = ROLE_USER,
                        contentParts = listOf(
                            ChatContentPart.Text(prompt),
                            ChatContentPart.ImageUrl(dataUri),
                        ),
                    ),
                ),
                temperature = DUAL_SUMMARY_TEMPERATURE,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "图片理解失败，记录失败态并保留既有摘要: ${e.message}")
            imageDetailCache.putFailed(messageUuid)
            return null
        }

        val parsed = ImageDualSummaryParser.parse(raw)
        if (parsed.brief.isBlank() && parsed.detail.isBlank()) {
            imageDetailCache.putFailed(messageUuid)
            return null
        }

        messageDao.updateMediaMemorySummary(messageUuid, parsed.brief)
        imageDetailCache.putSuccess(
            uuid = messageUuid,
            detail = parsed.detail,
            width = dims.first,
            height = dims.second,
        )
        return parsed
    }

    /** 视觉配置解析单源（图纸 §3.2 锁定）。 */
    internal suspend fun resolveVisionConfig(): ApiConfigValues? =
        apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING)?.takeIf { it.visionEnabled }
            ?: apiConfigRepo.resolveConfigValues(ApiFunction.CHAT)?.takeIf { it.visionEnabled }

    companion object {
        private const val TAG = "ImageMemorySummary"
        private const val ROLE_SYSTEM = "system"
        private const val ROLE_USER = "user"
        private const val MAX_FOCUS_CHARS = 120

        /** 锁定温度：客观识图保持低随机度。 */
        const val DUAL_SUMMARY_TEMPERATURE = 0.2

        /** 生成失败时的 DB 兜底 = 空串（消费端自然产出「发送了一张图片」）。 */
        const val FALLBACK_SUMMARY = ""

        /** 锁定双层识图系统提示词（图纸 §3.2 逐字锁定）。 */
        internal const val SYSTEM_PROMPT =
            "你是客观的图片观察助手。请严格按以下两行格式输出中文描述，不要加寒暄、不要替人评价、不要揣测发图人意图：\n" +
                "【简述】用一到两句简洁中文概括核心画面（至少10个字，供长期记忆归档）。\n" +
                "【细节】用80到200字客观记录关键细节：若图中有清晰文字、聊天记录、菜单价格、梗图字幕或书页摘录，请尽量准确抄录关键文字；描述主体外观、动作神态、颜色穿搭、物品位置与光影氛围。"

        internal const val USER_PROMPT = "描述这张图片。"

        internal fun buildUserPrompt(focusText: String?): String {
            val trimmed = focusText?.trim()?.take(MAX_FOCUS_CHARS).orEmpty()
            if (trimmed.isEmpty()) return USER_PROMPT
            return "描述这张图片。对方随图提到：「$trimmed」，请在不编造的前提下重点留意与这句话相关的画面细节或文字。"
        }
    }
}
