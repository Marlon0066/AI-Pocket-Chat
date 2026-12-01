package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

/**
 * T1-2 + T1-3：锁定 7 物种 23 毛色清单、默认植绒材质、旧 4 装扮兼容映射、新槽覆盖、脏值回退与单源外观哈希。
 */
class PetAppearanceCatalogTest {

    private fun pet(
        species: PetSpecies = PetSpecies.CAT,
        stage: PetGrowthStage = PetGrowthStage.ADULT,
        metadata: PetMetadata = PetMetadata.EMPTY,
    ) = CharacterPetEntity(
        uuid = "pet-test-1",
        name = "团子",
        speciesRaw = species.raw,
        growthStageRaw = stage.raw,
        petMetadataJson = PetJson.encodeMetadata(metadata),
    )

    @Test fun `all 7 species have exactly 23 coats with locked order and defaults`() {
        assertEquals(7, PetSpecies.entries.size)
        assertEquals(23, PetAppearanceCatalog.allCoats.size)

        val expectedBySpecies = mapOf(
            PetSpecies.CAT to listOf("ginger", "silver", "calico", "snow"),
            PetSpecies.DOG to listOf("shiba", "bichon", "corgi", "golden"),
            PetSpecies.RABBIT to listOf("snowlop", "almond", "mist"),
            PetSpecies.HAMSTER to listOf("pudding", "triline", "silverfox"),
            PetSpecies.DRAGON to listOf("matcha", "peach", "starlight"),
            PetSpecies.UNICORN to listOf("pearl", "lavender", "dawnrose"),
            PetSpecies.SPIRIT to listOf("dewdrop", "amber", "moonlilac"),
        )
        expectedBySpecies.forEach { (species, expectedIds) ->
            val coats = PetAppearanceCatalog.coatsFor(species)
            assertEquals("species=${species.raw}", expectedIds, coats.map { it.id })
            assertEquals(expectedIds.first(), PetAppearanceCatalog.defaultCoatId(species))
        }
    }

    @Test fun `default finish is flocked and unknown finish falls back to flocked`() {
        assertEquals(PetFinish.FLOCKED, PetFinish.fromRaw("flocked"))
        assertEquals(PetFinish.PORCELAIN, PetFinish.fromRaw("porcelain"))
        assertEquals(PetFinish.VINYL, PetFinish.fromRaw("vinyl"))
        assertEquals(PetFinish.FLOCKED, PetFinish.fromRaw(""))
        assertEquals(PetFinish.FLOCKED, PetFinish.fromRaw("unknown_finish"))

        val resolved = PetAppearanceCatalog.resolve(pet())
        assertEquals("flocked", resolved.finishRaw)
        assertEquals("ginger", resolved.coatId)
        assertEquals("lamp", resolved.propAccId)
        assertFalse(resolved.auraActive)
    }

    @Test fun `legacy single slot costumes map to 3d slots when new slots are all null`() {
        val cases = listOf(
            "pet_costume_crown" to Triple("crown", "none", "none"),
            "pet_costume_bowtie" to Triple("none", "bowtie", "none"),
            "pet_costume_scarf" to Triple("none", "scarf", "none"),
            "pet_costume_wings" to Triple("none", "none", "wings"),
            "pet_costume_unknown" to Triple("none", "none", "none"),
        )
        cases.forEach { (legacyId, expected) ->
            val md = PetMetadata(
                petInventory = PetInventoryData(
                    owned = mapOf(legacyId to 1),
                    equippedItemId = legacyId,
                ),
            )
            val resolved = PetAppearanceCatalog.resolve(pet(metadata = md))
            assertEquals("legacyId=$legacyId head", expected.first, resolved.headAccId)
            assertEquals("legacyId=$legacyId neck", expected.second, resolved.neckAccId)
            assertEquals("legacyId=$legacyId back", expected.third, resolved.backAccId)
        }
    }

    @Test fun `new explicit slots override legacy slot and support prefix stripping and none`() {
        val md = PetMetadata(
            petInventory = PetInventoryData(
                owned = mapOf("pet_costume_crown" to 1),
                equippedItemId = "pet_costume_crown",
            ),
            equippedHeadId = "none",
            equippedNeckId = "pet_costume_bowtie",
            equippedBackId = "pack",
            equippedPropId = "none",
        )
        val resolved = PetAppearanceCatalog.resolve(pet(metadata = md))
        assertEquals("none", resolved.headAccId)
        assertEquals("bowtie", resolved.neckAccId)
        assertEquals("pack", resolved.backAccId)
        assertEquals("none", resolved.propAccId)
    }

    @Test fun `cross-species dirty coatId and unknown slot values fall back safely`() {
        val md = PetMetadata(
            coatId = "shiba", // dog coat on a cat
            equippedHeadId = "invalid_hat",
            equippedNeckId = "invalid_neck",
            equippedBackId = "invalid_back",
            equippedPropId = "pet_prop_invalid",
        )
        val resolved = PetAppearanceCatalog.resolve(pet(species = PetSpecies.CAT, metadata = md))
        assertEquals("ginger", resolved.coatId)
        assertEquals("none", resolved.headAccId)
        assertEquals("none", resolved.neckAccId)
        assertEquals("none", resolved.backAccId)
        assertEquals("none", resolved.propAccId)
    }

    @Test fun `auraActive is true only on SPECIAL stage with auraEnabled true`() {
        val specialOn = PetAppearanceCatalog.resolve(
            pet(stage = PetGrowthStage.SPECIAL, metadata = PetMetadata(auraEnabled = true)),
        )
        val specialOff = PetAppearanceCatalog.resolve(
            pet(stage = PetGrowthStage.SPECIAL, metadata = PetMetadata(auraEnabled = false)),
        )
        val adultOn = PetAppearanceCatalog.resolve(
            pet(stage = PetGrowthStage.ADULT, metadata = PetMetadata(auraEnabled = true)),
        )
        assertTrue(specialOn.auraActive)
        assertFalse(specialOff.auraActive)
        assertFalse(adultOn.auraActive)
    }

    @Test fun `appearanceHash matches independent SHA-256 spec and is locale invariant`() {
        val sample = ResolvedPetAppearance(
            speciesRaw = "cat",
            stageRaw = "special",
            coatId = "ginger",
            finishRaw = "flocked",
            headAccId = "crown",
            neckAccId = "bowtie",
            backAccId = "wings",
            propAccId = "lamp",
            auraActive = true,
        )
        // Independent SHA-256 calculation from blueprint §3.2 locked formula
        val expectedRaw = "v1|cat|special|ginger|flocked|crown|bowtie|wings|lamp|1"
        val digest = MessageDigest.getInstance("SHA-256").digest(expectedRaw.toByteArray(Charsets.UTF_8))
        val hexDigits = "0123456789abcdef"
        val expectedHash = buildString(12) {
            for (i in 0 until 6) {
                val b = digest[i].toInt() and 0xFF
                append(hexDigits[b ushr 4])
                append(hexDigits[b and 0x0F])
            }
        }

        val prevLocale = Locale.getDefault()
        try {
            val hashDefault = PetAppearanceCatalog.appearanceHash(sample)
            assertEquals(expectedHash, hashDefault)
            assertTrue(hashDefault.matches(Regex("^[0-9a-f]{12}$")))

            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            val hashArabic = PetAppearanceCatalog.appearanceHash(sample)
            assertEquals(expectedHash, hashArabic)
            assertTrue(hashArabic.matches(Regex("^[0-9a-f]{12}$")))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test fun `appearanceHash changes when any single field mutates`() {
        val base = ResolvedPetAppearance(
            speciesRaw = "dragon",
            stageRaw = "special",
            coatId = "matcha",
            finishRaw = "flocked",
            headAccId = "none",
            neckAccId = "none",
            backAccId = "none",
            propAccId = "lamp",
            auraActive = true,
        )
        val baseHash = PetAppearanceCatalog.appearanceHash(base)
        val mutations = listOf(
            base.copy(speciesRaw = "cat"),
            base.copy(stageRaw = "adult"),
            base.copy(coatId = "peach"),
            base.copy(finishRaw = "porcelain"),
            base.copy(finishRaw = "vinyl"),
            base.copy(headAccId = "crown"),
            base.copy(neckAccId = "scarf"),
            base.copy(backAccId = "wings"),
            base.copy(propAccId = "yarn"),
            base.copy(auraActive = false),
        )
        mutations.forEach { mutated ->
            assertNotEquals(baseHash, PetAppearanceCatalog.appearanceHash(mutated))
        }
    }
}
