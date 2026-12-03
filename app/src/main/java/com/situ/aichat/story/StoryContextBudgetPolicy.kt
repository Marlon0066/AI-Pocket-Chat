package com.situ.aichat.story

import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.remote.llm.ProviderFamily
import com.situ.aichat.prompt.TokenEstimator

/**
 * 故事重构 v2 上下文预算、8,000 字长章充裕热窗上限、OpenRouter Claude TTL 与 400 缩窗纯策略（卷一 §3.2 / §3.3）。
 *
 * 零 DB、零 Android、零系统时钟直调，全部可由 T1 纯单测精确锁定。
 */
internal object StoryContextBudgetPolicy {

    // ── 模型族充裕热窗软上限（单位：TokenEstimator 保守估算值 · §9② 锁定） ──
    const val SOFT_CAP_GEMINI = 160_000
    const val SOFT_CAP_GPT5 = 150_000
    const val SOFT_CAP_CLAUDE = 135_000
    const val SOFT_CAP_DEFAULT = 120_000
    const val SOFT_CAP_64K = 45_000
    const val SOFT_CAP_32K = 22_000

    const val MAX_STORY_SOFT_CAP_TOKENS = 160_000
    const val MIN_STORY_SOFT_CAP_TOKENS = 16_000

    /** 总档整理全正文装包比（§3.2③ / §9② 锁定）。 */
    const val CONSOLIDATION_FULL_TEXT_RATIO = 0.78

    /** 方案 A 单次总档 + 各章索引整理基础输出上限（思考模型 ×3）。 */
    const val ARCHIVE_MAX_TOKENS = 4_800

    /** 后台辅助任务（总档整理 / 角色私下反差起草）思考模型输出倍率。 */
    const val BACKGROUND_THINKING_MULTIPLIER = 3

    /** 后台辅助任务输出上限：思考模型 ×[BACKGROUND_THINKING_MULTIPLIER] 防思考耗光额度被截断。 */
    fun preferredBackgroundMaxTokens(baseTokens: Int, isThinkingModel: Boolean): Int =
        if (isThinkingModel) baseTokens * BACKGROUND_THINKING_MULTIPLIER else baseTokens

    /** OpenRouter Claude `auto` 档连追判定窗（60 分钟，§9② 锁定）。 */
    const val AUTO_BINGE_WINDOW_MS = 3_600_000L

    /** HTTP 400 缩窗重试的最小预算下限。 */
    const val MIN_SHRUNK_BUDGET_TOKENS = 12_000

    private val OVERFLOW_HTTP_CODES = setOf(400, 413, 422)
    private val OVERFLOW_BODY_MARKERS = listOf(
        "context_length_exceeded",
        "maximum context length",
        "context length",
        "too many tokens",
        "prompt is too long",
        "input is too long",
        "exceeds the maximum",
    )

    /**
     * 计算当前模型的热窗充裕软上限（`TokenEstimator` 估算单位）。
     *
     * 优先使用已知上下文长度（× 0.72，钳入 [MIN_STORY_SOFT_CAP_TOKENS]..[MAX_STORY_SOFT_CAP_TOKENS]）；
     * 否则按确定顺序识别显式 `32k`/`64k`、Gemini、GPT-5/4.1/o3/o4、Claude、其余默认 120K。
     */
    fun hotWindowSoftCapTokens(
        config: ApiConfigValues,
        knownContextLength: Int? = null,
    ): Int {
        if (knownContextLength != null && knownContextLength > 0) {
            return minOf(MAX_STORY_SOFT_CAP_TOKENS, (knownContextLength * 0.72).toInt())
                .coerceAtLeast(MIN_STORY_SOFT_CAP_TOKENS)
        }
        val base = config.modelName.trim().lowercase().substringAfterLast('/')
        return when {
            base.contains("32k") -> SOFT_CAP_32K
            base.contains("64k") -> SOFT_CAP_64K
            base.startsWith("gemini") -> SOFT_CAP_GEMINI
            base.startsWith("gpt-5") || base.startsWith("gpt-4.1") ||
                base.startsWith("o3") || base.startsWith("o4") -> SOFT_CAP_GPT5
            base.startsWith("claude") || config.providerType == ApiProviderType.ANTHROPIC -> SOFT_CAP_CLAUDE
            else -> SOFT_CAP_DEFAULT
        }
    }

    /** 生效的总档整理周期（单书覆写优先于全局设置，统一钳入 `3..30`）。 */
    fun effectiveArchiveInterval(storyOverride: Int?, globalInterval: Int): Int =
        (storyOverride ?: globalInterval).coerceIn(
            AppSettings.STORY_ARCHIVE_INTERVAL_MIN,
            AppSettings.STORY_ARCHIVE_INTERVAL_MAX,
        )

    /**
     * 主创作流 `maxTokens`（含 8,000 字常规章 / 12,000 字大结局的 `28_000` 档）。
     * 用户显式选择非 `AUTO` 固定档时沿用固定档；思考模型统一 ×3（撞硬顶由 `LlmClient` 既有 400 clamp 自愈）。
     */
    fun creationMaxTokens(
        chapterLength: Int,
        isThinkingModel: Boolean,
        userMaxOutputLength: MaxOutputLength = MaxOutputLength.AUTO,
    ): Int {
        val multiplier = if (isThinkingModel) 3 else 1
        userMaxOutputLength.tokenLimit?.let { return it * multiplier }
        val baseTokens = when {
            chapterLength < 800 -> 6_000
            chapterLength < 2_000 -> 10_000
            chapterLength < 3_500 -> 14_000
            chapterLength < 6_000 -> 20_000
            else -> 28_000
        }
        return baseTokens * multiplier
    }

    /** 总档整理全正文装包预算（默认 120K × 0.78 = 93,600，可完整吃下 10 章 × 8,000 字全文）。 */
    fun consolidationFullTextBudget(
        config: ApiConfigValues,
        knownContextLength: Int? = null,
    ): Int = (hotWindowSoftCapTokens(config, knownContextLength) * CONSOLIDATION_FULL_TEXT_RATIO)
        .toInt()
        .coerceAtLeast(8_000)

    /** 决定主创作流 OpenRouter Claude 显式缓存断点档位（非 OpenRouter Claude 恒 `DISABLED`）。 */
    fun resolveOpenRouterCacheMode(
        config: ApiConfigValues,
        ttlSetting: String,
        lastChapterCreatedAt: Long?,
        nowMillis: Long,
    ): OpenRouterCacheControlMode {
        if (!ProviderFamily.supportsOpenRouterCacheControl(config)) {
            return OpenRouterCacheControlMode.DISABLED
        }
        return when (ttlSetting) {
            AppSettings.STORY_CLAUDE_CACHE_TTL_OFF -> OpenRouterCacheControlMode.DISABLED
            AppSettings.STORY_CLAUDE_CACHE_TTL_5M -> OpenRouterCacheControlMode.EPHEMERAL_5M
            AppSettings.STORY_CLAUDE_CACHE_TTL_1H -> OpenRouterCacheControlMode.EPHEMERAL_1H
            else -> {
                val isBinge = lastChapterCreatedAt != null &&
                    nowMillis >= lastChapterCreatedAt &&
                    (nowMillis - lastChapterCreatedAt) <= AUTO_BINGE_WINDOW_MS
                if (isBinge) OpenRouterCacheControlMode.EPHEMERAL_1H else OpenRouterCacheControlMode.EPHEMERAL_5M
            }
        }
    }

    /** 主创作流会话缓存分桶键（§9② 锁定）。 */
    fun sessionKey(storyId: String): String = "story-$storyId"

    /** 识别未知小窗中转站返回的 HTTP 400/413/422 上下文超长错误。 */
    fun isContextOverflowError(error: Throwable): Boolean {
        if (error !is LlmError.Http) return false
        if (error.statusCode !in OVERFLOW_HTTP_CODES) return false
        val lowerBody = error.bodySummary?.lowercase().orEmpty()
        return OVERFLOW_BODY_MARKERS.any { lowerBody.contains(it) }
    }

    /** 计算 HTTP 400 半窗缩窗重发的目标预算（最低 12,000 估算 token）。 */
    fun shrunkOverflowBudget(failedEstimatedTokens: Int): Int =
        (failedEstimatedTokens / 2).coerceAtLeast(MIN_SHRUNK_BUDGET_TOKENS)

    /** 估算消息数组总 token 数（单源调用 [TokenEstimator.estimate]）。 */
    fun estimateMessagesTokens(messages: List<ChatMessageDto>): Int =
        messages.sumOf { msg ->
            val text = msg.contentParts?.filterIsInstance<ChatContentPart.Text>()
                ?.joinToString("") { it.text }
                ?: msg.content.orEmpty()
            TokenEstimator.estimate(text)
        }
}
