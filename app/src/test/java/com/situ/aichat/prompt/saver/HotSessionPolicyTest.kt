package com.situ.aichat.prompt.saver

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1（热聊缓存冻结与闲时无损收口 §7 · E2/E3/E7）：
 * 从 §3.2 规格独立反推验证 `HotSessionPolicy` 全部开关矩阵、自适应预算、TTL 分档、闲置 ±1ms 边界与双护栏。
 */
class HotSessionPolicyTest {

    private fun config(
        provider: ApiProviderType = ApiProviderType.DEEPSEEK,
        baseUrl: String = "https://api.deepseek.com/v1",
        model: String = "deepseek-chat",
    ) = ApiConfigValues(
        providerType = provider,
        baseUrl = baseUrl,
        apiKey = "k",
        modelName = model,
    )

    private fun msg(id: String, content: String, ts: Long = 1000L) = MessageEntity(
        messageUUID = id,
        conversationUuid = "conv1",
        roleRaw = "user",
        content = content,
        timestamp = ts,
    )

    @Test
    fun `isEnabled_开关与模式矩阵`() {
        assertTrue(HotSessionPolicy.isEnabled(AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10), isInOfflineMode = false))
        assertFalse(HotSessionPolicy.isEnabled(AppSettings(cacheSaverEnabled = false, autoSummarizeInterval = 10), isInOfflineMode = false))
        assertFalse(HotSessionPolicy.isEnabled(AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 0), isInOfflineMode = false))
        assertFalse(HotSessionPolicy.isEnabled(AppSettings(cacheSaverEnabled = true, autoSummarizeInterval = 10), isInOfflineMode = true))
    }

    @Test
    fun `effectiveTokenBudget_默认80K与0_65自适应收敛及8K下限`() {
        val cfg = config()
        assertEquals(80_000, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = null))
        assertEquals(80_000, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = 0))
        assertEquals(80_000, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = -100))
        // 64K * 0.65 = 41,600
        assertEquals(41_600, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = 64_000))
        // 200K * 0.65 = 130,000 → 钳回 80,000 软上限
        assertEquals(80_000, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = 200_000))
        // 8K * 0.65 = 5,200 → 钳回 8,000 下限
        assertEquals(8_000, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = 8_000))
    }

    @Test
    fun `idleThresholdMillis_OpenRouterClaude8分钟_其余20分钟`() {
        val orClaude = config(
            provider = ApiProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "anthropic/claude-sonnet-4",
        )
        val orDeepSeek = config(
            provider = ApiProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "deepseek/deepseek-chat",
        )
        val openAi = config(
            provider = ApiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-4o",
        )
        assertEquals(8L * 60 * 1000, HotSessionPolicy.idleThresholdMillis(orClaude))
        assertEquals(20L * 60 * 1000, HotSessionPolicy.idleThresholdMillis(orDeepSeek))
        assertEquals(20L * 60 * 1000, HotSessionPolicy.idleThresholdMillis(openAi))
        assertEquals(20L * 60 * 1000, HotSessionPolicy.idleThresholdMillis(config()))
    }

    @Test
    fun `isIdleEligible_正负1毫秒边界与时钟回拨`() {
        val lastTs = 1_000_000L
        val shortTtl = 8L * 60 * 1000
        assertFalse(HotSessionPolicy.isIdleEligible(null, lastTs + shortTtl, shortTtl))
        assertFalse(HotSessionPolicy.isIdleEligible(lastTs, lastTs + shortTtl - 1L, shortTtl))
        assertTrue(HotSessionPolicy.isIdleEligible(lastTs, lastTs + shortTtl, shortTtl))
        assertTrue(HotSessionPolicy.isIdleEligible(lastTs, lastTs + shortTtl + 1L, shortTtl))
        // 时钟回拨：now < lastMessageDate 绝不触发
        assertFalse(HotSessionPolicy.isIdleEligible(lastTs, lastTs - 60_000L, shortTtl))
    }

    @Test
    fun `isOverBudget_80KToken与1200条双护栏精确边界`() {
        val cfg = config()
        // 1,199 条短消息（每条 1 token）不超限；1,200 条立即触发条数护栏
        val belowCount = List(1_199) { msg("m$it", "啊", ts = it.toLong()) }
        val atCount = List(1_200) { msg("m$it", "啊", ts = it.toLong()) }
        assertFalse(HotSessionPolicy.isOverBudget(belowCount, cfg))
        assertTrue(HotSessionPolicy.isOverBudget(atCount, cfg))

        // Token 护栏：中文每字 1 token；8 条 × 10,000 字 = 80,000 触顶，少 1 字 = 79,999 不触顶
        val tenK = "汉".repeat(10_000)
        val almostTenK = "汉".repeat(9_999)
        val belowTokens = List(7) { msg("t$it", tenK) } + msg("t7", almostTenK)
        val atTokens = List(8) { msg("t$it", tenK) }
        assertEquals(79_999, HotSessionPolicy.estimateHistoryTokens(belowTokens))
        assertEquals(80_000, HotSessionPolicy.estimateHistoryTokens(atTokens))
        assertFalse(HotSessionPolicy.isOverBudget(belowTokens, cfg))
        assertTrue(HotSessionPolicy.isOverBudget(atTokens, cfg))
    }

    @Test
    fun `estimateHistoryTokens_最近3张图按1500视觉Token估算_第4张更早图按摘要文本估算`() {
        val images = (1..4).map { i ->
            MessageEntity(
                messageUUID = "img-$i",
                conversationUuid = "conv1",
                roleRaw = "user",
                content = "[图片]",
                timestamp = i.toLong(),
                imageRelativePath = "/img/$i.jpg",
                mediaMemorySummary = "一只趴在窗台的橘猫",
            )
        }
        val tokens = HotSessionPolicy.estimateHistoryTokens(images)
        // 最近 3 张 = 3 * 1500 = 4500；最早 1 张退化文本「发送了一张图片：一只趴在窗台的橘猫」(17 字 ≈ 17 tokens)
        assertTrue("应大于 4500 且远小于 6000，实测 $tokens", tokens in 4510..4600)
    }

    @Test
    fun `T1_10_isOverBudget_计入overheadTokens在正负1Token边界精确触发`() {
        val cfg = config(model = "qwen2.5-32k")
        // 32_768 * 0.65 = 21_299
        assertEquals(21_299, HotSessionPolicy.effectiveTokenBudget(cfg, knownContextLength = 32_768))
        val history15k = listOf(msg("m1", "汉".repeat(15_000)))
        assertEquals(15_000, HotSessionPolicy.estimateHistoryTokens(history15k))

        // 15_000 + 6_298 = 21_298 < 21_299 → 不超限
        assertFalse(HotSessionPolicy.isOverBudget(history15k, cfg, knownContextLength = 32_768, overheadTokens = 6_298))
        // 15_000 + 6_299 = 21_299 ≥ 21_299 → 精确触发
        assertTrue(HotSessionPolicy.isOverBudget(history15k, cfg, knownContextLength = 32_768, overheadTokens = 6_299))
    }
}
