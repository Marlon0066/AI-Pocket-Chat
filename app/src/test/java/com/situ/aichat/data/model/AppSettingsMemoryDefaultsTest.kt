package com.situ.aichat.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 记忆字数上限默认值 T1（2026-07-11 拍板·微图纸「记忆护栏自愈泄压与默认5000」G1）：
 * 默认 5000 为用户拍板锁定值——断言重新打字为字面量（不引用实现常量），实现改值必在此撞墙。
 * [AppSettings.DEFAULT_MEMORY_SUMMARY_MAX_LENGTH] 是 AppSettings 默认参与 SettingsRepository
 * 回退的单源，双保险第二针钉「默认参 == 单源常量」。
 */
class AppSettingsMemoryDefaultsTest {

    @Test
    fun `记忆字数上限默认值为5000_拍板锁定`() {
        assertEquals(5000, AppSettings().memorySummaryMaxLength)
    }

    @Test
    fun `默认参与单源常量一致`() {
        assertEquals(AppSettings.DEFAULT_MEMORY_SUMMARY_MAX_LENGTH, AppSettings().memorySummaryMaxLength)
    }

    // 2026-09-05 拍板（图纸「记忆设置页与触发判定小批」§7 T1-3）：窗口默认 20→30、新增可调总结间隔默认 30 分钟。
    // 同为「默认参 == 单源常量」双保险写法——SettingsRepository 的 DataStore 回退也读同一常量。

    @Test
    fun `短期记忆窗口默认值为30_拍板锁定`() {
        assertEquals(30, AppSettings().shortTermMemoryLength)
        assertEquals(AppSettings.DEFAULT_SHORT_TERM_MEMORY_LENGTH, AppSettings().shortTermMemoryLength)
    }

    @Test
    fun `两次总结最小间隔默认30分钟_拍板锁定`() {
        assertEquals(30, AppSettings().memorySummaryCooldownMinutes)
        assertEquals(AppSettings.DEFAULT_MEMORY_SUMMARY_COOLDOWN_MINUTES, AppSettings().memorySummaryCooldownMinutes)
    }

    @Test
    fun `卷二黄金默认值与单源常量一致`() {
        val s = AppSettings()
        assertEquals(true, s.progressiveCompressionEnabled)
        assertEquals(AppSettings.DEFAULT_PROGRESSIVE_COMPRESSION, s.progressiveCompressionEnabled)
        assertEquals(1500, s.meetingMemoryMaxLength)
        assertEquals(AppSettings.DEFAULT_MEETING_MEMORY_MAX_LENGTH, s.meetingMemoryMaxLength)
        assertEquals(25, s.growthAnalysisInterval)
        assertEquals(AppSettings.DEFAULT_GROWTH_ANALYSIS_INTERVAL, s.growthAnalysisInterval)
        assertEquals(150, s.growthLogMaxCount)
        assertEquals(AppSettings.DEFAULT_GROWTH_LOG_MAX_COUNT, s.growthLogMaxCount)
        assertEquals(21, s.interestCooldownDays)
        assertEquals(AppSettings.DEFAULT_INTEREST_COOLDOWN_DAYS, s.interestCooldownDays)
        assertEquals(200, s.moodHistoryMaxCount)
        assertEquals(AppSettings.DEFAULT_MOOD_HISTORY_MAX_COUNT, s.moodHistoryMaxCount)
        assertEquals(2, s.diaryCommentDelay)
        assertEquals(AppSettings.DEFAULT_DIARY_COMMENT_DELAY, s.diaryCommentDelay)
        assertEquals(true, s.momentAutoLikeEnabled)
        assertEquals(AppSettings.DEFAULT_MOMENT_AUTO_LIKE, s.momentAutoLikeEnabled)
        assertEquals(1, s.momentCommentDelay)
        assertEquals(AppSettings.DEFAULT_MOMENT_COMMENT_DELAY, s.momentCommentDelay)
        assertEquals(true, s.cacheSaverEnabled)
        assertEquals(AppSettings.DEFAULT_CACHE_SAVER, s.cacheSaverEnabled)
    }
}
