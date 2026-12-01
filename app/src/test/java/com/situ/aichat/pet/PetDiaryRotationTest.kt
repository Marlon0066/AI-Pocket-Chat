package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-3：多宠公平日记轮值算法与卷三宠物日记提示词素材增强单测。
 */
class PetDiaryRotationTest {

    private val now = 1_764_576_000_000L
    private val dayMs = 86_400_000L

    private fun makePet(
        uuid: String,
        name: String,
        speciesRaw: String = "cat",
        adoptedDate: Long = now - 10 * dayMs,
        lastInteractionDate: Long? = null,
        metadata: PetMetadata = PetMetadata.EMPTY,
    ) = CharacterPetEntity(
        uuid = uuid,
        name = name,
        speciesRaw = speciesRaw,
        personalityTypeRaw = "lively",
        growthStageRaw = "adult",
        hunger = 20,
        cleanliness = 90,
        happiness = 90,
        health = 100,
        adoptedDate = adoptedDate,
        lastInteractionDate = lastInteractionDate,
        petMetadataJson = PetJson.encodeMetadata(metadata),
        characterUuid = "char-$uuid",
    )

    @Test
    fun 三宠从未写过优先最近互动者_后续三天完整公平轮值() {
        var petA = makePet("a", "奶团", lastInteractionDate = now - 1000L)
        var petB = makePet("b", "布丁", lastInteractionDate = now - 5000L)
        var petC = makePet("c", "豆包", lastInteractionDate = now - 9000L)

        // 第 1 天：均未写过 → 优先最近互动者 A
        val day1 = PetDiaryGenerationService.selectPetForToday(listOf(petC, petB, petA))!!
        assertEquals("a", day1.uuid)
        petA = petA.copy(petMetadataJson = PetJson.encodeMetadata(petA.metadata.copy(lastDiaryAt = now)))

        // 第 2 天：B / C 未写过，B 互动更近 → 轮到 B
        val day2 = PetDiaryGenerationService.selectPetForToday(listOf(petA, petB, petC))!!
        assertEquals("b", day2.uuid)
        petB = petB.copy(petMetadataJson = PetJson.encodeMetadata(petB.metadata.copy(lastDiaryAt = now + dayMs)))

        // 第 3 天：仅 C 未写过 → 轮到 C
        val day3 = PetDiaryGenerationService.selectPetForToday(listOf(petA, petB, petC))!!
        assertEquals("c", day3.uuid)
        petC = petC.copy(petMetadataJson = PetJson.encodeMetadata(petC.metadata.copy(lastDiaryAt = now + 2 * dayMs)))

        // 第 4 天：全写过 → 最久未写的 A 重新轮到
        val day4 = PetDiaryGenerationService.selectPetForToday(listOf(petA, petB, petC))!!
        assertEquals("a", day4.uuid)
    }

    @Test
    fun 日记提示词准确注入共育明信片摸宠与多宠串门_空入参保持旧格式() {
        val plainPet = makePet("p0", "球球")
        val plainPrompt = PetDiaryPrompts.buildPetDiaryPrompt(plainPet, "主人", nowMillis = now)
        assertFalse(plainPrompt.contains("## TA 替主人照看我的事"))
        assertFalse(plainPrompt.contains("## 今天散步去过的地方"))
        assertFalse(plainPrompt.contains("最喜欢被摸"))
        assertFalse(plainPrompt.contains("家里还有其他小伙伴"))

        val richMd = PetMetadata(
            coParentNotes = listOf(
                PetCoParentNote(id = "n0", timestamp = now - 1_000L, characterName = "小雨", actionKind = "adopt", summary = "刚领养"),
                PetCoParentNote(id = "n1", timestamp = now - 10_000L, characterName = "小雨", actionKind = "feed", summary = "偷偷塞了小鱼干"),
                PetCoParentNote(id = "n2", timestamp = now - 5_000L, characterName = "小雨", actionKind = "clean", summary = "帮我梳了蓬松毛"),
            ),
            walkPostcards = listOf(
                PetWalkPostcard(
                    id = "w1",
                    timestamp = now - 6_000L,
                    landmarkId = "lm1",
                    landmarkName = "白桦小道",
                    landmarkRegion = "云泽镇",
                    eventDescription = "捡到一枚亮晶晶的松果",
                ),
            ),
            favoriteTouchZone = "belly",
            touchCounts = mapOf("belly" to 4),
        )
        val richPet = makePet("p1", "奶团", metadata = richMd)
        val otherPets = listOf(
            makePet("p2", "布丁", speciesRaw = "dog"),
            makePet("p3", "团子", speciesRaw = "rabbit"),
        )

        val prompt = PetDiaryPrompts.buildPetDiaryPrompt(richPet, "阿哲", otherPets = otherPets, nowMillis = now)

        assertTrue(prompt.contains("## TA 替主人照看我的事"))
        assertTrue(prompt.contains("- 偷偷塞了小鱼干"))
        assertTrue(prompt.contains("- 帮我梳了蓬松毛"))
        assertFalse("应排除 adopt 条目", prompt.contains("刚领养"))
        assertTrue(prompt.contains("## 今天散步去过的地方"))
        assertTrue(prompt.contains("- 去了云泽镇的白桦小道：捡到一枚亮晶晶的松果"))
        assertTrue(prompt.contains("我最喜欢被摸小肚皮，每次被摸都会开心呼噜。"))
        assertTrue(prompt.contains("家里还有其他小伙伴：布丁（狗狗）、团子（兔兔），可以顺口写写和它们串门玩耍的小趣事。"))
        assertTrue(prompt.endsWith("只输出日记内容，不要标题和额外解释。"))
    }
}
