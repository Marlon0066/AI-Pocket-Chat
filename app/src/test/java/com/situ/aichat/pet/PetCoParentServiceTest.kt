package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-3：纯本地 AI 伴侣共养引擎单测（边界 11h59m / 12h / 冷却 / 散步中 / 优先级 / 20 条截断 / 不改 lastInteractionDate / 时区确定性）。
 */
class PetCoParentServiceTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val HOUR = 3_600_000L
    private val MIN = 60_000L
    // 2026-11-30 08:00 Asia/Shanghai (清晨)
    private val NOW = LocalDateTime.of(2026, 11, 30, 8, 0).atZone(zone).toInstant().toEpochMilli()

    private fun pet(
        hunger: Int = 30,
        cleanliness: Int = 80,
        happiness: Int = 70,
        health: Int = 90,
        growthPoints: Int = 10,
        lastInteractionDate: Long? = NOW - 12 * HOUR,
        metadata: PetMetadata = PetMetadata.EMPTY,
    ) = CharacterPetEntity(
        uuid = "pet-co-1",
        name = "奶球",
        speciesRaw = "cat",
        hunger = hunger,
        cleanliness = cleanliness,
        happiness = happiness,
        health = health,
        growthPoints = growthPoints,
        lastInteractionDate = lastInteractionDate,
        petMetadataJson = PetJson.encodeMetadata(metadata),
        characterUuid = "char-1",
    )

    @Test fun `no interaction date never triggers`() {
        val r = PetCoParentService.coParentIfDue(pet(lastInteractionDate = null), "林晚", NOW, zone)
        assertFalse(r.didCoParent)
        assertNull(r.note)
    }

    @Test fun `away 11h59m does not trigger`() {
        val lastInt = NOW - (11 * HOUR + 59 * MIN)
        val r = PetCoParentService.coParentIfDue(pet(lastInteractionDate = lastInt), "林晚", NOW, zone)
        assertFalse(r.didCoParent)
        assertNull(r.note)
    }

    @Test fun `away exactly 12h triggers feed when hunger ge 45 and preserves lastInteractionDate`() {
        val lastInt = NOW - 12 * HOUR
        val r = PetCoParentService.coParentIfDue(
            pet(hunger = 60, cleanliness = 40, happiness = 40, health = 70, lastInteractionDate = lastInt),
            "林晚",
            NOW,
            zone,
        )
        assertTrue(r.didCoParent)
        assertNotNull(r.note)
        val note = r.note!!
        assertEquals("feed", note.actionKind)
        assertEquals("林晚", note.characterName)
        assertTrue(note.summary.contains("清晨"))
        assertTrue(note.summary.contains("林晚"))
        assertTrue(note.summary.contains("奶球"))
        assertEquals(32, r.pet.hunger) // 60 - 28
        assertEquals(80, r.pet.health) // floor 80
        assertEquals(13, r.pet.growthPoints) // +3
        assertEquals(lastInt, r.pet.lastInteractionDate) // 不覆写用户互动时间
        assertEquals(NOW, r.pet.metadata.lastCoParentAt)
    }

    @Test fun `clean priority when hunger lt 45 and cleanliness le 65`() {
        val r = PetCoParentService.coParentIfDue(
            pet(hunger = 44, cleanliness = 50, happiness = 40),
            "阿砚",
            NOW,
            zone,
        )
        assertTrue(r.didCoParent)
        assertEquals("clean", r.note!!.actionKind)
        assertEquals(78, r.pet.cleanliness) // 50 + 28
    }

    @Test fun `play priority when hunger lt 45 and cleanliness gt 65`() {
        val r = PetCoParentService.coParentIfDue(
            pet(hunger = 30, cleanliness = 80, happiness = 60),
            "阿砚",
            NOW,
            zone,
        )
        assertTrue(r.didCoParent)
        assertEquals("play", r.note!!.actionKind)
        assertEquals(82, r.pet.happiness) // 60 + 22
    }

    @Test fun `cooldown blocks repeat within 12h and allows at 12h`() {
        val blocked = PetCoParentService.coParentIfDue(
            pet(lastInteractionDate = NOW - 30 * HOUR, metadata = PetMetadata(lastCoParentAt = NOW - 11 * HOUR)),
            "林晚",
            NOW,
            zone,
        )
        assertFalse(blocked.didCoParent)

        val allowed = PetCoParentService.coParentIfDue(
            pet(lastInteractionDate = NOW - 30 * HOUR, metadata = PetMetadata(lastCoParentAt = NOW - 12 * HOUR)),
            "林晚",
            NOW,
            zone,
        )
        assertTrue(allowed.didCoParent)
    }

    @Test fun `walking pet does not trigger co-parent`() {
        val r = PetCoParentService.coParentIfDue(
            pet(metadata = PetMetadata(walkStartTime = NOW - 10 * MIN)),
            "林晚",
            NOW,
            zone,
        )
        assertFalse(r.didCoParent)
    }

    @Test fun `coParentNotes truncates to max 20 keeping newest`() {
        val existing = (1..20).map { i ->
            PetCoParentNote(id = "n$i", timestamp = NOW - (30 - i) * HOUR, characterName = "林晚", actionKind = "play", summary = "旧$i")
        }
        val r = PetCoParentService.coParentIfDue(
            pet(metadata = PetMetadata(coParentNotes = existing)),
            "林晚",
            NOW,
            zone,
        )
        assertTrue(r.didCoParent)
        assertEquals(PetCoParentService.MAX_CO_PARENT_NOTES, r.pet.metadata.coParentNotes.size)
        assertEquals("n2", r.pet.metadata.coParentNotes.first().id)
        assertEquals(r.note!!.id, r.pet.metadata.coParentNotes.last().id)
    }

    @Test fun `time period words and summary are deterministic for fixed zone and now`() {
        val morning = LocalDateTime.of(2026, 11, 30, 7, 0).atZone(zone).toInstant().toEpochMilli()
        val afternoon = LocalDateTime.of(2026, 11, 30, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val evening = LocalDateTime.of(2026, 11, 30, 19, 0).atZone(zone).toInstant().toEpochMilli()
        val night = LocalDateTime.of(2026, 11, 30, 23, 0).atZone(zone).toInstant().toEpochMilli()

        assertEquals("清晨", PetCoParentService.timePeriodWord(morning, zone))
        assertEquals("午后", PetCoParentService.timePeriodWord(afternoon, zone))
        assertEquals("傍晚", PetCoParentService.timePeriodWord(evening, zone))
        assertEquals("深夜", PetCoParentService.timePeriodWord(night, zone))

        val r1 = PetCoParentService.coParentIfDue(pet(lastInteractionDate = afternoon - 15 * HOUR), "林晚", afternoon, zone)
        val r2 = PetCoParentService.coParentIfDue(pet(lastInteractionDate = afternoon - 15 * HOUR), "林晚", afternoon, zone)
        assertEquals(r1.note!!.summary, r2.note!!.summary)
    }
}
