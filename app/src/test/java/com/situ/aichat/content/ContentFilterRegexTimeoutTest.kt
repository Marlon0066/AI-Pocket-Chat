package com.situ.aichat.content

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 性能卷一 · T1-1（E1, E2）：[RegexTimeoutGuard] 与 [ContentFilterService] 防灾难回溯超时与异常兜底。
 *
 * 断言直接反推图纸 §3.1 / §5 E1-E2 规格：
 * - 病态回溯正则 `(a+)+b` 对 `"a".repeat(32) + "!"` 在 `applyFilters` 与 `testFilter` 均于 `< 500ms` 内返回原文；
 * - 非法模板 `$9` / 裸 `$` 兜底返回原文不崩；
 * - 5 条预设与正常自定义规则（含 `$1` 组引用替换）输出逐字节等价；
 * - Android ART/ICU 有界守护池通路：超时迅速返回原文、同模式触发熔断 0ms 放行、其他正常规则不受阻、满池拒绝安全回退原文。
 */
class ContentFilterRegexTimeoutTest {

    @After
    fun tearDown() = RegexTimeoutGuard.resetForTest()

    private fun enabledRule(
        pattern: String,
        mode: FilterMode = FilterMode.REMOVE,
        replacement: String = "",
    ) = ContentFilterRule(
        id = "custom-timeout-$pattern",
        name = "自定义规则",
        pattern = pattern,
        isEnabled = true,
        isPreset = false,
        mode = mode,
        replacement = replacement,
    )

    @Test
    fun `applyFilters 对灾难性回溯正则在 500ms 内超时放行原文`() {
        val evilInput = "a".repeat(32) + "!"
        val evilRule = enabledRule(pattern = "(a+)+b", mode = FilterMode.REMOVE)

        val startMs = System.nanoTime() / 1_000_000L
        val output = ContentFilterService.applyFilters(evilInput, listOf(evilRule))
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs

        assertEquals("超时应放行原文", evilInput, output)
        assertTrue("应在 500ms 内中止，实际耗时=${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun `applyFilters 病态规则超时后不影响后续正常规则继续执行`() {
        val evilInput = "a".repeat(32) + "! [REMOVE_ME]"
        val evilRule = enabledRule(pattern = "(a+)+b", mode = FilterMode.REMOVE)
        val normalRule = enabledRule(pattern = """\s*\[REMOVE_ME\]""", mode = FilterMode.REMOVE)

        val startMs = System.nanoTime() / 1_000_000L
        val output = ContentFilterService.applyFilters(evilInput, listOf(evilRule, normalRule))
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs

        assertEquals("a".repeat(32) + "!", output)
        assertTrue("总耗时应 < 500ms，实际=${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun `testFilter 对灾难性回溯正则在 500ms 内超时放行原文`() {
        val evilInput = "a".repeat(32) + "!"

        val startRemoveMs = System.nanoTime() / 1_000_000L
        val removed = ContentFilterService.testFilter(evilInput, "(a+)+b", FilterMode.REMOVE, "")
        val removeElapsedMs = System.nanoTime() / 1_000_000L - startRemoveMs

        assertEquals(evilInput, removed)
        assertTrue("REMOVE 模式应在 500ms 内中止，实际=${removeElapsedMs}ms", removeElapsedMs < 500L)

        val startReplaceMs = System.nanoTime() / 1_000_000L
        val replaced = ContentFilterService.testFilter(evilInput, "(a+)+b", FilterMode.REPLACE, "X")
        val replaceElapsedMs = System.nanoTime() / 1_000_000L - startReplaceMs

        assertEquals(evilInput, replaced)
        assertTrue("REPLACE 模式应在 500ms 内中止，实际=${replaceElapsedMs}ms", replaceElapsedMs < 500L)
    }

    @Test
    fun `非法替换模板越界组引用与裸美元符均兜底返回原文`() {
        val input = "你好世界"
        val outOfBounds = enabledRule(pattern = "(你好)", mode = FilterMode.REPLACE, replacement = "\$9")
        val bareDollar = enabledRule(pattern = "你好", mode = FilterMode.REPLACE, replacement = "价\$")

        assertEquals(input, ContentFilterService.applyFilters(input, listOf(outOfBounds)))
        assertEquals(input, ContentFilterService.applyFilters(input, listOf(bareDollar)))
        assertEquals(input, ContentFilterService.testFilter(input, "(你好)", FilterMode.REPLACE, "\$9"))
        assertEquals(input, ContentFilterService.testFilter(input, "你好", FilterMode.REPLACE, "价\$"))
    }

    @Test
    fun `RegexTimeoutGuard 对真实灾难回溯确实触发超时熔断而非引擎提前跳过`() {
        // JDK 21 对简单 `(a+)+b` 有 memoization 优化，但对 `^(.*a){20}b$` 与反向引用回溯无法跳过；
        // 不中断将耗时数十秒以上，借此硬证 DeadlineCharSequence 的超时熔断确已生效（防引擎短路假绿）。
        val evilRegex = Regex("^(.*a){20}b$")
        val evilInput = "a".repeat(30) + "!"

        val startMs = System.nanoTime() / 1_000_000L
        val output = RegexTimeoutGuard.replace(evilRegex, evilInput, "", timeoutMs = 40L)
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs

        assertEquals("超时应放行原文", evilInput, output)
        assertTrue("应真正达到 40ms 预算再熔断（防引擎短路假绿），实际=${elapsedMs}ms", elapsedMs >= 35L)
        assertTrue("应在 400ms 内迅速中止，实际=${elapsedMs}ms", elapsedMs < 400L)

        // 同时经 ContentFilterService 默认 150ms 入口验证：真实灾难回溯在 500ms 内放行原文。
        val defaultStartMs = System.nanoTime() / 1_000_000L
        val defaultOut = ContentFilterService.applyFilters(evilInput, listOf(enabledRule("^(.*a){20}b$")))
        val defaultElapsedMs = System.nanoTime() / 1_000_000L - defaultStartMs
        assertEquals(evilInput, defaultOut)
        assertTrue("默认 150ms 预算下应 >=120ms 且 <500ms，实际=${defaultElapsedMs}ms", defaultElapsedMs in 120L..499L)
    }

    @Test
    fun `全部五条预设与正常捕获组模板替换逐字节保持一致`() {
        val presetsById = ContentFilterService.defaultPresetRules().associateBy { it.id }
        fun enabled(id: String) = listOf(presetsById.getValue(id).copy(isEnabled = true))

        assertEquals("你好  世界", ContentFilterService.applyFilters("你好 *挥手* 世界", enabled(ContentFilterService.PRESET_ACTION_ID)))
        assertEquals("正文", ContentFilterService.applyFilters("<think>内心独白</think>正文", enabled(ContentFilterService.PRESET_THINKING_ID)))
        assertEquals("开心", ContentFilterService.applyFilters("开心😊😊😊", enabled(ContentFilterService.PRESET_EMOJI_ID)))
        assertEquals("上段\n\n下段", ContentFilterService.applyFilters("上段\n---\n下段", enabled(ContentFilterService.PRESET_SEPARATOR_ID)))
        assertEquals("标题\n加粗与强调", ContentFilterService.applyFilters("# 标题\n**加粗**与__强调__", enabled(ContentFilterService.PRESET_MARKDOWN_ID)))

        val allPresets = ContentFilterService.defaultPresetRules().map { it.copy(isEnabled = true) }
        val combinedInput = "<think>内心独白</think># 标题\n__强调__ *挥手* 开心😊😊😊\n---\n结尾"
        assertEquals("标题\n强调  开心\n\n结尾", ContentFilterService.applyFilters(combinedInput, allPresets))

        val groupRule = enabledRule(pattern = """\[(\w+)\]""", mode = FilterMode.REPLACE, replacement = "<\$1>")
        assertEquals("值=<ok>", ContentFilterService.applyFilters("值=[ok]", listOf(groupRule)))
        assertEquals("值=<ok>", ContentFilterService.testFilter("值=[ok]", """\[(\w+)\]""", FilterMode.REPLACE, "<\$1>"))
    }

    @Test
    fun `Android ART 有界池通路_超时即返原文并熔断同模式_正常规则不受阻且满池拒绝安全回退`() {
        val evilRegex = Regex("^(.*a){20}b$")
        val normalRegex = Regex("""\s*\[REMOVE_ME\]""")
        val evilInput = "a".repeat(30) + "! [REMOVE_ME]"
        val pool = ThreadPoolExecutor(0, 2, 5L, TimeUnit.SECONDS, SynchronousQueue())
        try {
            assertFalse(RegexTimeoutGuard.isPatternTrippedForTest(evilRegex))

            // 1) 首次病态正则超时 → 预算内返回原文并触发模式熔断
            val t0 = System.nanoTime() / 1_000_000L
            val firstOut = RegexTimeoutGuard.replaceWithBoundedPool(evilRegex, evilInput, "", budgetMs = 40L, executor = pool)
            val firstMs = System.nanoTime() / 1_000_000L - t0
            assertEquals(evilInput, firstOut)
            assertTrue("有界池应在 400ms 内超时放行，实际=${firstMs}ms", firstMs < 400L)
            assertTrue("超时后应记入模式熔断器", RegexTimeoutGuard.isPatternTrippedForTest(evilRegex))

            // 2) 同病态模式再次进入 → 命中熔断直接快速返回原文（不再占新线程）
            val t1 = System.nanoTime() / 1_000_000L
            val trippedOut = RegexTimeoutGuard.replaceWithBoundedPool(evilRegex, evilInput, "", budgetMs = 150L, executor = pool)
            val trippedMs = System.nanoTime() / 1_000_000L - t1
            assertEquals(evilInput, trippedOut)
            assertTrue("命中熔断应 < 30ms 秒返，实际=${trippedMs}ms", trippedMs < 30L)

            // 3) 熔断后相邻正常规则仍使用空闲槽位准确生效
            val normalOut = RegexTimeoutGuard.replaceWithBoundedPool(normalRegex, evilInput, "", budgetMs = 150L, executor = pool)
            assertEquals("a".repeat(30) + "!", normalOut)

            // 4) 池容量占满时新任务触发 RejectedExecutionException → 立即安全回退原文不抛异常
            val singlePool = ThreadPoolExecutor(0, 1, 5L, TimeUnit.SECONDS, SynchronousQueue())
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            try {
                singlePool.submit {
                    entered.countDown()
                    release.await(2, TimeUnit.SECONDS)
                }
                assertTrue(entered.await(2, TimeUnit.SECONDS))
                val rejectedOut = RegexTimeoutGuard.replaceWithBoundedPool(
                    Regex("abc"), "abc", "X", budgetMs = 150L, executor = singlePool,
                )
                assertEquals("满池拒绝应安全返回原文", "abc", rejectedOut)
            } finally {
                release.countDown()
                singlePool.shutdownNow()
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
