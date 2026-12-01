package com.situ.aichat.ui.pet.web

import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.ui.pet.PetMoodType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/**
 * T1-5：锁定 PetWebData 四份协议 JSON 的键集合与取值、`timeOfDayBucket` 全边界及 Locale 无关倾斜格式化。
 */
class PetWebDataTest {

    private val samplePet = CharacterPetEntity(
        uuid = "pet-1",
        name = "糯米",
        speciesRaw = "dragon",
        growthStageRaw = "special",
        personalityTypeRaw = "clingy",
        petMetadataJson = PetJson.encodeMetadata(
            PetMetadata(
                coatId = "starlight",
                finishId = "porcelain",
                equippedHeadId = "crown",
                equippedNeckId = "scarf",
                equippedBackId = "wings",
                equippedPropId = "starPillow",
                auraEnabled = true,
            ),
        ),
    )

    @Test fun `initJson contains all 18 locked keys with exact values`() {
        val obj = Json.parseToJsonElement(
            PetWebData.initJson(
                pet = samplePet,
                skin = "liuli",
                time = "sunset",
                dark = true,
                mood = PetMoodType.HAPPY,
                napping = true,
                walking = false,
                reduceMotion = true,
                lowPower = true,
            ),
        ).jsonObject

        val expectedKeys = setOf(
            "species", "stage", "coatId", "finish", "personality",
            "head", "neck", "back", "prop", "aura",
            "skin", "time", "dark", "mood", "napping", "walking", "reduceMotion", "lowPower",
        )
        assertEquals(expectedKeys, obj.keys)
        assertEquals("dragon", obj.getValue("species").jsonPrimitive.content)
        assertEquals("special", obj.getValue("stage").jsonPrimitive.content)
        assertEquals("starlight", obj.getValue("coatId").jsonPrimitive.content)
        assertEquals("porcelain", obj.getValue("finish").jsonPrimitive.content)
        assertEquals("clingy", obj.getValue("personality").jsonPrimitive.content)
        assertEquals("crown", obj.getValue("head").jsonPrimitive.content)
        assertEquals("scarf", obj.getValue("neck").jsonPrimitive.content)
        assertEquals("wings", obj.getValue("back").jsonPrimitive.content)
        assertEquals("starPillow", obj.getValue("prop").jsonPrimitive.content)
        assertEquals(true, obj.getValue("aura").jsonPrimitive.boolean)
        assertEquals("liuli", obj.getValue("skin").jsonPrimitive.content)
        assertEquals("sunset", obj.getValue("time").jsonPrimitive.content)
        assertEquals(true, obj.getValue("dark").jsonPrimitive.boolean)
        assertEquals("happy", obj.getValue("mood").jsonPrimitive.content)
        assertEquals(true, obj.getValue("napping").jsonPrimitive.boolean)
        assertEquals(false, obj.getValue("walking").jsonPrimitive.boolean)
        assertEquals(true, obj.getValue("reduceMotion").jsonPrimitive.boolean)
        assertEquals(true, obj.getValue("lowPower").jsonPrimitive.boolean)
    }

    @Test fun `updatePetJson, environmentJson, and flagsJson match locked keys`() {
        val updateObj = Json.parseToJsonElement(
            PetWebData.updatePetJson(samplePet, PetMoodType.CONTENT, napping = false, walking = true),
        ).jsonObject
        assertEquals(
            setOf("species", "stage", "coatId", "finish", "personality", "head", "neck", "back", "prop", "aura", "mood", "napping", "walking"),
            updateObj.keys,
        )
        assertEquals("content", updateObj.getValue("mood").jsonPrimitive.content)
        assertEquals(true, updateObj.getValue("walking").jsonPrimitive.boolean)

        val envObj = Json.parseToJsonElement(PetWebData.environmentJson("warm", "night", dark = true)).jsonObject
        assertEquals(setOf("skin", "time", "dark"), envObj.keys)
        assertEquals("warm", envObj.getValue("skin").jsonPrimitive.content)
        assertEquals("night", envObj.getValue("time").jsonPrimitive.content)
        assertEquals(true, envObj.getValue("dark").jsonPrimitive.boolean)

        val flagsObj = Json.parseToJsonElement(PetWebData.flagsJson(reduceMotion = true, lowPower = false)).jsonObject
        assertEquals(setOf("reduceMotion", "lowPower"), flagsObj.keys)
        assertEquals(true, flagsObj.getValue("reduceMotion").jsonPrimitive.boolean)
        assertEquals(false, flagsObj.getValue("lowPower").jsonPrimitive.boolean)
    }

    @Test fun `timeOfDayBucket covers all boundary hours`() {
        assertEquals("night", PetWebData.timeOfDayBucket(0))
        assertEquals("night", PetWebData.timeOfDayBucket(5))
        assertEquals("morning", PetWebData.timeOfDayBucket(6))
        assertEquals("morning", PetWebData.timeOfDayBucket(11))
        assertEquals("afternoon", PetWebData.timeOfDayBucket(12))
        assertEquals("afternoon", PetWebData.timeOfDayBucket(17))
        assertEquals("sunset", PetWebData.timeOfDayBucket(18))
        assertEquals("sunset", PetWebData.timeOfDayBucket(21))
        assertEquals("night", PetWebData.timeOfDayBucket(22))
        assertEquals("night", PetWebData.timeOfDayBucket(23))
    }

    @Test fun `formatTiltCall clamps and stays locale invariant under French decimal comma`() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("setTilt(1.000, -1.000)", PetWebData.formatTiltCall(2.5f, -3.1f))
            assertEquals("setTilt(0.250, -0.500)", PetWebData.formatTiltCall(0.25f, -0.5f))
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test fun `snapshotRequestId round-trip and malformed rejection`() {
        val req = PetWebData.snapshotRequestId("pet-abc", "a1b2c3d4e5f6")
        assertEquals("pet-abc" to "a1b2c3d4e5f6", PetWebData.parseSnapshotRequestId(req))
        assertNull(PetWebData.parseSnapshotRequestId("no_colon"))
        assertNull(PetWebData.parseSnapshotRequestId(":onlyhash"))
        assertNull(PetWebData.parseSnapshotRequestId("onlyuuid:"))
    }
}
