package com.situ.aichat.prompt.saver

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.FunctionDefinitionDto
import com.situ.aichat.data.remote.llm.FunctionParametersDto
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-10（卷一 §7 · E11）：[ModelContextWindowResolver] 全矩阵单测（能力表 → 显式窗口后缀 → 保守族表 → 未知 null）
 * 以及加载前开销估算与装配后 85% 安全阀估算。
 */
class ModelContextWindowResolverTest {

    private fun config(model: String, tools: Boolean = false, audio: Boolean = false) = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.example.com/v1",
        apiKey = "k",
        modelName = model,
        toolCallingEnabled = tools,
        audioInputEnabled = audio,
    )

    @Test
    fun resolve_capabilityTableThenExplicitSuffixThenFamilyPrefixThenNull() {
        // 1. 能力表（deepseek-v4-flash = 1_000_000）
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("deepseek-v4-flash")))
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("deepseek/deepseek-v4-pro")))

        // 2. 显式窗口后缀（k / m，不被参数量 8b 污染；取最后合法命中）
        assertEquals(16_384, ModelContextWindowResolver.resolve(config("custom-16k")))
        assertEquals(32_768, ModelContextWindowResolver.resolve(config("qwen2.5-32k")))
        assertEquals(65_536, ModelContextWindowResolver.resolve(config("my-model-64k")))
        assertEquals(131_072, ModelContextWindowResolver.resolve(config("llama-3-8b-128k")))
        assertEquals(200_000, ModelContextWindowResolver.resolve(config("custom-200k")))
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("vendor/my-model-1m")))
        assertEquals(2_000_000, ModelContextWindowResolver.resolve(config("vendor/my-model-2m")))
        // 复核 R1：相邻分隔符不互吞（取最后一个合法命中，前导非法如 2k 不吞后继合法 32k）
        assertEquals(131_072, ModelContextWindowResolver.resolve(config("model-8k-128k")))
        assertEquals(32_768, ModelContextWindowResolver.resolve(config("model-2k-32k")))
        // 参数量 8b 不算窗口，回退到 llama-3 族表 8_192
        assertEquals(8_192, ModelContextWindowResolver.resolve(config("meta-llama/llama-3-8b-instruct")))

        // 3. 保守族表（按前缀长降序，gpt-4o / gpt-4.1 / gpt-4-turbo 优先于裸 gpt-4）
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("openai/gpt-4.1-mini")))
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("gpt-5")))
        assertEquals(1_000_000, ModelContextWindowResolver.resolve(config("google/gemini-2.5-flash")))
        assertEquals(200_000, ModelContextWindowResolver.resolve(config("anthropic/claude-sonnet-4")))
        assertEquals(131_072, ModelContextWindowResolver.resolve(config("gpt-4o-mini")))
        assertEquals(131_072, ModelContextWindowResolver.resolve(config("gpt-4-turbo")))
        assertEquals(131_072, ModelContextWindowResolver.resolve(config("qwen2.5-72b-instruct")))
        assertEquals(65_536, ModelContextWindowResolver.resolve(config("deepseek-v3")))
        assertEquals(65_536, ModelContextWindowResolver.resolve(config("deepseek-chat")))
        assertEquals(32_768, ModelContextWindowResolver.resolve(config("mistral-small-latest")))
        assertEquals(8_192, ModelContextWindowResolver.resolve(config("gpt-4")))
        assertEquals(8_192, ModelContextWindowResolver.resolve(config("glm-4v")))

        // 4. 未知模型与数字串位防误配（llama-30b / qwen30b / gpt-40 / o10 绝不误命中短前缀）
        assertEquals(65_536, ModelContextWindowResolver.resolve(config("deepseek-v3p2")))
        assertNull(ModelContextWindowResolver.resolve(config("llama-30b")))
        assertNull(ModelContextWindowResolver.resolve(config("qwen30b-instruct")))
        assertNull(ModelContextWindowResolver.resolve(config("gpt-40-preview")))
        assertNull(ModelContextWindowResolver.resolve(config("o10-mini")))
        assertNull(ModelContextWindowResolver.resolve(config("unknown-private-endpoint")))
        assertNull(ModelContextWindowResolver.resolve(config("")))
    }

    @Test
    fun estimatePreLoadOverheadTokens_sumsBaseToolsStickersAudioAndCharacterText() {
        val character = CharacterEntity(
            uuid = "c1", name = "林晚", creationDate = 0L,
            memorySummary = "记".repeat(100),
            systemPrompt = "设".repeat(50),
            personalityDescription = "性".repeat(20),
            backstory = "背".repeat(30),
            exampleDialogues = "例".repeat(40),
        )
        val audioMsgs = (1..5).map { i ->
            MessageEntity(
                messageUUID = "m$i", conversationUuid = "conv1", roleRaw = "user", content = "语音",
                timestamp = i.toLong(), audioRelativePath = "/a/$i.wav",
            )
        }
        val baseOnly = ModelContextWindowResolver.estimatePreLoadOverheadTokens(
            character = CharacterEntity(uuid = "c0", name = "空", creationDate = 0L),
            settings = AppSettings(characterCanSendStickersEnabled = false),
            config = config("deepseek-v3", tools = false, audio = false),
        )
        assertEquals(ModelContextWindowResolver.BASE_SYSTEM_OVERHEAD_TOKENS, baseOnly)

        val full = ModelContextWindowResolver.estimatePreLoadOverheadTokens(
            character = character,
            settings = AppSettings(characterCanSendStickersEnabled = true),
            config = config("deepseek-v3", tools = true, audio = true),
            recentMessages = audioMsgs,
        )
        // 2500 + 2000 + 1250 + 3*1500 + (100+50+20+30+40) = 10490
        assertEquals(10_490, full)
    }

    @Test
    fun exceedsHardSafetyLimit_accountsForTextAudioAndToolsAt85PercentBoundary() {
        val dummyTool = ToolDefinitionDto(
            type = "function",
            function = FunctionDefinitionDto("t", "d", FunctionParametersDto("object", emptyMap())),
        )
        // 16K 窗（16_384）× 0.85 = 13_926
        val msgs = listOf(
            ChatMessageDto(role = "system", content = "汉".repeat(12_000)),
            ChatMessageDto(role = "user", contentParts = listOf(ChatContentPart.InputAudio("abc", "wav"))),
        )
        // 12_000 + 1_500 = 13_500 < 13_926（不超）；加 2 个 tool（+640 = 14_140 ≥ 13_926）触发安全阀
        assertEquals(13_500, ModelContextWindowResolver.estimateTotalRequestTokens(msgs, emptyList()))
        assertFalse(ModelContextWindowResolver.exceedsHardSafetyLimit(msgs, emptyList(), knownContextLength = 16_384))
        assertTrue(ModelContextWindowResolver.exceedsHardSafetyLimit(msgs, listOf(dummyTool, dummyTool), knownContextLength = 16_384))
        assertFalse(ModelContextWindowResolver.exceedsHardSafetyLimit(msgs, listOf(dummyTool, dummyTool), knownContextLength = null))
    }
}
