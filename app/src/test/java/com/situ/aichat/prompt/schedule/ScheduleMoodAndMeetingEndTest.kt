package com.situ.aichat.prompt.schedule

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.model.AffectField
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.MoodHistoryEntry
import com.situ.aichat.offline.OfflineMeetingService
import com.situ.aichat.story.StoryChatInfluenceBuilder
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * T1-6（卷一 §7 · E15）：日程当前心情与走向、故事最近情绪、线下见面结束日程心情优先走 `AffectField`，
 * 无场信号或平静区间时优雅回退既有 `lastMood*` / 默认常量。
 */
class ScheduleMoodAndMeetingEndTest {

    private val zone = ZoneOffset.UTC
    private val date: LocalDate = LocalDate.of(2026, 7, 13)
    private val dateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private val noonMillis = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L

    private fun charWith(
        field: AffectField = AffectField(),
        moodHistory: List<MoodHistoryEntry> = emptyList(),
        lastMoodEmoji: String = "",
        lastMoodText: String = "",
    ) = CharacterEntity(
        uuid = "c1",
        name = "夏晴子",
        creationDate = 0L,
        affectFieldJSON = GrowthJson.encode(field),
        moodHistoryJSON = if (moodHistory.isEmpty()) "" else GrowthJson.encodeMoodHistory(moodHistory),
        lastMoodEmoji = lastMoodEmoji,
        lastMoodText = lastMoodText,
    )

    private fun schedulePrompt(character: CharacterEntity): String {
        val svc = ScheduleGenerationService(mockk(relaxed = true), mockk(relaxed = true))
        val (_, userPrompt) = svc.buildPrompt(
            ScheduleGenerationRequest(
                character = character,
                dateMillis = dateMillis,
                zone = zone,
                yesterdayEvents = emptyList(),
                recentConversationSummary = null,
                otherCharacterSchedules = emptyList(),
                crossCharacterLevel = 0,
                isBackfill = false,
            ),
        )
        return userPrompt
    }

    @Test
    fun `日程当前心情_优先读AffectField_无场回退lastMood与未设定`() {
        val lowPrompt = schedulePrompt(
            charWith(
                field = AffectField(valence = -25, updatedAt = noonMillis),
                lastMoodEmoji = "😊",
                lastMoodText = "旧开心",
            ),
        )
        assertTrue("应优先输出情绪场短语：$lowPrompt", lowPrompt.contains("当前心情：心情低落"))
        assertTrue("低落场无历史时应回退走向行：$lowPrompt", lowPrompt.contains("最近心情走向：持续低落"))

        val fallbackLegacy = schedulePrompt(
            charWith(
                field = AffectField(updatedAt = 0L),
                lastMoodEmoji = "😊",
                lastMoodText = "旧开心",
            ),
        )
        assertTrue("无场信号时回退 lastMood*：$fallbackLegacy", fallbackLegacy.contains("当前心情：😊 旧开心"))

        val fresh = schedulePrompt(charWith())
        assertTrue("无场无旧心情回退未设定：$fresh", fresh.contains("当前心情：未设定"))
    }

    @Test
    fun `日程心情走向_兼容affect快照_48h单红或7天内未回暖含红持续低落_已回暖或超7天不误报`() {
        val singleRed48h = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:${noonMillis - 12 * hour}", timestamp = noonMillis - 12 * hour, colorName = "red"),
            ),
        )
        assertEquals(
            "最近心情走向：持续低落",
            ScheduleLivenessPromptSections.moodTrendLine(singleRed48h, noonMillis, zone),
        )

        // ① 7 天内 [最新 yellow (60h前), 前一条 red (100h前)] → 持续低落
        val recentYellowAfterRed = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:1", timestamp = noonMillis - 100 * hour, colorName = "red"),
                MoodHistoryEntry(id = "affect:2", timestamp = noonMillis - 60 * hour, colorName = "yellow"),
            ),
        )
        assertEquals(
            "最近心情走向：持续低落",
            ScheduleLivenessPromptSections.moodTrendLine(recentYellowAfterRed, noonMillis, zone),
        )

        // ② 7 天内 [最新 red (60h前), 前一条 red (100h前)] → 持续低落
        val recentDoubleRed = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:1", timestamp = noonMillis - 100 * hour, colorName = "red"),
                MoodHistoryEntry(id = "affect:2", timestamp = noonMillis - 60 * hour, colorName = "red"),
            ),
        )
        assertEquals(
            "最近心情走向：持续低落",
            ScheduleLivenessPromptSections.moodTrendLine(recentDoubleRed, noonMillis, zone),
        )

        // ③ 最新已回暖 [最新 green (60h前), 前一条 red (100h前)]（无有效场）→ null，绝不误报持续低落
        val recoveredGreenAfterRed = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:1", timestamp = noonMillis - 100 * hour, colorName = "red"),
                MoodHistoryEntry(id = "affect:2", timestamp = noonMillis - 60 * hour, colorName = "green"),
            ),
        )
        assertNull(ScheduleLivenessPromptSections.moodTrendLine(recoveredGreenAfterRed, noonMillis, zone))

        // ④ 超过 7 天 [最新 yellow (200h前), 前一条 red (240h前)] → null
        val staleOver7d = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:1", timestamp = noonMillis - 240 * hour, colorName = "red"),
                MoodHistoryEntry(id = "affect:2", timestamp = noonMillis - 200 * hour, colorName = "yellow"),
            ),
        )
        assertNull(ScheduleLivenessPromptSections.moodTrendLine(staleOver7d, noonMillis, zone))

        // 超过 48h 的单条 red 快照且无有效场 → 不误判持续低落
        val staleSingleRed = charWith(
            moodHistory = listOf(
                MoodHistoryEntry(id = "affect:stale", timestamp = noonMillis - 72 * hour, colorName = "red"),
            ),
        )
        assertNull(ScheduleLivenessPromptSections.moodTrendLine(staleSingleRed, noonMillis, zone))

        // 无足够历史时，有效正场回退 moodTrendFallback
        val positiveField = charWith(field = AffectField(valence = 25, updatedAt = noonMillis))
        assertEquals(
            "最近心情走向：不错",
            ScheduleLivenessPromptSections.moodTrendLine(positiveField, noonMillis, zone),
        )
    }

    @Test
    fun `故事最近情绪_优先读AffectField_无场回退lastMood`() {
        val withField = charWith(
            field = AffectField(valence = -45, updatedAt = noonMillis),
            lastMoodEmoji = "😊",
            lastMoodText = "旧开心",
        )
        assertEquals("情绪很低落", StoryChatInfluenceBuilder.Helpers.resolvedMoodSummary(withField, noonMillis, zone))

        val legacy = charWith(
            field = AffectField(updatedAt = 0L),
            lastMoodEmoji = "😊",
            lastMoodText = "开心",
        )
        assertEquals("😊 开心", StoryChatInfluenceBuilder.Helpers.resolvedMoodSummary(legacy, noonMillis, zone))

        assertEquals("未记录", StoryChatInfluenceBuilder.Helpers.resolvedMoodSummary(charWith(), noonMillis, zone))
    }

    @Test
    fun `E15_见面结束心情_低落走有些沉重_平静回退满足_正效价走开心`() {
        val low = charWith(field = AffectField(valence = -25, updatedAt = noonMillis))
        assertEquals("😔" to "有些沉重", OfflineMeetingService.resolveEndMood(low, noonMillis, zone))

        val mildLow = charWith(field = AffectField(valence = -15, updatedAt = noonMillis))
        assertEquals("😕" to "有点低落", OfflineMeetingService.resolveEndMood(mildLow, noonMillis, zone))

        val happy = charWith(field = AffectField(valence = 25, updatedAt = noonMillis))
        assertEquals("😊" to "开心", OfflineMeetingService.resolveEndMood(happy, noonMillis, zone))

        // E15：平静场且 lastMood* 为空 → 回退「😌 满足」
        val calm = charWith(field = AffectField(valence = 0, updatedAt = noonMillis))
        assertEquals("😌" to "满足", OfflineMeetingService.resolveEndMood(calm, noonMillis, zone))

        // 平静场且老角色残留 lastMood* → 向下兼容
        val calmLegacy = charWith(
            field = AffectField(valence = 0, updatedAt = noonMillis),
            lastMoodEmoji = "🥰",
            lastMoodText = "甜",
        )
        assertEquals("🥰" to "甜", OfflineMeetingService.resolveEndMood(calmLegacy, noonMillis, zone))

        assertEquals("😌" to "满足", OfflineMeetingService.resolveEndMood(null, noonMillis, zone))
    }
}
