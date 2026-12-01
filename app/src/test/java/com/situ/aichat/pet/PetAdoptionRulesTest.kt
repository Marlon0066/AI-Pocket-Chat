package com.situ.aichat.pet

import com.situ.aichat.data.model.RelationshipQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 领养解锁条件（卷二放宽门槛）：陪伴 ≥ 3 天 && 消息 ≥ 50 条；overallPercent = 2 项等权平均；
 * 奇幻灵宠解锁：陪伴 ≥ 14 天 || 消息 ≥ 200 条 || trust ≥ 40。
 */
class PetAdoptionRulesTest {

    private val DAY = 86_400_000L
    private val NOW = 1_700_000_000_000L

    private fun rq(trust: Int = 10, fam: Int = 10, close: Int = 10) =
        RelationshipQuality(familiarity = fam, trust = trust, closeness = close)

    @Test fun `companion day creation-day counts as 1`() {
        assertEquals(1, PetAdoptionRules.companionDays(NOW, NOW))
    }

    @Test fun `companion days 2 days ago is 3`() {
        assertEquals(3, PetAdoptionRules.companionDays(NOW - 2 * DAY, NOW))
    }

    @Test fun `canAdopt true at exactly 3 days and 50 messages regardless of relationship stats`() {
        val r = PetAdoptionRules.evaluate(rq(trust = 0, fam = 0, close = 0), NOW - 2 * DAY, 50, NOW)
        assertTrue(r.canAdopt)
        assertEquals(3, r.progress.companionDays)
    }

    @Test fun `canAdopt false when companion days below 3`() {
        assertFalse(PetAdoptionRules.evaluate(rq(40, 35, 30), NOW - 1 * DAY, 50, NOW).canAdopt) // 2 天
    }

    @Test fun `canAdopt false when messages below 50`() {
        assertFalse(PetAdoptionRules.evaluate(rq(40, 35, 30), NOW - 2 * DAY, 49, NOW).canAdopt)
    }

    @Test fun `percents clamp and overall is two-metric equal-weight average`() {
        val p = AdoptionProgress(companionDays = 2, trust = 0, familiarity = 0, closeness = 0, messageCount = 25)
        assertEquals(2f / 3f, p.companionDaysPercent, 1e-4f)
        assertEquals(0.5f, p.messageCountPercent, 1e-4f)
        assertEquals((2f / 3f + 0.5f) / 2f, p.overallPercent, 1e-4f)
    }

    @Test fun `overall caps at 1 when both metrics exceed target`() {
        val p = AdoptionProgress(companionDays = 30, trust = 0, familiarity = 0, closeness = 0, messageCount = 500)
        assertEquals(1f, p.companionDaysPercent, 1e-4f)
        assertEquals(1f, p.messageCountPercent, 1e-4f)
        assertEquals(1f, p.overallPercent, 1e-4f)
    }

    @Test fun `overall is zero when no days and no messages`() {
        val p = AdoptionProgress(companionDays = 0, trust = 0, familiarity = 0, closeness = 0, messageCount = 0)
        assertEquals(0f, p.overallPercent, 1e-4f)
    }

    @Test fun `canChooseFantasySpecies unlocks on any one of 14 days, 200 messages, or trust 40`() {
        assertFalse(PetAdoptionRules.canChooseFantasySpecies(rq(trust = 39), NOW - 12 * DAY, 199, NOW))
        assertTrue(PetAdoptionRules.canChooseFantasySpecies(rq(trust = 0), NOW - 13 * DAY, 0, NOW)) // 14 天
        assertTrue(PetAdoptionRules.canChooseFantasySpecies(rq(trust = 0), NOW, 200, NOW)) // 200 条
        assertTrue(PetAdoptionRules.canChooseFantasySpecies(rq(trust = 40), NOW, 0, NOW)) // trust 40
    }
}
