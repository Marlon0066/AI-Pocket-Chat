package com.situ.aichat.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T1-7：[PetMilestones] 单测——锁定卷二精炼版恰 28 枚成长纪念章、6 类分布（6+4+6+5+4+3）、ID 唯一、
 * 新旧 10 维阈值边界、7 参旧调用兼容、基线 diff 不误弹历史旧成就。
 */
class PetMilestonesTest {

    private val noneAchieved = PetMilestones.achievedIDs(0, 0, 0, 0, false, 0, 0)
    private val allAchieved = PetMilestones.achievedIDs(
        daysSinceAdoption = 1000,
        totalInteractions = 1000,
        tricksCount = 4,
        souvenirCount = 50,
        isSpecial = true,
        playCount = 100,
        growthPoints = 1000,
        coParentCount = 20,
        ownedEquippableCount = 10,
        walkPostcardCount = 10,
    )

    @Test fun totalIsExactly28() {
        assertEquals(28, PetMilestones.all.size)
    }

    @Test fun idsAreUnique() {
        assertEquals(PetMilestones.all.size, PetMilestones.all.map { it.id }.toSet().size)
    }

    @Test fun categoryCountsMatchVol2Spec() {
        val byCat = PetMilestones.all.groupBy { it.category }
        assertEquals(6, byCat[PetMilestones.MilestoneCategory.DAYS]?.size)
        assertEquals(4, byCat[PetMilestones.MilestoneCategory.INTERACTIONS]?.size)
        assertEquals(6, byCat[PetMilestones.MilestoneCategory.PLAY_TRICKS]?.size)
        assertEquals(5, byCat[PetMilestones.MilestoneCategory.POSTCARDS_SOUVENIRS]?.size)
        assertEquals(4, byCat[PetMilestones.MilestoneCategory.GROWTH_STYLE]?.size)
        assertEquals(3, byCat[PetMilestones.MilestoneCategory.CO_PARENT]?.size)
    }

    @Test fun noEmptyNamesOrEmojis() {
        assertTrue(PetMilestones.all.all { it.name.isNotBlank() && it.emoji.isNotBlank() && it.id.isNotBlank() })
    }

    @Test fun zeroInputsUnlockNothing() {
        assertTrue(noneAchieved.isEmpty())
    }

    @Test fun maxInputsUnlockAll28() {
        assertEquals(28, allAchieved.size)
    }

    @Test fun legacySevenArgSignatureRemainsCompatible() {
        val legacyMax = PetMilestones.achievedIDs(365, 300, 4, 30, true, 20, 100)
        // 28 - 1(walk_postcard) - 2(costume) - 3(co_parent) = 22
        assertEquals(22, legacyMax.size)
    }

    @Test fun daysThresholdInclusive() {
        val at6 = PetMilestones.achievedIDs(6, 0, 0, 0, false, 0, 0)
        assertFalse(at6.contains("days7"))
        assertTrue(at6.contains("days3"))
        val at7 = PetMilestones.achievedIDs(7, 0, 0, 0, false, 0, 0)
        assertTrue(at7.contains("days7"))
        assertTrue(at7.contains("days1"))
        assertTrue(at7.contains("days3"))
        assertFalse(at7.contains("days30"))
    }

    @Test fun newVol2DimensionsRespectExactThresholds() {
        val c1 = PetMilestones.achievedIDs(0, 0, 0, 0, false, 0, 0, coParentCount = 5, ownedEquippableCount = 1, walkPostcardCount = 1)
        assertTrue(c1.contains("co_parent_1"))
        assertTrue(c1.contains("co_parent_5"))
        assertFalse(c1.contains("co_parent_15"))
        assertTrue(c1.contains("costume_1"))
        assertFalse(c1.contains("costume_4"))
        assertTrue(c1.contains("walk_postcard_1"))
    }

    @Test fun evolvedOnlyWhenSpecial() {
        assertFalse(PetMilestones.achievedIDs(0, 0, 0, 0, false, 0, 0).contains("evolved"))
        assertEquals(setOf("evolved"), PetMilestones.achievedIDs(0, 0, 0, 0, true, 0, 0))
    }

    @Test fun daysSinceAdoption_floorsToWholeDays() {
        val utc = ZoneId.of("UTC")
        val day = 86_400_000L
        val base = 1_700_000_000_000L
        assertEquals(0, PetMilestones.daysSinceAdoption(base, base, utc))
        assertEquals(0, PetMilestones.daysSinceAdoption(base, base + day - 1, utc))
        assertEquals(1, PetMilestones.daysSinceAdoption(base, base + day, utc))
        assertEquals(7, PetMilestones.daysSinceAdoption(base, base + 7 * day, utc))
        assertEquals(0, PetMilestones.daysSinceAdoption(base, base - day, utc))
    }

    @Test fun `newlyUnlocked null baseline seeds silently`() {
        assertEquals(null, PetMilestones.newlyUnlocked(null, setOf("days1", "interact5")))
    }

    @Test fun `newlyUnlocked no change and shrink stay silent`() {
        assertEquals(null, PetMilestones.newlyUnlocked(setOf("days1"), setOf("days1")))
        assertEquals(null, PetMilestones.newlyUnlocked(setOf("souv1", "days1"), setOf("days1")))
    }

    @Test fun `newlyUnlocked preserves all-list order`() {
        val old = PetMilestones.achievedIDs(0, 4, 0, 0, false, 4, 0)
        val new = PetMilestones.achievedIDs(0, 5, 0, 0, false, 5, 0)
        val u = PetMilestones.newlyUnlocked(old, new)!!
        assertEquals(listOf("interact5", "play5"), u.map { it.id })
    }
}
