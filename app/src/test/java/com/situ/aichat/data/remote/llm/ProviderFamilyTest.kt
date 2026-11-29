package com.situ.aichat.data.remote.llm

import com.situ.aichat.data.model.ApiProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（时间感知四期·图纸一 §3.1 / §3.2b）：白名单判例表 + 会话头选择。
 * 判例逐条取自图纸 §3.1「判例（T1 必测）」，期望从规格独立写出。
 */
class ProviderFamilyTest {

    private fun cfg(type: ApiProviderType, model: String, baseUrl: String = "https://example.test/v1") =
        ApiConfigValues(providerType = type, apiKey = "k", baseUrl = baseUrl, modelName = model)

    private val compat = ApiProviderType.OPENAI_COMPATIBLE
    private val openRouter = ApiProviderType.OPENROUTER

    @Test
    fun `白名单判例_原位生效的模型族为true`() {
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(compat, "deepseek-v4-flash")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "deepseek/deepseek-v4-flash:free")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "z-ai/glm-4.6")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "x-ai/grok-4")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "moonshotai/kimi-k2")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(compat, "gpt-5")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "openai/gpt-4o")))
        assertTrue(ProviderFamily.keepsSystemInPlace(cfg(compat, "o3-mini")))
        assertTrue("DEEPSEEK 服务商恒不改写", ProviderFamily.keepsSystemInPlace(cfg(ApiProviderType.DEEPSEEK, "whatever")))
    }

    @Test
    fun `非白名单判例_为false`() {
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(compat, "gpt-oss-120b")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(openRouter, "anthropic/claude-sonnet-4-5")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(ApiProviderType.ANTHROPIC, "claude-sonnet-4-5")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(ApiProviderType.GEMINI, "gemini-2.5-pro")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(compat, "qwen3-max")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(compat, "qwen3.5-plus")))
        assertFalse(ProviderFamily.keepsSystemInPlace(cfg(ApiProviderType.MINIMAX, "MiniMax-M2")))
        assertFalse("GEMINI 服务商配 deepseek 模型名的怪配置仍改写", ProviderFamily.keepsSystemInPlace(cfg(ApiProviderType.GEMINI, "deepseek-v4-flash")))
        assertFalse("空模型名认不出 → 改写", ProviderFamily.keepsSystemInPlace(cfg(compat, "")))
    }

    @Test
    fun `会话头_sessionKey为null或空白_不加任何头`() {
        val c = cfg(openRouter, "x", "https://openrouter.ai/api/v1")
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(c, null))
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(c, ""))
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(c, "   "))
    }

    @Test
    fun `会话头_OpenRouter服务商或host_加x-session-id`() {
        assertEquals(
            mapOf("x-session-id" to "apc-abc"),
            ProviderFamily.sessionHeaders(cfg(openRouter, "x", "https://proxy.example/v1"), "abc"),
        )
        assertEquals(
            "自定义 OPENAI_COMPATIBLE 指向 openrouter.ai 也认",
            mapOf("x-session-id" to "apc-abc"),
            ProviderFamily.sessionHeaders(cfg(compat, "x", "https://OpenRouter.ai/api/v1"), " abc "),
        )
    }

    @Test
    fun `会话头_api点x点ai_加x-grok-conv-id`() {
        assertEquals(
            mapOf("x-grok-conv-id" to "apc-uuid-1"),
            ProviderFamily.sessionHeaders(cfg(compat, "grok-4", "https://api.x.ai/v1"), "uuid-1"),
        )
    }

    @Test
    fun `会话头_其他host_空表`() {
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(cfg(compat, "gpt-5", "https://api.openai.com/v1"), "abc"))
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(cfg(ApiProviderType.DEEPSEEK, "d", "https://api.deepseek.com/v1"), "abc"))
        assertEquals(emptyMap<String, String>(), ProviderFamily.sessionHeaders(cfg(compat, "x", "not a url ::"), "abc"))
    }

    @Test
    fun `会话头_超长key截到256字`() {
        val longKey = "k".repeat(400)
        val v = ProviderFamily.sessionHeaders(cfg(openRouter, "x"), longKey).getValue("x-session-id")
        assertEquals(256, v.length)
        assertEquals("apc-" + "k".repeat(252), v)
    }

    @Test
    fun `自动缓存与协议层门控矩阵_卷二E14`() {
        // 1. OpenRouter + Claude：App 注入显式断点 → supportsOpenRouterCacheControl=true, cachesPromptAutomatically=true
        val orClaude = cfg(openRouter, "anthropic/claude-sonnet-4-5", "https://openrouter.ai/api/v1")
        assertTrue(ProviderFamily.supportsOpenRouterCacheControl(orClaude))
        assertTrue(ProviderFamily.cachesPromptAutomatically(orClaude))
        assertFalse(ProviderFamily.supportsOpenAiPromptCacheKey(orClaude))

        val compatOrClaude = cfg(compat, "  Claude-Opus-4 ", "https://OpenRouter.ai/api/v1")
        assertTrue(ProviderFamily.supportsOpenRouterCacheControl(compatOrClaude))
        assertTrue(ProviderFamily.cachesPromptAutomatically(compatOrClaude))

        // 2. OpenRouter + DeepSeek：不发 cache_control，但自动缓存为 true
        val orDeepSeek = cfg(openRouter, "deepseek/deepseek-v4-flash", "https://openrouter.ai/api/v1")
        assertFalse(ProviderFamily.supportsOpenRouterCacheControl(orDeepSeek))
        assertTrue(ProviderFamily.cachesPromptAutomatically(orDeepSeek))

        // 3. 直连 OpenAI：发 prompt_cache_key（截 64 字），不发 cache_control
        val directOpenAi = cfg(compat, "gpt-5", "https://api.openai.com/v1")
        assertTrue(ProviderFamily.supportsOpenAiPromptCacheKey(directOpenAi))
        assertFalse(ProviderFamily.supportsOpenRouterCacheControl(directOpenAi))
        assertEquals("apc-conv-1", ProviderFamily.openAiPromptCacheKey(directOpenAi, " conv-1 "))
        assertEquals(null, ProviderFamily.openAiPromptCacheKey(directOpenAi, null))
        assertEquals(null, ProviderFamily.openAiPromptCacheKey(directOpenAi, "   "))
        val capped = ProviderFamily.openAiPromptCacheKey(directOpenAi, "x".repeat(100))!!
        assertEquals(64, capped.length)
        assertEquals("apc-" + "x".repeat(60), capped)

        // 4. 第三方中转站：既不发 prompt_cache_key，也不发 cache_control；中转 Claude 仍报不支持自动缓存
        val relayOpenAi = cfg(compat, "gpt-5", "https://relay.example.com/v1")
        assertFalse(ProviderFamily.supportsOpenAiPromptCacheKey(relayOpenAi))
        assertEquals(null, ProviderFamily.openAiPromptCacheKey(relayOpenAi, "conv-1"))
        val relayClaude = cfg(compat, "  Claude-Opus-4 ", "https://relay.example.com/v1")
        assertFalse(ProviderFamily.supportsOpenRouterCacheControl(relayClaude))
        assertFalse(ProviderFamily.cachesPromptAutomatically(relayClaude))

        // 5. 直连 Anthropic：不发 cache_control，cachesPromptAutomatically=false
        val directAnthropic = cfg(ApiProviderType.ANTHROPIC, "claude-sonnet-4-5", "https://api.anthropic.com")
        assertFalse(ProviderFamily.supportsOpenRouterCacheControl(directAnthropic))
        assertFalse(ProviderFamily.supportsOpenAiPromptCacheKey(directAnthropic))
        assertFalse(ProviderFamily.cachesPromptAutomatically(directAnthropic))
        assertFalse("ANTHROPIC 服务商无论模型名", ProviderFamily.cachesPromptAutomatically(cfg(ApiProviderType.ANTHROPIC, "whatever")))

        // 其余主流服务商维持 true
        assertTrue(ProviderFamily.cachesPromptAutomatically(cfg(ApiProviderType.DEEPSEEK, "deepseek-v4-flash")))
        assertTrue(ProviderFamily.cachesPromptAutomatically(cfg(openRouter, "z-ai/glm-4.6")))
        assertTrue(ProviderFamily.cachesPromptAutomatically(cfg(ApiProviderType.GEMINI, "gemini-2.5-pro")))
        assertTrue(ProviderFamily.cachesPromptAutomatically(cfg(compat, "qwen3-max")))
        assertTrue(ProviderFamily.cachesPromptAutomatically(cfg(ApiProviderType.MINIMAX, "MiniMax-M2")))
        assertTrue("认不出按会缓存处理", ProviderFamily.cachesPromptAutomatically(cfg(compat, "")))
    }

    @Test
    fun `hostOf_小写并容错`() {
        assertEquals("api.x.ai", ProviderFamily.hostOf("  https://API.X.AI/v1 "))
        assertEquals("", ProviderFamily.hostOf("::::"))
    }
}
