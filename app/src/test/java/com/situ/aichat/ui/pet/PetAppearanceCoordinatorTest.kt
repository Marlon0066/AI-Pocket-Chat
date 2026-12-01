package com.situ.aichat.ui.pet

import android.content.Context
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.pet.PetCoParentNote
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetInventoryData
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.pet.PetTouchZone
import com.situ.aichat.pet.PetWalkDuration
import com.situ.aichat.pet.metadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * T2-6：验证 PetAppearanceCoordinator 在 PetWriteLock 内串行重读最新实体再写回，不覆盖并行护理的 hunger/happiness，
 * 并拒绝跨物种非法毛色。
 */
class PetAppearanceCoordinatorTest {

    @Test fun `selectFinish, selectCoat, and toggleAura serialize via PetWriteLock and preserve fresh stats`() = runTest {
        var stored = CharacterPetEntity(
            uuid = "pet-coord-1",
            name = "团子",
            speciesRaw = "cat",
            growthStageRaw = "special",
            hunger = 15,
            happiness = 95,
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(coatId = "ginger", finishId = "flocked", auraEnabled = true)),
        )
        val repo = mockk<PetRepository>()
        val lock = PetWriteLock()
        val ctx = mockk<Context>(relaxed = true)

        coEvery { repo.getByUuid("pet-coord-1") } coAnswers {
            delay(10)
            stored
        }
        coEvery { repo.upsert(any()) } coAnswers {
            stored = firstArg()
        }

        val coordinator = PetAppearanceCoordinator(repo, lock, ctx)

        val results = listOf(
            async { coordinator.selectFinish("pet-coord-1", PetFinish.VINYL) },
            async { coordinator.selectCoat("pet-coord-1", "calico") },
            async { coordinator.toggleAura("pet-coord-1") },
            async {
                // Simulate concurrent care update inside same PetWriteLock
                lock.withPetLock("pet-coord-1") {
                    val fresh = repo.getByUuid("pet-coord-1")!!
                    repo.upsert(fresh.copy(hunger = 5, happiness = 100))
                }
                true
            },
        ).awaitAll()

        assertTrue(results.all { it })
        assertEquals(5, stored.hunger)
        assertEquals(100, stored.happiness)
        assertEquals("vinyl", stored.metadata.finishId)
        assertEquals("calico", stored.metadata.coatId)
        assertEquals(false, stored.metadata.auraEnabled)
        coVerify(exactly = 4) { repo.upsert(any()) }
    }

    @Test fun `selectCoat rejects cross-species invalid coatId without writing`() = runTest {
        val cat = CharacterPetEntity(uuid = "pet-cat", name = "橘子", speciesRaw = "cat")
        val repo = mockk<PetRepository>()
        coEvery { repo.getByUuid("pet-cat") } returns cat

        val coordinator = PetAppearanceCoordinator(repo, PetWriteLock(), mockk(relaxed = true))
        val ok = coordinator.selectCoat("pet-cat", "shiba")

        assertFalse(ok)
        coVerify(exactly = 0) { repo.upsert(any()) }
    }

    @Test fun `restoreLegacyOriginalSpecies restores original species once and is idempotent`() = runTest {
        var stored = CharacterPetEntity(
            uuid = "pet-legacy-1",
            name = "团子",
            speciesRaw = "spirit",
            isHiddenSpecies = true,
            growthStageRaw = "special",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(unlockSource = "从猫咪进化", coatId = "dewdrop", auraEnabled = false)),
        )
        val repo = mockk<PetRepository>()
        coEvery { repo.getByUuid("pet-legacy-1") } coAnswers { stored }
        coEvery { repo.upsert(any()) } coAnswers { stored = firstArg() }

        val coordinator = PetAppearanceCoordinator(repo, PetWriteLock(), mockk(relaxed = true))
        val restored = coordinator.restoreLegacyOriginalSpecies("pet-legacy-1", 1_700_000_000_000L)
        assertEquals(PetSpecies.CAT, restored)
        assertEquals("cat", stored.speciesRaw)
        assertFalse(stored.isHiddenSpecies)
        assertEquals("", stored.metadata.coatId)
        assertTrue(stored.metadata.auraEnabled)
        assertEquals("已恢复原物种", stored.metadata.unlockSource)

        // 幂等：二次调用返回 null 且不再写库
        assertNull(coordinator.restoreLegacyOriginalSpecies("pet-legacy-1", 1_700_000_001_000L))
        coVerify(exactly = 1) { repo.upsert(any()) }
    }

    @Test fun `markCoParentNotesRead, recordTouchZone, and startWalkWithOptions serialize cleanly`() = runTest {
        val now = 1_700_000_000_000L
        var stored = CharacterPetEntity(
            uuid = "pet-co-ops",
            name = "团子",
            speciesRaw = "cat",
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(
                    coParentNotes = listOf(PetCoParentNote("n1", now - 1000L, "林晚", "feed", "添粮")),
                    petInventory = PetInventoryData(owned = mapOf("pet_food_biscuit" to 2)),
                ),
            ),
        )
        val repo = mockk<PetRepository>()
        coEvery { repo.getByUuid("pet-co-ops") } coAnswers { stored }
        coEvery { repo.upsert(any()) } coAnswers { stored = firstArg() }

        val coordinator = PetAppearanceCoordinator(repo, PetWriteLock(), mockk(relaxed = true))
        assertTrue(coordinator.markCoParentNotesRead("pet-co-ops", now))
        assertEquals(now, stored.metadata.lastReadCoParentAt)

        assertTrue(coordinator.recordTouchZone("pet-co-ops", PetTouchZone.CHEEK))
        assertTrue(coordinator.recordTouchZone("pet-co-ops", PetTouchZone.CHEEK))
        assertTrue(coordinator.recordTouchZone("pet-co-ops", PetTouchZone.HEAD))
        assertFalse(coordinator.recordTouchZone("pet-co-ops", PetTouchZone.NAP))
        assertEquals("cheek", stored.metadata.favoriteTouchZone)
        assertEquals(2, stored.metadata.touchCounts["cheek"])
        assertEquals(1, stored.metadata.touchCounts["head"])

        assertTrue(
            coordinator.startWalkWithOptions(
                petUuid = "pet-co-ops",
                duration = PetWalkDuration.SHORT,
                companionName = "林晚",
                snackItemId = "pet_food_biscuit",
                now = now,
                zone = ZoneId.of("UTC"),
            ),
        )
        assertEquals(PetWalkDuration.SHORT.durationMs, stored.metadata.walkDurationMs)
        assertEquals("林晚", stored.metadata.walkCompanionName)
        assertEquals("pet_food_biscuit", stored.metadata.walkSnackItemId)
        assertEquals(1, stored.metadata.petInventory.quantity("pet_food_biscuit"))
    }
}
