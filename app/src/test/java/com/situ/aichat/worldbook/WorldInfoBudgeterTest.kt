package com.situ.aichat.worldbook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * T1-6（卷二 §3.3）：世界书常驻（constant==true）与触发型（constant==false）分桶拆分单测。
 * 验证 [WorldInfoBudgeter.assembleSplitBuckets]、[WorldInfoActivator.activate] 填充拆分字段且原全量字段不变，
 * 以及 [WorldInfoActivationResult.effectiveDynamicBefore]/[effectiveDynamicAfter] 兼容旧构造。
 */
class WorldInfoBudgeterTest {

    @Test
    fun assembleSplitBuckets_separatesConstantAndDynamicPreservingOrder() {
        val book = wbBook("b1")
        val kept = listOf(
            ActivatedCandidate(wbEntry("c0a", position = 0, constant = true, order = 10, content = "常驻前1"), book, 0, false),
            ActivatedCandidate(wbEntry("d0", position = 0, constant = false, order = 20, content = "触发前1"), book, 1, false),
            ActivatedCandidate(wbEntry("c0b", position = 0, constant = true, order = 30, content = "常驻前2"), book, 0, false),
            ActivatedCandidate(wbEntry("c1", position = 1, constant = true, order = 5, content = "常驻后1"), book, 0, false),
            ActivatedCandidate(wbEntry("d5", position = 5, constant = false, order = 15, content = "触发后1"), book, 1, false),
            ActivatedCandidate(wbEntry("d6", position = 6, constant = false, order = 25, content = "触发后2"), book, 1, false),
            ActivatedCandidate(wbEntry("s2", position = 2, constant = true, order = 1, content = "后置忽略"), book, 0, false),
        )

        val split = WorldInfoBudgeter.assembleSplitBuckets(kept, WorldInfoInsertionStrategy.CHARACTER_FIRST)
        assertEquals("常驻前1\n常驻前2", split.constantBefore)
        assertEquals("触发前1", split.dynamicBefore)
        assertEquals("常驻后1", split.constantAfter)
        assertEquals("触发后1\n触发后2", split.dynamicAfter)

        // 原全量桶保持原顺序逐字节不变
        val (before, after, suffix) = WorldInfoBudgeter.assembleBuckets(kept, WorldInfoInsertionStrategy.CHARACTER_FIRST)
        assertEquals("常驻前1\n触发前1\n常驻前2", before)
        assertEquals("常驻后1\n触发后1\n触发后2", after)
        assertEquals("后置忽略", suffix)
    }

    @Test
    fun activator_populatesSplitFieldsAlongsideLegacyMergedFields() {
        val entries = listOf(
            wbEntry("constBefore", position = 0, constant = true, content = "世界观常驻前"),
            wbEntry("dynBefore", position = 0, constant = false, keys = listOf("雾港"), content = "雾港触发前"),
            wbEntry("constAfter", position = 1, constant = true, content = "世界观常驻后"),
            wbEntry("dynAfter", position = 1, constant = false, keys = listOf("雾港"), content = "雾港触发后"),
        )
        val result = activate(wbInput(entries, listOf("去雾港看看")))
        assertEquals("世界观常驻前", result.constantBefore)
        assertEquals("雾港触发前", result.dynamicBefore)
        assertEquals("世界观常驻后", result.constantAfter)
        assertEquals("雾港触发后", result.dynamicAfter)
        assertEquals("世界观常驻前\n雾港触发前", result.before)
        assertEquals("世界观常驻后\n雾港触发后", result.after)
        assertEquals("雾港触发前", result.effectiveDynamicBefore)
        assertEquals("雾港触发后", result.effectiveDynamicAfter)
    }

    @Test
    fun legacyConstructorWithoutSplitFields_fallsBackEffectiveDynamicToMerged() {
        val legacy = WorldInfoActivationResult(
            before = "旧前桶",
            after = "旧后桶",
            suffix = "",
            atDepth = emptyList(),
            newTimedStates = emptyList(),
            expiredTimedStates = emptyList(),
            diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
        )
        assertFalse(legacy.isEmpty)
        assertEquals("", legacy.constantBefore)
        assertEquals("", legacy.constantAfter)
        assertEquals("旧前桶", legacy.effectiveDynamicBefore)
        assertEquals("旧后桶", legacy.effectiveDynamicAfter)
    }

    @Test
    fun constantOnlyResult_effectiveDynamicStaysEmpty() {
        val onlyConst = WorldInfoActivationResult(
            before = "仅常驻前",
            after = "仅常驻后",
            suffix = "",
            atDepth = emptyList(),
            newTimedStates = emptyList(),
            expiredTimedStates = emptyList(),
            diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
            constantBefore = "仅常驻前",
            constantAfter = "仅常驻后",
            dynamicBefore = "",
            dynamicAfter = "",
        )
        assertEquals("", onlyConst.effectiveDynamicBefore)
        assertEquals("", onlyConst.effectiveDynamicAfter)
    }

    @Test
    fun assembleSplitBuckets_routesVolatileConstantsToDynamicBuckets() {
        val book = wbBook("b1")
        val kept = listOf(
            ActivatedCandidate(wbEntry("pure0", position = 0, constant = true, order = 1, content = "纯常驻前"), book, 0, false),
            ActivatedCandidate(wbEntry("nowLower", position = 0, constant = true, order = 2, content = "此刻 {{now}}"), book, 0, false),
            ActivatedCandidate(wbEntry("nowUpper", position = 0, constant = true, order = 3, content = "大写 {{NOW}}"), book, 0, false),
            ActivatedCandidate(
                wbEntry("prob80", position = 0, constant = true, order = 4, useProbability = true, probability = 80, content = "随机前"),
                book, 0, false,
            ),
            ActivatedCandidate(
                wbEntry("probDisabled", position = 0, constant = true, order = 5, useProbability = false, probability = 80, content = "未开概率前"),
                book, 0, false,
            ),
            ActivatedCandidate(wbEntry("pure1", position = 1, constant = true, order = 1, content = "纯常驻后"), book, 0, false),
            ActivatedCandidate(wbEntry("delay2", position = 1, constant = true, order = 2, delay = 2, content = "延迟后"), book, 0, false),
            ActivatedCandidate(wbEntry("cool2", position = 1, constant = true, order = 3, cooldown = 2, content = "冷却后"), book, 0, false),
            ActivatedCandidate(wbEntry("sticky2", position = 1, constant = true, order = 4, sticky = 2, content = "粘滞后"), book, 0, false),
        )

        val split = WorldInfoBudgeter.assembleSplitBuckets(kept, WorldInfoInsertionStrategy.CHARACTER_FIRST)
        assertEquals("纯常驻前\n未开概率前", split.constantBefore)
        assertEquals("此刻 {{now}}\n大写 {{NOW}}\n随机前", split.dynamicBefore)
        assertEquals("纯常驻后", split.constantAfter)
        assertEquals("延迟后\n冷却后\n粘滞后", split.dynamicAfter)
    }
}
