package com.situ.aichat.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定 PetMetadata/growthLog 的 JSON 往返 + 向后兼容（缺字段→默认 = iOS decodeIfPresent；坏数据→空不抛）。
 */
class PetJsonTest {

    @Test fun `metadata round-trip preserves all fields`() {
        val md = PetMetadata(
            unlockSource = "从咪咪进化",
            lastDecayDate = 1_700_000_000_000L,
            treatmentCount = 2,
            searchAttempts = 1,
            trustRecovery = 0.6,
            playCount = 42,
            learnedTricks = listOf("sit", "shake"),
            walkStartTime = 1_700_000_111_000L,
            souvenirs = listOf(PetSouvenir("s1", "四叶草", "🍀", 1_700_000_222_000L, "散步捡到")),
            dailyWalkCount = 3,
            lastViewedHunger = 30,
            petInventory = PetInventoryData(owned = mapOf("pet_costume_crown" to 1), equippedItemId = "pet_costume_crown"),
            recentExpensivePurchases = listOf(PetExpensivePurchaseRecord("pet_costume_crown", 1_700_000_333_000L)),
        )
        val decoded = PetJson.decodeMetadata(PetJson.encodeMetadata(md))
        assertEquals(md, decoded)
    }

    @Test fun `blank metadata is empty`() {
        assertEquals(PetMetadata.EMPTY, PetJson.decodeMetadata(""))
    }

    @Test fun `bad metadata json falls back to empty (no throw)`() {
        assertEquals(PetMetadata.EMPTY, PetJson.decodeMetadata("{ not json"))
    }

    @Test fun `missing fields use defaults`() {
        // 只给一个字段，其余应回退默认（decodeIfPresent 等价）
        val decoded = PetJson.decodeMetadata("""{"playCount":7}""")
        assertEquals(7, decoded.playCount)
        assertEquals("", decoded.unlockSource)
        assertEquals(0.0, decoded.trustRecovery, 0.0001)
        assertTrue(decoded.learnedTricks.isEmpty())
        assertEquals(PetInventoryData.EMPTY, decoded.petInventory)
    }

    @Test fun `lastComputedAchievedIds missing means never computed (null not empty)`() {
        // P1-34 seed 语义：缺字段旧 JSON → null（=从未计算→首算静默 seed）≠ emptyList（已 seed 且零成就）。
        assertEquals(null, PetJson.decodeMetadata("{}").lastComputedAchievedIds)
        assertEquals(null, PetJson.decodeMetadata("{\"playCount\":7}").lastComputedAchievedIds)
    }

    @Test fun `lastComputedAchievedIds round-trip and serialized by encodeDefaults`() {
        val md = PetMetadata(lastComputedAchievedIds = listOf("days1", "interact5"))
        val encoded = PetJson.encodeMetadata(md)
        assertTrue(encoded.contains("lastComputedAchievedIds"))
        assertEquals(listOf("days1", "interact5"), PetJson.decodeMetadata(encoded).lastComputedAchievedIds)
    }

    @Test fun `growth log round-trip + empty`() {
        val log = listOf(
            PetGrowthLogEntry("1", 1_700_000_000_000L, PetGrowthEventType.FED.raw, "喂食"),
            PetGrowthLogEntry("2", 1_700_000_111_000L, PetGrowthEventType.EVOLVED.raw, "进化了"),
        )
        assertEquals(log, PetJson.decodeGrowthLog(PetJson.encodeGrowthLog(log)))
        assertEquals("", PetJson.encodeGrowthLog(emptyList()))
        assertTrue(PetJson.decodeGrowthLog("").isEmpty())
    }

    @Test fun `vol1 3d appearance fields round-trip preserves all 7 fields`() {
        val md = PetMetadata(
            coatId = "calico",
            finishId = "porcelain",
            equippedHeadId = "beret",
            equippedNeckId = "bell",
            equippedBackId = "pack",
            equippedPropId = "starPillow",
            auraEnabled = false,
        )
        val encoded = PetJson.encodeMetadata(md)
        val decoded = PetJson.decodeMetadata(encoded)
        assertEquals(md, decoded)
        assertEquals("calico", decoded.coatId)
        assertEquals("porcelain", decoded.finishId)
        assertEquals("beret", decoded.equippedHeadId)
        assertEquals("bell", decoded.equippedNeckId)
        assertEquals("pack", decoded.equippedBackId)
        assertEquals("starPillow", decoded.equippedPropId)
        assertEquals(false, decoded.auraEnabled)
    }

    @Test fun `vol1 legacy json without 7 appearance fields falls back to defaults`() {
        val legacyJson = """{"playCount":5,"unknownFutureKey":123}"""
        val decoded = PetJson.decodeMetadata(legacyJson)
        assertEquals(5, decoded.playCount)
        assertEquals("", decoded.coatId)
        assertEquals("flocked", decoded.finishId)
        assertEquals(null, decoded.equippedHeadId)
        assertEquals(null, decoded.equippedNeckId)
        assertEquals(null, decoded.equippedBackId)
        assertEquals(null, decoded.equippedPropId)
        assertEquals(true, decoded.auraEnabled)
    }

    @Test fun `vol2 9 fields and coParentNotes walkPostcards round-trip cleanly`() {
        val note = PetCoParentNote(
            id = "note-1",
            timestamp = 1_700_000_500_000L,
            characterName = "林晚",
            actionKind = "feed",
            summary = "清晨，林晚给奶球添了一碗粮",
        )
        val postcard = PetWalkPostcard(
            id = "pc-1",
            timestamp = 1_700_000_600_000L,
            landmarkId = "yunye_cafe",
            landmarkName = "拾光咖啡馆",
            landmarkRegion = "云野镇",
            durationMinutes = 15,
            companionName = "林晚",
            snackName = "小饼干",
            eventDescription = "在露台晒了太阳",
            souvenirName = "四叶草",
            souvenirEmoji = "🍀",
        )
        val md = PetMetadata(
            coParentNotes = listOf(note),
            lastCoParentAt = 1_700_000_500_000L,
            lastReadCoParentAt = 1_700_000_550_000L,
            walkDurationMs = 15L * 60L * 1000L,
            walkCompanionName = "林晚",
            walkSnackItemId = "pet_food_biscuit",
            walkPostcards = listOf(postcard),
            favoriteTouchZone = "cheek",
            touchCounts = mapOf("head" to 3, "cheek" to 7),
        )
        val decoded = PetJson.decodeMetadata(PetJson.encodeMetadata(md))
        assertEquals(md, decoded)
    }

    @Test fun `vol2 legacy json missing 9 fields falls back safely`() {
        val decoded = PetJson.decodeMetadata("""{"playCount":2}""")
        assertTrue(decoded.coParentNotes.isEmpty())
        assertEquals(null, decoded.lastCoParentAt)
        assertEquals(null, decoded.lastReadCoParentAt)
        assertEquals(PetWalkService.WALK_DURATION_MS, decoded.walkDurationMs)
        assertEquals(null, decoded.walkCompanionName)
        assertEquals(null, decoded.walkSnackItemId)
        assertTrue(decoded.walkPostcards.isEmpty())
        assertEquals("", decoded.favoriteTouchZone)
        assertTrue(decoded.touchCounts.isEmpty())
    }
}
