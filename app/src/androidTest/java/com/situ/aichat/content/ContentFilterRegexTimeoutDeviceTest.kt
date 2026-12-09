package com.situ.aichat.content

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 性能卷一 · T3 真机/模拟器 Android ART (ICU4C) 正则超时实测：
 * JVM 单测走 OpenJDK `java.util.regex`，真机走 Android `libcore` + native ICU4C（`Matcher.reset` 会调
 * `toString()` 绕过 `CharSequence.get`）。本测试直接在真实 ART 运行时硬验 [RegexTimeoutGuard] 的有界池 +
 * 模式熔断防护，确认灾难回溯不会在真机冻结聊天投递、后台恢复或设置页主线程测试按钮。
 */
@RunWith(AndroidJUnit4::class)
class ContentFilterRegexTimeoutDeviceTest {

    @Before
    fun setUp() = RegexTimeoutGuard.resetForTest()

    @After
    fun tearDown() = RegexTimeoutGuard.resetForTest()

    private fun enabledRule(pattern: String, mode: FilterMode = FilterMode.REMOVE) = ContentFilterRule(
        id = "device-rule-$pattern",
        name = "自定义规则",
        pattern = pattern,
        isEnabled = true,
        isPreset = false,
        mode = mode,
        replacement = "",
    )

    @Test
    fun androidArt_catastrophicBacktracking_returnsOriginalWithin500ms_andFollowingNormalRuleStillWorks() {
        val evilInput = "a".repeat(32) + "! [REMOVE_ME]"
        val evilRule = enabledRule(pattern = "(a+)+b")
        val normalRule = enabledRule(pattern = """\s*\[REMOVE_ME\]""")

        val startMs = System.nanoTime() / 1_000_000L
        val output = ContentFilterService.applyFilters(evilInput, listOf(evilRule, normalRule))
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs
        Log.i("RegexDeviceTest", "(a+)+b + normalRule elapsed=${elapsedMs}ms")

        assertEquals("a".repeat(32) + "!", output)
        assertTrue("Android ART/ICU 下病态规则必须在 500ms 内超时放行，实际=${elapsedMs}ms", elapsedMs < 500L)

        // 第二次遇到同病态模式应命中熔断瞬间放行（不再耗时 150ms 或消耗新线程）
        val t2 = System.nanoTime() / 1_000_000L
        val secondOut = ContentFilterService.applyFilters(evilInput, listOf(evilRule))
        val secondMs = System.nanoTime() / 1_000_000L - t2
        assertEquals(evilInput, secondOut)
        assertTrue("熔断后二次进入应 < 30ms，实际=${secondMs}ms", secondMs < 30L)
    }

    @Test
    fun androidArt_testFilter_nestedDotStarBacktracking_returnsOriginalWithin500ms() {
        val evilInput = "a".repeat(30) + "!"
        val startMs = System.nanoTime() / 1_000_000L
        val output = ContentFilterService.testFilter(evilInput, "^(.*a){20}b$", FilterMode.REMOVE, "")
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs
        Log.i("RegexDeviceTest", "testFilter ^(.*a){20}b$ elapsed=${elapsedMs}ms")

        assertEquals(evilInput, output)
        assertTrue("Android ART/ICU 下 testFilter 必须在 500ms 内中止，实际=${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun androidArt_presetsAndGroupReplacement_remainByteForByteExact() {
        val allPresets = ContentFilterService.defaultPresetRules().map { it.copy(isEnabled = true) }
        val input = "<think>内心独白</think># 标题\n__强调__ *挥手* 开心😊😊😊\n---\n结尾"
        assertEquals("标题\n强调  开心\n\n结尾", ContentFilterService.applyFilters(input, allPresets))
        assertEquals("值=<ok>", ContentFilterService.testFilter("值=[ok]", """\[(\w+)\]""", FilterMode.REPLACE, "<\$1>"))
    }
}
