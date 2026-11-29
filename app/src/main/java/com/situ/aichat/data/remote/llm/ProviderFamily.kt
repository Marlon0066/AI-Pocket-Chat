package com.situ.aichat.data.remote.llm

import com.situ.aichat.data.model.ApiProviderType

/**
 * 服务商 / 模型族判定（时间感知四期·图纸一 §3.1 / §3.2b 锁定）。
 *
 * 只回答两件事，不知道提示词语义：
 * 1. [keepsSystemInPlace]：这份配置背后的模型模板是否「中途 system 原位生效」（白名单 = DeepSeek / GLM / Grok /
 *    Kimi / OpenAI，实测见 `tools/prompt-ab-bench/RESULTS-2026-09-26.md`）。白名单一字不动；其余由
 *    [ProviderMessageAdapter] 发送前改写。按「模型族」判而不只看服务商——同一中转站 / OpenRouter 后面可能是任何模型，
 *    决定消息怎么拼的是模型模板；认不出一律改写（用户拍板）。
 * 2. [sessionHeaders]：OpenRouter / xAI 的会话标识请求头（模型读到的内容一字不变）。只由
 *    `LlmClient.buildPostRequest` 凭显式 sessionKey 追加——不进 `LlmHttp.authHeaders`（那里被能力探测与模型目录复用）。
 */
internal object ProviderFamily {

    const val OPENROUTER_SESSION_HEADER = "x-session-id"
    const val XAI_CONVERSATION_HEADER = "x-grok-conv-id"
    const val SESSION_KEY_PREFIX = "apc-"

    fun hostOf(baseUrl: String): String =
        runCatching { java.net.URI(baseUrl.trim()).host?.lowercase() }.getOrNull().orEmpty()

    private fun modelBase(config: ApiConfigValues): String =
        config.modelName.trim().lowercase().substringAfterLast('/')

    fun isOpenRouter(config: ApiConfigValues): Boolean =
        config.providerType == ApiProviderType.OPENROUTER || hostOf(config.baseUrl) == "openrouter.ai"

    /** OpenRouter + Claude 模型：可注入 2 处显式 `cache_control: {"type":"ephemeral"}` 断点（卷二 §3.4）。 */
    fun supportsOpenRouterCacheControl(config: ApiConfigValues): Boolean =
        isOpenRouter(config) && modelBase(config).startsWith("claude")

    /** 仅直连 `api.openai.com` 才发请求体 `prompt_cache_key`（第三方中转与非 OpenAI 端点一律不发，零 400 风险）。 */
    fun supportsOpenAiPromptCacheKey(config: ApiConfigValues): Boolean =
        hostOf(config.baseUrl) == "api.openai.com"

    /** 直连 OpenAI 缓存分桶键：`apc-{sessionKey}` 截 64 字；其余端点或空 key 返回 null。 */
    fun openAiPromptCacheKey(config: ApiConfigValues, sessionKey: String?): String? {
        if (!supportsOpenAiPromptCacheKey(config)) return null
        val key = sessionKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return (SESSION_KEY_PREFIX + key).take(64)
    }

    fun keepsSystemInPlace(config: ApiConfigValues): Boolean {
        when (config.providerType) {
            ApiProviderType.ANTHROPIC, ApiProviderType.GEMINI, ApiProviderType.MINIMAX -> return false
            ApiProviderType.DEEPSEEK -> return true
            else -> Unit
        }
        val base = modelBase(config)
        return base.startsWith("deepseek") || base.startsWith("glm") || base.startsWith("grok") ||
            base.startsWith("kimi") || base.startsWith("moonshot") ||
            (base.startsWith("gpt-") && !base.startsWith("gpt-oss")) || base.startsWith("chatgpt") ||
            O_SERIES.matches(base)
    }

    private val O_SERIES = Regex("^o[1-9](-.*)?$")

    /** 这份配置是否支持自动或由 App 主动发送的显式缓存（卷二 §3.4）：经 OpenRouter 的 Claude 已由 App 注入断点 → true；仅非 OpenRouter 的直连 Anthropic / 无法显式断点的 Claude 返回 false；其余 true。 */
    fun cachesPromptAutomatically(config: ApiConfigValues): Boolean {
        if (supportsOpenRouterCacheControl(config)) return true
        return !(config.providerType == ApiProviderType.ANTHROPIC || modelBase(config).startsWith("claude"))
    }

    /** sessionKey 为 null / 空白 → 空表；OpenRouter（服务商或 host）→ `x-session-id`；`api.x.ai` → `x-grok-conv-id`；值 `apc-{key}` 截 256。 */
    fun sessionHeaders(config: ApiConfigValues, sessionKey: String?): Map<String, String> {
        val key = sessionKey?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyMap()
        val value = (SESSION_KEY_PREFIX + key).take(256)
        val host = hostOf(config.baseUrl)
        return when {
            isOpenRouter(config) -> mapOf(OPENROUTER_SESSION_HEADER to value)
            host == "api.x.ai" -> mapOf(XAI_CONVERSATION_HEADER to value)
            else -> emptyMap()
        }
    }
}
