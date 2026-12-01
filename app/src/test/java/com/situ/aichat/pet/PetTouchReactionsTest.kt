package com.situ.aichat.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * T1-4：锁定 6 触控区 × 5 性格 × 3 条 = 90 条分区反应文案全覆盖与固定种子确定性。
 */
class PetTouchReactionsTest {

    @Test fun `all 6 touch zones times 5 personalities have exactly 3 non-blank lines`() {
        assertEquals(6, PetTouchZone.entries.size)
        assertEquals(5, PetPersonalityType.entries.size)

        var total = 0
        for (personality in PetPersonalityType.entries) {
            val perZone = PetTouchReactions.reactions[personality]
            assertTrue("missing personality=$personality", perZone != null)
            for (zone in PetTouchZone.entries) {
                val lines = perZone!![zone]
                assertEquals("personality=$personality zone=$zone", 3, lines?.size)
                lines!!.forEach { line ->
                    assertTrue("blank line for $personality/$zone", line.isNotBlank())
                }
                assertEquals("duplicate lines for $personality/$zone", 3, lines.toSet().size)
                total += lines.size
            }
        }
        assertEquals(90, total)
    }

    @Test fun `randomReaction with fixed seed is deterministic across all pairs`() {
        for (personality in PetPersonalityType.entries) {
            for (zone in PetTouchZone.entries) {
                val first = PetTouchReactions.randomReaction(personality, zone, Random(42))
                val second = PetTouchReactions.randomReaction(personality, zone, Random(42))
                assertTrue(first.isNotBlank())
                assertEquals(first, second)
            }
        }
    }

    @Test fun `fromTapZone accepts only 4 tap zones and rejects others`() {
        assertEquals(PetTouchZone.HEAD, PetTouchZone.fromTapZone("head"))
        assertEquals(PetTouchZone.CHEEK, PetTouchZone.fromTapZone("cheek"))
        assertEquals(PetTouchZone.BELLY, PetTouchZone.fromTapZone("belly"))
        assertEquals(PetTouchZone.TAIL, PetTouchZone.fromTapZone("tail"))
        assertNull(PetTouchZone.fromTapZone("rub_purr"))
        assertNull(PetTouchZone.fromTapZone("nap"))
        assertNull(PetTouchZone.fromTapZone("invalid"))
        assertNull(PetTouchZone.fromTapZone(null))
    }
}
