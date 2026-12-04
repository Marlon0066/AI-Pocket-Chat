package com.situ.aichat.ui.settings

import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.APIModelOption
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.ToolSupportLevel
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1：API 配置纯展示助手规格反推测试（覆盖 E1 / E5 / E7 / E8）。
 */
class ApiConfigDisplayHelpersTest {

    @Test
    fun `草稿四条件守卫_HTTPS大小写合法_HTTP明文阻断_缺项按序输出`() {
        val valid = ApiConfigFormDraft(
            provider = ApiProviderType.DEEPSEEK,
            baseUrl = "  HTTPS://api.deepseek.com/v1  ",
            model = "deepseek-chat",
            apiKey = "sk-test",
        )
        assertFalse(valid.isUrlInsecure())
        assertTrue(valid.canSave())
        assertTrue(valid.missingFieldLabels("模型名").isEmpty())

        val insecure = valid.copy(baseUrl = "http://api.deepseek.com/v1")
        assertTrue(insecure.isUrlInsecure())
        assertFalse(insecure.canSave())

        val blankUrl = valid.copy(baseUrl = "   ")
        assertFalse("空白 URL 不算明文不安全", blankUrl.isUrlInsecure())
        assertFalse(blankUrl.canSave())

        val allMissing = ApiConfigFormDraft(baseUrl = "", model = " ", apiKey = "")
        assertEquals(listOf("Base URL", "模型名", "API Key"), allMissing.missingFieldLabels("模型名"))
        assertFalse(allMissing.canSave())
    }

    @Test
    fun `模型目录过滤_中段忽略大小写命中_选中置顶_300条不截断`() {
        val items = (1..300).map { idx ->
            APIModelOption(
                id = "vendor/model-$idx",
                name = "Model Display $idx",
                subtitle = if (idx == 250) "Special Claude Subtitle" else null,
            )
        }

        // 空搜索不截断，且把精确匹配 selectedModelId（忽略大小写）置顶
        val allWithPin = filterApiModelCatalog("", items, selectedModelId = "VENDOR/MODEL-288")
        assertEquals(300, allWithPin.size)
        assertEquals("vendor/model-288", allWithPin.first().id)

        // 中段大小写不敏感匹配 id / name / subtitle
        val subHits = filterApiModelCatalog("claude", items)
        assertEquals(listOf("vendor/model-250"), subHits.map { it.id })

        val midHits = filterApiModelCatalog("model-29", items, selectedModelId = "vendor/model-295")
        assertTrue(midHits.size >= 11) // 29 + 290..299
        assertEquals("vendor/model-295", midHits.first().id)

        // 无命中返回空表
        assertTrue(filterApiModelCatalog("zzz-nonexistent", items).isEmpty())
    }

    @Test
    fun `能力标签解析与视觉标记_按固定顺序输出`() {
        val cfg = ApiConfigEntity(
            uuid = "u1",
            providerName = "OpenRouter",
            providerTypeRaw = ApiProviderType.OPENROUTER.raw,
            apiKeyId = "k1",
            baseURL = "https://openrouter.ai/api/v1",
            modelName = "anthropic/claude-sonnet-4-5",
            creationDate = 1L,
            detectedThinkingModelType = 1,
            detectedVisionSupport = 1,
            detectedAudioInputSupport = 1,
            detectedToolSupportLevelRaw = ToolSupportLevel.FULL.raw,
        )
        val tags = cfg.resolvedCapabilityTags()
        assertEquals(
            listOf(
                ApiCapabilityTag(R.string.api_capability_thinking, isVision = false),
                ApiCapabilityTag(R.string.api_capability_vision, isVision = true),
                ApiCapabilityTag(R.string.api_capability_audio, isVision = false),
                ApiCapabilityTag(R.string.api_capability_tool_full, isVision = false),
            ),
            tags,
        )

        val basicCfg = cfg.copy(
            detectedThinkingModelType = 0,
            detectedVisionSupport = 0,
            detectedAudioInputSupport = 0,
            detectedToolSupportLevelRaw = ToolSupportLevel.BASIC.raw,
        )
        assertEquals(
            listOf(ApiCapabilityTag(R.string.api_capability_tool_basic, isVision = false)),
            basicCfg.resolvedCapabilityTags(),
        )
    }

    @Test
    fun `静态已知模型表解析_未知返null_视觉项标true`() {
        assertNull(knownCapabilityTags("completely-unknown-custom-model-xyz"))
        val claudeTags = knownCapabilityTags("anthropic/claude-sonnet-4-5")
        assertNotNull(claudeTags)
        assertTrue(claudeTags!!.any { it.isVision && it.labelRes == R.string.api_capability_vision })
    }

    @Test
    fun `余额支持判定与低余额阈值10边界`() {
        assertTrue(ApiProviderType.DEEPSEEK.supportsBalance())
        assertTrue(ApiProviderType.OPENROUTER.supportsBalance())
        assertFalse(ApiProviderType.ANTHROPIC.supportsBalance())
        assertFalse(ApiProviderType.GEMINI.supportsBalance())
        assertFalse(ApiProviderType.MINIMAX.supportsBalance())
        assertFalse(ApiProviderType.OPENAI_COMPATIBLE.supportsBalance())

        assertTrue(ApiBalanceResult.DeepSeek(9.99).isLowBalance())
        assertFalse(ApiBalanceResult.DeepSeek(10.0).isLowBalance())
        assertTrue(ApiBalanceResult.OpenRouter(usage = 1.0, limit = 10.0, limitRemaining = 9.99).isLowBalance())
        assertFalse(ApiBalanceResult.OpenRouter(usage = 1.0, limit = 11.0, limitRemaining = 10.0).isLowBalance())
        assertFalse(ApiBalanceResult.OpenRouter(usage = 50.0, limit = null, limitRemaining = null).isLowBalance())
        assertFalse(ApiBalanceResult.Unsupported.isLowBalance())
        assertFalse(ApiBalanceResult.Failed.isLowBalance())
    }
}
