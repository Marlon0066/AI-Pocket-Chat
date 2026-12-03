package com.situ.aichat.ui.contextlog

import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 缓存命中率汇总纯函数 [cacheSummaryOf] 行为测试（供省钱卡 `CacheSaverCardState` 共用）。
 * 验证加权 `sum(hit)/sum(hit+miss)` 口径、过滤失败/无缓存条目、0% 仍渲染、roundToInt 取整。
 */
class ContextLogViewModelTest {

    private fun entry(
        id: Long,
        hit: Int = 0,
        miss: Int = 0,
        success: Boolean = true,
        source: String = LogSource.CHAT,
    ) = LogListRow(
        id = id, timestampMillis = 1_000 + id, characterName = "小雨", modelName = "deepseek-chat",
        isSuccess = success, source = source, messageCount = 3,
        cacheHitTokens = hit, cacheMissTokens = miss,
    )

    @Test
    fun 空表_无汇总() {
        assertNull(cacheSummaryOf(emptyList()))
    }

    @Test
    fun 全部无缓存数据_无汇总_卡隐身() {
        assertNull("无缓存数据时汇总为 null", cacheSummaryOf(listOf(entry(1), entry(2), entry(3))))
    }

    @Test
    fun 混合表_只计成功且有缓存的子集() {
        val entries = listOf(
            entry(1, hit = 80, miss = 20),
            entry(2, hit = 999, miss = 1, success = false),
            entry(3),
        )
        val summary = cacheSummaryOf(entries)
        assertEquals("只 1 条参与统计", 1, summary?.entryCount)
        assertEquals("命中率取自唯一有效条目 80/100", 80, summary?.ratePercent)
    }

    @Test
    fun 加权聚合_大请求权重更高_与逐条平均可区分() {
        val entries = listOf(entry(1, hit = 0, miss = 1000), entry(2, hit = 10, miss = 0))
        assertEquals("加权口径而非逐条平均", 1, cacheSummaryOf(entries)?.ratePercent)
    }

    @Test
    fun 加权聚合_九十比十与十比九十得五十() {
        val entries = listOf(entry(1, hit = 90, miss = 10), entry(2, hit = 10, miss = 90))
        val summary = cacheSummaryOf(entries)
        assertEquals(50, summary?.ratePercent)
        assertEquals(2, summary?.entryCount)
    }

    @Test
    fun 全未命中_显示0并且卡仍渲染() {
        val summary = cacheSummaryOf(listOf(entry(1, hit = 0, miss = 500)))
        assertEquals("卡要渲染", 1, summary?.entryCount)
        assertEquals(0, summary?.ratePercent)
    }

    @Test
    fun 全命中_显示100() {
        assertEquals(100, cacheSummaryOf(listOf(entry(1, hit = 500, miss = 0)))?.ratePercent)
    }

    @Test
    fun 取整为四舍五入() {
        assertEquals(67, cacheSummaryOf(listOf(entry(1, hit = 2, miss = 1)))?.ratePercent)
        assertEquals(33, cacheSummaryOf(listOf(entry(1, hit = 1, miss = 2)))?.ratePercent)
    }
}
