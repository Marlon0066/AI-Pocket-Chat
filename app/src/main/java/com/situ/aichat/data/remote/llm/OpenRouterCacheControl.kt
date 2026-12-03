package com.situ.aichat.data.remote.llm

/** OpenRouter Claude 缓存断点注入档位（故事重构卷一 §3.3）。 */
enum class OpenRouterCacheControlMode {
    EPHEMERAL_5M,
    EPHEMERAL_1H,
    DISABLED,
}

/**
 * OpenRouter Claude 显式缓存断点注入（卷二 §3.4 · 最多 2 处 `ephemeral` 断点）：
 * 1. 前缀断点：第 0 条 `system` 消息末尾的文本段；
 * 2. 历史稳定点断点：最新一条非 `system` 消息之前最后一条非 `system` 消息末尾的文本段。
 *
 * 仅在 [ProviderFamily.supportsOpenRouterCacheControl] 为 true 且 [mode] != [OpenRouterCacheControlMode.DISABLED] 时由 [LlmClient] 调用；
 * 纯函数无状态，进程死亡重启后结果 100% 一致。
 */
internal object OpenRouterCacheControl {

    fun injectBreakpoints(
        messages: List<ChatMessageDto>,
        mode: OpenRouterCacheControlMode = OpenRouterCacheControlMode.EPHEMERAL_5M,
    ): List<ChatMessageDto> {
        if (messages.isEmpty() || mode == OpenRouterCacheControlMode.DISABLED) return messages
        val control = when (mode) {
            OpenRouterCacheControlMode.EPHEMERAL_1H -> CacheControlDto.EPHEMERAL_1H
            OpenRouterCacheControlMode.EPHEMERAL_5M -> CacheControlDto.EPHEMERAL
            OpenRouterCacheControlMode.DISABLED -> return messages
        }
        val out = messages.toMutableList()
        var injected = false

        // 断点 1：系统前缀（messages[0] 为 system）
        if (out[0].role == "system") {
            attachEphemeral(out[0], control)?.let {
                out[0] = it
                injected = true
            }
        }

        // 断点 2：最新一条非 system 之前，倒序找最近一条含文本段的历史非 system 消息
        // （跳过纯 toolCalls 等无文本壳，确保工具调用续轮仍保住历史缓存断点，总计仍 ≤ 2 处）
        val lastNonSys = out.indexOfLast { it.role != "system" }
        if (lastNonSys > 0) {
            for (idx in (lastNonSys - 1) downTo 0) {
                if (out[idx].role == "system") continue
                val attached = attachEphemeral(out[idx], control)
                if (attached != null) {
                    out[idx] = attached
                    injected = true
                    break
                }
            }
        }

        return if (injected) out else messages
    }

    private fun attachEphemeral(message: ChatMessageDto, control: CacheControlDto): ChatMessageDto? {
        val parts = message.contentParts
        if (parts != null) {
            val idx = parts.indexOfLast { it is ChatContentPart.Text }
            if (idx < 0) return null
            val textPart = parts[idx] as ChatContentPart.Text
            val updated = parts.toMutableList().apply {
                this[idx] = textPart.copy(cacheControl = control)
            }
            return message.copy(contentParts = updated)
        }
        val text = message.content
        if (text.isNullOrEmpty()) return null
        return message.copy(
            content = null,
            contentParts = listOf(ChatContentPart.Text(text, control)),
        )
    }
}
