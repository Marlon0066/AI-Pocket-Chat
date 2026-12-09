package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.data.model.StructuredMemory
import com.situ.aichat.pet.PetCoParentNote
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.PetWalkPostcard
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-2：`PromptBuilderPet` 卷三灵魂注入（4 槽装扮、24h 共育纸条、24h 散步明信片、摸宠小习惯）与
 * `DirtyMessageDetector` 负向强耦合锁测试。
 */
class PromptBuilderPetVol3Test {

    private val now = 1_764_576_000_000L

    private fun buildCtx(
        pet: CharacterPetEntity,
        cacheSaverEnabled: Boolean = true,
        nowMillis: Long = now,
    ): PromptBuilder.BuildContext = PromptBuilder.BuildContext(
        character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L),
        milestones = emptyList(),
        pet = pet,
        userProfile = UserProfileEntity(nickname = "阿哲"),
        appSettings = AppSettings(petSystemEnabled = true, cacheSaverEnabled = cacheSaverEnabled),
        structuredMemory = StructuredMemory(),
        retrievedMemorySnippets = emptyList(),
        assistantDeliveryMode = PromptBuilder.AssistantDeliveryMode.TEXT,
        toolCallingEnabled = false,
        macros = emptyMap(),
        resolvedUserName = "阿哲",
        resolvedCharacterName = "小雨",
        timeSnapshot = mockk(relaxed = true),
        scene = PromptScene.ONLINE_CHAT,
        extraMacros = emptyMap(),
        now = Instant.ofEpochMilli(nowMillis),
        strings = mockk(relaxed = true),
    )

    @Test
    fun 四槽装扮与近24h共育明信片及摸宠习惯完整注入且不触发DirtyMessageDetector() {
        val md = PetMetadata(
            equippedHeadId = "crown",
            equippedNeckId = "bowtie",
            equippedBackId = "wings",
            equippedPropId = "yarn",
            coParentNotes = listOf(
                PetCoParentNote(id = "n0", timestamp = now - 1_000L, characterName = "小雨", actionKind = "adopt", summary = "领养了奶团"),
                PetCoParentNote(id = "n1", timestamp = now - 3_600_000L, characterName = "小雨", actionKind = "feed", summary = "给奶团加了温热小鱼干"),
            ),
            walkPostcards = listOf(
                PetWalkPostcard(
                    id = "w1",
                    timestamp = now - 7_200_000L,
                    landmarkId = "lm1",
                    landmarkName = "银杏长廊",
                    landmarkRegion = "云泽镇",
                    eventDescription = "追着落叶转了好几圈",
                ),
            ),
            favoriteTouchZone = "head",
            touchCounts = mapOf("head" to 5),
        )
        val pet = CharacterPetEntity(
            uuid = "p1", name = "奶团", speciesRaw = "cat", personalityTypeRaw = "lively",
            growthStageRaw = "adult", hunger = 15, cleanliness = 90, happiness = 95, health = 100,
            petMetadataJson = PetJson.encodeMetadata(md), characterUuid = "c1",
        )

        val out = buildPetContent(buildCtx(pet), nowMillis = now)

        assertTrue("应拼入 3 件穿戴装扮：\n$out", out.contains("- 正戴着：金色小皇冠、小领结、精灵翅膀——阿哲 给 奶团 买的"))
        assertTrue("应拼入买来的小窝摆件：\n$out", out.contains("- 小窝里摆着：毛线球"))
        assertTrue("应注入近 24h 非 adopt 共育纸条：\n$out", out.contains("- 最近你替阿哲照看过奶团：给奶团加了温热小鱼干（聊天时可以顺口提一句）"))
        assertTrue("应注入近 24h 散步明信片：\n$out", out.contains("- 奶团最近去了云泽镇·银杏长廊散步：追着落叶转了好几圈"))
        assertTrue("应注入摸宠习惯：\n$out", out.contains("- 奶团最喜欢被摸小脑袋，一摸就呼噜撒娇"))
        assertFalse("全输出绝不能触发 DirtyMessageDetector", DirtyMessageDetector.isDirty(out, MessageKind.PLAIN_TEXT))
    }

    @Test
    fun 免费夜灯和超24h记录及不足3次摸宠均省略() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowLocal = LocalDateTime.of(2026, 12, 8, 15, 0).atZone(zone).toInstant().toEpochMilli()
        val twoDaysAgo = LocalDateTime.of(2026, 12, 6, 23, 59).atZone(zone).toInstant().toEpochMilli()
        val md = PetMetadata(
            equippedPropId = "lamp", // 免费自带夜灯应排除
            coParentNotes = listOf(
                PetCoParentNote(id = "n1", timestamp = nowLocal - 1_000L, characterName = "小雨", actionKind = "adopt", summary = "刚领养"),
                PetCoParentNote(id = "n2", timestamp = twoDaysAgo, characterName = "小雨", actionKind = "play", summary = "前天玩的"),
            ),
            walkPostcards = listOf(
                PetWalkPostcard(
                    id = "w1",
                    timestamp = twoDaysAgo,
                    landmarkId = "lm1",
                    landmarkName = "旧桥",
                    landmarkRegion = "云泽镇",
                    eventDescription = "超时的散步",
                ),
            ),
            favoriteTouchZone = "belly",
            touchCounts = mapOf("belly" to 2),
        )
        val pet = CharacterPetEntity(
            uuid = "p2", name = "球球", speciesRaw = "cat", personalityTypeRaw = "lively",
            growthStageRaw = "baby", hunger = 10, cleanliness = 95, happiness = 90, health = 100,
            petMetadataJson = PetJson.encodeMetadata(md), characterUuid = "c1",
        )

        val out = buildPetContent(buildCtx(pet, cacheSaverEnabled = true, nowMillis = nowLocal), nowMillis = nowLocal, zone = zone)

        assertFalse("免费夜灯不注入小窝摆件行", out.contains("小窝里摆着："))
        assertFalse("adopt 与超自然日共育纸条不注入", out.contains("最近你替"))
        assertFalse("超自然日明信片不注入", out.contains("超时的散步"))
        assertFalse("不足 3 次摸宠不注入", out.contains("最喜欢被摸"))
        assertFalse("全输出绝不能触发 DirtyMessageDetector", DirtyMessageDetector.isDirty(out, MessageKind.PLAIN_TEXT))

        // cacheSaverEnabled = false 时恢复精确 24h 毫秒边界（昨日早间超过 24h 应被排除）；
        // cacheSaverEnabled = true 时同一自然日早晚输出完全一致（昨日早间落昨日零点起仍保留）
        val yesterdayMorning = LocalDateTime.of(2026, 12, 7, 8, 0).atZone(zone).toInstant().toEpochMilli()
        val morningNow = LocalDateTime.of(2026, 12, 8, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val nightNow = LocalDateTime.of(2026, 12, 8, 23, 50).atZone(zone).toInstant().toEpochMilli()
        val boundaryPet = pet.copy(
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(
                    coParentNotes = listOf(
                        PetCoParentNote(id = "nb", timestamp = yesterdayMorning, characterName = "小雨", actionKind = "feed", summary = "昨天一早喂了奶"),
                    ),
                ),
            ),
        )
        val offOut = buildPetContent(buildCtx(boundaryPet, cacheSaverEnabled = false, nowMillis = nightNow), nowMillis = nightNow, zone = zone)
        assertFalse("关智能缓存时超 24h 的昨日清晨纸条应省略", offOut.contains("昨天一早喂了奶"))

        val onMorning = buildPetContent(buildCtx(boundaryPet, cacheSaverEnabled = true, nowMillis = morningNow), nowMillis = morningNow, zone = zone)
        val onNight = buildPetContent(buildCtx(boundaryPet, cacheSaverEnabled = true, nowMillis = nightNow), nowMillis = nightNow, zone = zone)
        assertEquals("开智能缓存时同日早晚宠物状态输出必须逐字节一致", onMorning, onNight)
        assertTrue("开智能缓存时昨日清晨纸条应落入今昨两日窗", onNight.contains("昨天一早喂了奶"))
        assertFalse("全输出绝不能触发 DirtyMessageDetector", DirtyMessageDetector.isDirty(onNight, MessageKind.PLAIN_TEXT))
    }
}
