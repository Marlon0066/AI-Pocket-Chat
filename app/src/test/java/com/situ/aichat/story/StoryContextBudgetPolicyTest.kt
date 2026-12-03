package com.situ.aichat.story

import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MaxOutputLength
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmError
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-4（故事重构卷一 §7 · E4 / E5 / E14）：8,000 字长章充裕热窗上限、输出档、OpenRouter TTL 与 400 超长识别测试。
 */
class StoryContextBudgetPolicyTest {

    private fun cfg(
        model: String,
        provider: ApiProviderType = ApiProviderType.OPENAI_COMPATIBLE,
        baseUrl: String = "https://api.example.test/v1",
    ) = ApiConfigValues(
        providerType = provider,
        apiKey = "k",
        baseUrl = baseUrl,
        modelName = model,
    )

    @Test
    fun hotWindowSoftCap_matchesModelFamilyTiers() {
        assertEquals(160_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("google/gemini-2.5-pro")))
        assertEquals(150_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("openai/gpt-5")))
        assertEquals(150_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("gpt-4.1")))
        assertEquals(150_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("o3-mini")))
        assertEquals(150_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("o4-mini")))
        assertEquals(135_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("anthropic/claude-sonnet-4", ApiProviderType.OPENROUTER, "https://openrouter.ai/api/v1")))
        assertEquals(135_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("custom-model", ApiProviderType.ANTHROPIC)))
        assertEquals(120_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("deepseek-chat", ApiProviderType.DEEPSEEK)))
        assertEquals(120_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("gpt-4o")))
        assertEquals(120_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("glm-4.5")))
        assertEquals(120_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("kimi-k2")))
        assertEquals(120_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("unknown-modern-model")))
        assertEquals(22_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("qwen-32k")))
        assertEquals(45_000, StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("deepseek-64k")))
    }

    @Test
    fun tenChaptersOf8000Chars_fitsUnderDefault120kSoftCap() {
        val base = ChatMessageDto(role = "system", content = "设".repeat(2_500))
        val archiveBridge = ChatMessageDto(role = "user", content = "档".repeat(2_200))
        val bridgeChapter = ChatMessageDto(role = "assistant", content = "正".repeat(8_000))
        val messages = buildList {
            add(base)
            add(archiveBridge)
            add(bridgeChapter)
            repeat(9) {
                add(ChatMessageDto(role = "user", content = "走".repeat(200)))
                add(ChatMessageDto(role = "assistant", content = "文".repeat(8_000)))
            }
            add(ChatMessageDto(role = "user", content = "尾".repeat(300)))
        }
        val estimated = StoryContextBudgetPolicy.estimateMessagesTokens(messages)
        val cap = StoryContextBudgetPolicy.hotWindowSoftCapTokens(cfg("deepseek-v3"))
        assertTrue("10 章 × 8,000 字估算 $estimated 应低于默认充裕软上限 $cap", estimated < cap)
    }

    @Test
    fun creationMaxTokens_supports8000WordsAndThinkingMultiplierAndUserOverride() {
        assertEquals(6_000, StoryContextBudgetPolicy.creationMaxTokens(500, isThinkingModel = false))
        assertEquals(10_000, StoryContextBudgetPolicy.creationMaxTokens(1_500, isThinkingModel = false))
        assertEquals(14_000, StoryContextBudgetPolicy.creationMaxTokens(3_000, isThinkingModel = false))
        assertEquals(20_000, StoryContextBudgetPolicy.creationMaxTokens(5_000, isThinkingModel = false))
        assertEquals(28_000, StoryContextBudgetPolicy.creationMaxTokens(8_000, isThinkingModel = false))
        assertEquals(84_000, StoryContextBudgetPolicy.creationMaxTokens(8_000, isThinkingModel = true))
        assertEquals(8_000, StoryContextBudgetPolicy.creationMaxTokens(8_000, isThinkingModel = false, userMaxOutputLength = MaxOutputLength.LONG))
        assertEquals(24_000, StoryContextBudgetPolicy.creationMaxTokens(8_000, isThinkingModel = true, userMaxOutputLength = MaxOutputLength.LONG))
    }

    @Test
    fun resolveOpenRouterCacheMode_respectsProviderTtlAndClockRollback() {
        val openRouterClaude = cfg("anthropic/claude-sonnet-4", ApiProviderType.OPENROUTER, "https://openrouter.ai/api/v1")
        val deepSeek = cfg("deepseek-chat", ApiProviderType.DEEPSEEK, "https://api.deepseek.com")

        // 非 OpenRouter Claude 恒 DISABLED
        assertEquals(
            OpenRouterCacheControlMode.DISABLED,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(deepSeek, AppSettings.STORY_CLAUDE_CACHE_TTL_1H, 1000L, 2000L),
        )
        // 显式 off / 5m / 1h
        assertEquals(
            OpenRouterCacheControlMode.DISABLED,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "off", 1000L, 2000L),
        )
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_5M,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "5m", 1000L, 2000L),
        )
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_1H,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "1h", null, 2000L),
        )
        // auto：0..60min 连追 → 1h；超 60min / 首次 / 时钟回拨 → 5m
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_1H,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "auto", 10_000L, 10_000L + 3_600_000L),
        )
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_5M,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "auto", 10_000L, 10_000L + 3_600_001L),
        )
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_5M,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "auto", 10_000L, 9_999L),
        )
        assertEquals(
            OpenRouterCacheControlMode.EPHEMERAL_5M,
            StoryContextBudgetPolicy.resolveOpenRouterCacheMode(openRouterClaude, "auto", null, 10_000L),
        )
    }

    @Test
    fun isContextOverflowError_detectsOverflow400AndIgnoresOtherErrors() {
        assertTrue(StoryContextBudgetPolicy.isContextOverflowError(LlmError.Http(400, """{"error":{"code":"context_length_exceeded"}}""")))
        assertTrue(StoryContextBudgetPolicy.isContextOverflowError(LlmError.Http(413, "Input is too long for this model")))
        assertTrue(StoryContextBudgetPolicy.isContextOverflowError(LlmError.Http(422, "Prompt exceeds the maximum token limit")))
        assertFalse(StoryContextBudgetPolicy.isContextOverflowError(LlmError.Http(400, "invalid model name")))
        assertFalse(StoryContextBudgetPolicy.isContextOverflowError(LlmError.Http(500, "context_length_exceeded")))
        assertFalse(StoryContextBudgetPolicy.isContextOverflowError(IllegalStateException("context_length_exceeded")))
    }

    @Test
    fun effectiveArchiveInterval_clampsToRange3To30() {
        assertEquals(10, StoryContextBudgetPolicy.effectiveArchiveInterval(null, 10))
        assertEquals(3, StoryContextBudgetPolicy.effectiveArchiveInterval(1, 10))
        assertEquals(30, StoryContextBudgetPolicy.effectiveArchiveInterval(99, 10))
        assertEquals(15, StoryContextBudgetPolicy.effectiveArchiveInterval(15, 10))
    }
}
