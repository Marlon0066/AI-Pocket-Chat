package com.situ.aichat.prompt.saver

import com.situ.aichat.chat.image.ImageTokenEstimator
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.KnownModelCapabilityTable
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.prompt.TokenEstimator

/** 小上下文模型窗口解析与开销估算纯函数单源（卷一 §3.5 / §9 锁定）：零 Android / DB / 协程 / 时钟依赖。 */
object ModelContextWindowResolver {

    const val BASE_SYSTEM_OVERHEAD_TOKENS = 2_500
    const val TOOLS_OVERHEAD_TOKENS = 2_000
    const val STICKER_OVERHEAD_TOKENS = 1_250
    const val AUDIO_ATTACHMENT_ESTIMATE_TOKENS = 1_500
    const val HARD_CONTEXT_SAFETY_RATIO = 0.85

    private const val TOKENS_PER_TOOL_SCHEMA = 320
    private const val MAX_AUDIO_ATTACHMENTS_ESTIMATE = 3

    /** 按分隔符切分后的纯精确窗口 token 正则（100% 跨 JVM/Android ICU 一致，彻底规避相邻分隔符被前一次命中消费）。 */
    private val WINDOW_TOKEN_REGEX = Regex("""^(\d+)(k|m)$""")
    private val MODEL_TOKEN_DELIMITERS = charArrayOf('-', '_', ':', '/', ' ', '\t')

    private val VALID_K_WINDOWS = setOf(4, 8, 16, 24, 32, 48, 64, 96, 128, 160, 200, 256, 512)
    private val VALID_M_WINDOWS = setOf(1, 2)

    /** 保守已知模型族前缀表（按前缀长降序排列，最具体匹配优先）。 */
    private val FAMILY_PREFIX_WINDOWS: List<Pair<String, Int>> = listOf(
        "gpt-4.1" to 1_000_000, "gpt-5" to 1_000_000, "gemini-" to 1_000_000, "deepseek-v4" to 1_000_000,
        "claude-" to 200_000,
        "gpt-4o" to 131_072, "gpt-4-turbo" to 131_072, "o1" to 131_072, "o3" to 131_072, "o4" to 131_072,
        "llama-3.1" to 131_072, "llama-3.2" to 131_072, "llama-3.3" to 131_072, "llama-4" to 131_072,
        "qwen3" to 131_072, "qwen-3" to 131_072, "qwen2.5" to 131_072, "qwen-2.5" to 131_072,
        "kimi-k2" to 131_072, "kimi-k3" to 131_072, "glm-4.5" to 131_072, "glm-4.6" to 131_072,
        "minimax-m2" to 131_072, "minimax-m3" to 131_072, "grok-3" to 131_072, "grok-4" to 131_072,
        "deepseek-v3" to 65_536, "deepseek-r1" to 65_536, "deepseek-chat" to 65_536, "deepseek-reasoner" to 65_536,
        "mistral-small" to 32_768, "mixtral" to 32_768, "deepseek-v2" to 32_768, "grok-2" to 32_768,
        "gpt-4" to 8_192, "llama-3" to 8_192, "glm-4v" to 8_192,
    ).sortedByDescending { it.first.length }

    /** 解析模型已知上下文窗口（能力表 → 模型名显式窗口后缀 → 保守族表 → null）。 */
    fun resolve(config: ApiConfigValues): Int? = resolve(config.modelName)

    fun resolve(modelName: String): Int? {
        KnownModelCapabilityTable.lookup(modelName)?.contextWindow?.takeIf { it > 0 }?.let { return it }

        val normalized = modelName.trim().lowercase().substringAfterLast('/')
        if (normalized.isEmpty()) return null

        val suffixMatch = normalized.split(*MODEL_TOKEN_DELIMITERS).asReversed()
            .firstNotNullOfOrNull { token ->
                val match = WINDOW_TOKEN_REGEX.matchEntire(token) ?: return@firstNotNullOfOrNull null
                val num = match.groupValues[1].toIntOrNull() ?: return@firstNotNullOfOrNull null
                when (match.groupValues[2]) {
                    "k" -> if (num in VALID_K_WINDOWS) (if (num == 200) 200_000 else num * 1_024) else null
                    "m" -> if (num in VALID_M_WINDOWS) num * 1_000_000 else null
                    else -> null
                }
            }
        if (suffixMatch != null) return suffixMatch

        return FAMILY_PREFIX_WINDOWS.firstOrNull { (prefix, _) ->
            normalized.startsWith(prefix) &&
                (prefix.endsWith('-') || normalized.length == prefix.length || !normalized[prefix.length].isDigit())
        }?.second
    }

    /** 按最近 ≤ 3 条带音频附件的历史消息估算音频开销（仅 `config.audioInputEnabled` 时计入）。 */
    fun estimateAudioAttachmentOverheadTokens(
        messages: List<MessageEntity>,
        config: ApiConfigValues,
    ): Int {
        if (!config.audioInputEnabled || messages.isEmpty()) return 0
        val audioCount = messages.asReversed().asSequence()
            .filter { it.audioRelativePath != null }.take(MAX_AUDIO_ATTACHMENTS_ESTIMATE).count()
        return audioCount * AUDIO_ATTACHMENT_ESTIMATE_TOKENS
    }

    /** 阶段 1 加载前轻量非历史开销估算（零 IO）：系统基线 + 工具 + 表情 + 音频附件 + 角色固定设定文本。 */
    fun estimatePreLoadOverheadTokens(
        character: CharacterEntity,
        settings: AppSettings,
        config: ApiConfigValues,
        recentMessages: List<MessageEntity> = emptyList(),
    ): Int {
        var total = BASE_SYSTEM_OVERHEAD_TOKENS
        if (config.toolCallingEnabled) total += TOOLS_OVERHEAD_TOKENS
        if (settings.characterCanSendStickersEnabled) total += STICKER_OVERHEAD_TOKENS
        total += estimateAudioAttachmentOverheadTokens(recentMessages, config)
        total += TokenEstimator.estimate(character.memorySummary)
        total += TokenEstimator.estimate(character.systemPrompt)
        total += TokenEstimator.estimate(character.personalityDescription)
        total += TokenEstimator.estimate(character.backstory)
        total += TokenEstimator.estimate(character.exampleDialogues)
        return total
    }

    /** 阶段 2 装配后实测总请求 token 估算：消息（含图片）+ 每份音频 1,500 + 工具 schema 近似（320/个）。 */
    fun estimateTotalRequestTokens(
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto> = emptyList(),
    ): Int {
        val baseTokens = ImageTokenEstimator.estimateMessages(messages).tokens
        val audioParts = messages.sumOf { msg ->
            msg.contentParts?.count { it is ChatContentPart.InputAudio } ?: 0
        }
        val audioExtra = audioParts * (AUDIO_ATTACHMENT_ESTIMATE_TOKENS - ImageTokenEstimator.DEFAULT_AUDIO_TOKENS).coerceAtLeast(0)
        return baseTokens + audioExtra + tools.size * TOKENS_PER_TOOL_SCHEMA
    }

    /** 后验 85% 硬安全阀判定：已知上下文窗口且总估算 ≥ `knownContextLength * 0.85` 时返回 true。 */
    fun exceedsHardSafetyLimit(
        messages: List<ChatMessageDto>,
        tools: List<ToolDefinitionDto>,
        knownContextLength: Int?,
    ): Boolean {
        if (knownContextLength == null || knownContextLength <= 0) return false
        return estimateTotalRequestTokens(messages, tools) >= (knownContextLength * HARD_CONTEXT_SAFETY_RATIO).toInt()
    }
}
