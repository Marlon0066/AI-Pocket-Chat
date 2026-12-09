package com.situ.aichat.data.remote.llm

import com.situ.aichat.data.model.ApiProviderType
import java.net.URI

/**
 * DeepSeek / Kimi 思考模式「本轮 assistant 消息必须带 `reasoning_content`」的补位。
 *
 * DeepSeek（含官方端点与中转）及 Kimi K2.5 / Moonshot 思考模式在请求带 tools 时，要求最后一条 user 之后的每条
 * assistant 消息都带 `reasoning_content`（空串被接受），缺一条即 400。
 *
 * 门控（2026-12-07 卷二扩展）：非 MiniMax 且（host 为 `api.deepseek.com` 或模型名以 `deepseek` / `kimi-k2` /
 * `moonshot` 开头），且本次请求没有显式关闭思考。其余情况原样返回同一实例，请求字节不变；已带 `reasoning_content` 不动。
 */
internal object DeepSeekReasoningPlaceholder {

    private const val DEEPSEEK_HOST = "api.deepseek.com"

    /** 需要时返回补好的新表；不需要时返回 [messages] 本身。 */
    fun fill(messages: List<ChatMessageDto>, config: ApiConfigValues): List<ChatMessageDto> {
        if (!applies(config)) return messages
        val lastUser = messages.indexOfLast { it.role == "user" }
        var patched: MutableList<ChatMessageDto>? = null
        for (i in lastUser + 1 until messages.size) {
            val message = messages[i]
            if (message.role == "assistant" && message.reasoningContent == null) {
                val out = patched ?: messages.toMutableList().also { patched = it }
                out[i] = message.copy(reasoningContent = "")
            }
        }
        return patched ?: messages
    }

    /** 官方 DeepSeek 或中转 DeepSeek / Kimi K2 / Moonshot（非 MiniMax），且未显式关思考。 */
    internal fun applies(config: ApiConfigValues): Boolean {
        val host = runCatching { URI(config.baseUrl.trim()).host?.lowercase() }.getOrNull()
        val model = config.modelName.trim().lowercase()
        val isMiniMax = config.providerType == ApiProviderType.MINIMAX
        val needsReasoningField = !isMiniMax && (
            host == DEEPSEEK_HOST ||
                model.startsWith("deepseek") ||
                model.startsWith("kimi-k2") ||
                model.startsWith("moonshot")
            )
        return needsReasoningField && ReasoningPayloadMapper.payload(config).thinking?.type != "disabled"
    }
}
