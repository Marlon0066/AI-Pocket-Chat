package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CharacterEconomicChatState
import com.situ.aichat.data.model.ChatEconomicPressureLevel
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.PetNeglectPhase
import com.situ.aichat.pet.PetRecoveryThresholds
import com.situ.aichat.pet.PetCoParentNote
import com.situ.aichat.pet.PetWalkPostcard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * T1-4 / T1-5（卷三 §7 / E6 / E7 / E8）：
 * - 纯函数：`buildPetSignpost`（正常/UPSET/SICK 治疗前后/RAN_AWAY/信任恢复/语音屏蔽 `[PET:]`）、
 *   `buildEconomySignpost`（去 7 天流水）、`slimMeetingMemoryText`（0/1/3 篇折叠/累加既有合并行/保留 legacy 段）；
 * - Robolectric 真实 `PromptBuilder.buildMessages`：轻底座省略与保留、易变生活态更新时 `messages[0]` 静态前缀逐字节不变、
 *   以及关开关/非 `FULL`/语音通话逐字节无损回退。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class AgentThinBasePromptTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var originalTz: TimeZone

    @Before
    fun pinTimeZone() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After
    fun restoreTimeZone() = TimeZone.setDefault(originalTz)

    private val now: Instant = LocalDateTime.of(2026, 12, 8, 15, 0).atZone(zone).toInstant()
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 8, h, m).atZone(zone).toInstant().toEpochMilli()

    private val character = CharacterEntity(uuid = "c1", name = "林夕", creationDate = 0L)
    private val profile = UserProfileEntity(nickname = "小明")

    // MARK: - T1-4: 纯函数逐字锁定

    @Test fun pet_signpost_covers_all_states_and_voice_suppression() {
        val basePet = CharacterPetEntity(
            uuid = "p1", name = "团子", speciesRaw = "cat",
            personalityTypeRaw = "lively", growthStageRaw = "baby",
            neglectPhaseRaw = PetNeglectPhase.NONE.raw, characterUuid = "c1",
        )
        val normal = AgentThinBasePrompt.buildPetSignpost(basePet, "小明", voiceCall = false)
        assertEquals(
            "[宠物状态]\n" +
                "你和小明一起养了一只猫咪「团子」（性格：活泼，宝宝）。\n" +
                "偶尔可用 [PET:内容] 让 团子 简短发声（15 字以内，最多每 4-5 次回复一次，符合物种特点）；如需查看饱食度/清洁度/装扮/近期纸条与散步明细，请调用 get_life_context(topic=\"pet\")。",
            normal,
        )

        val voice = AgentThinBasePrompt.buildPetSignpost(basePet, "小明", voiceCall = true)
        assertFalse("语音通话必须屏蔽 [PET:] 与工具引导", voice.contains("[PET:") || voice.contains("get_life_context"))
        assertTrue(voice.contains("猫咪「团子」"))

        val upset = AgentThinBasePrompt.buildPetSignpost(basePet.copy(neglectPhaseRaw = PetNeglectPhase.UPSET.raw), "小明", false)
        assertTrue(upset.contains("团子 最近因疏于照顾有点闹脾气，聊到它时可自然表达担心。"))

        val sickBefore = AgentThinBasePrompt.buildPetSignpost(basePet.copy(neglectPhaseRaw = PetNeglectPhase.SICK.raw), "小明", false)
        assertTrue(sickBefore.contains("团子 因为被忽视生病了。催 小明 用治疗按钮给它治病。"))

        val sickAfter = AgentThinBasePrompt.buildPetSignpost(
            basePet.copy(
                neglectPhaseRaw = PetNeglectPhase.SICK.raw,
                petMetadataJson = PetJson.encodeMetadata(PetMetadata(treatmentCount = 1, trustRecovery = 0.65)),
            ),
            "小明",
            false,
        )
        assertTrue(sickAfter.contains("团子 生病了正在治疗中（已完成 1/${PetRecoveryThresholds.TREATMENTS_TO_HEAL} 次治疗）。鼓励 小明 坚持把治疗做完。"))
        assertTrue(sickAfter.contains("团子 刚找回来不久，信任度正在恢复（65%），请温柔耐心些。"))

        val runAway = AgentThinBasePrompt.buildPetSignpost(
            basePet.copy(
                neglectPhaseRaw = PetNeglectPhase.RAN_AWAY.raw,
                petMetadataJson = PetJson.encodeMetadata(PetMetadata(searchAttempts = 2)),
            ),
            "小明",
            false,
        )
        assertEquals(buildRunAwayContent("团子", "猫咪", 2, "小明"), runAway)
    }

    @Test fun economy_signpost_keeps_pressure_and_guidance_without_recent_events() {
        val state = CharacterEconomicChatState(
            level = ChatEconomicPressureLevel.STRUGGLING,
            recentEventSummaries = listOf("今天:买了昂贵画材", "昨天:交房租"),
        )
        val out = AgentThinBasePrompt.buildEconomySignpost(state)
        assertEquals(
            "<economic_state>\n压力档位:${ChatEconomicPressureLevel.STRUGGLING.promptLabel}\n${ChatEconomicPressureLevel.STRUGGLING.promptGuidance}\n</economic_state>",
            out,
        )
        assertFalse(out.contains("昂贵画材"))
        assertFalse(out.contains("交房租"))
    }

    @Test fun slimMeetingMemoryText_handles_zero_one_multi_existing_merged_and_legacy() {
        assertEquals("", AgentThinBasePrompt.slimMeetingMemoryText(""))
        val single = "【见面 · 2026-04-05 15:30 · 咖啡馆】\n聊了很久。"
        assertEquals(single, AgentThinBasePrompt.slimMeetingMemoryText(single))

        val three = listOf(
            "【见面 · 2026-04-01 10:00 · 公园】\n散步。",
            "【见面 · 2026-04-05 15:30 · 咖啡馆】\n喝手冲。",
            "【见面 · 2026-04-10 19:00 · 书店】\n挑了新书。",
        ).joinToString("\n\n")
        val slimThree = AgentThinBasePrompt.slimMeetingMemoryText(three)
        assertEquals(
            "【早期见面合并】共 2 次: 4/1 公园; 4/5 咖啡馆\n\n【见面 · 2026-04-10 19:00 · 书店】\n挑了新书。",
            slimThree,
        )

        val withLegacyAndMerged = listOf(
            "老版本保留的一段手写回忆。",
            "【早期见面合并】共 2 次: 3/1 广场; 3/8 湖边",
            "【见面 · 2026-04-01 10:00 · 公园】\n散步。",
            "【见面 · 2026-04-05 15:30 · 咖啡馆】\n喝手冲。",
            "【见面 · 2026-04-10 19:00 · 书店】\n挑了新书。",
        ).joinToString("\n\n")
        val slimMerged = AgentThinBasePrompt.slimMeetingMemoryText(withLegacyAndMerged)
        assertEquals(
            "老版本保留的一段手写回忆。\n\n" +
                "【早期见面合并】共 4 次: 3/1 广场; 3/8 湖边; 4/1 公园; 4/5 咖啡馆\n\n" +
                "【见面 · 2026-04-10 19:00 · 书店】\n挑了新书。",
            slimMerged,
        )

        // 🟡-5 加固：老迁移 legacy 含旧合并行 + 渲染器新归档合并行 + CRLF → 精确汇总为唯一 1 条【早期见面合并】
        val duplicateMergedWithCrLf = listOf(
            "【早期见面合并】共 2 次: 1/1 咖啡馆; 1/5 公园",
            "【早期见面合并】共 3 次: 2/1 书店; 2/5 河边; 2/9 花园",
            "【见面 · 2026-04-01 10:00 · 展馆】\n逛画展。",
            "【见面 · 2026-04-10 19:00 · 海边】\n看星星。",
        ).joinToString("\r\n\r\n")
        val slimDup = AgentThinBasePrompt.slimMeetingMemoryText(duplicateMergedWithCrLf)
        assertEquals(
            "【早期见面合并】共 6 次: 1/1 咖啡馆; 1/5 公园; 2/1 书店; 2/5 河边; 2/9 花园; 4/1 展馆\n\n" +
                "【见面 · 2026-04-10 19:00 · 海边】\n看星星。",
            slimDup,
        )
    }

    // MARK: - T1-5: 真 PromptBuilder.buildMessages 轻底座、静态前缀缓存稳态与无损回退

    @Test fun thinBase_slims_six_domains_keeps_signposts_and_freezes_prefix_against_volatile_life_changes() {
        val strings = PromptStrings(RuntimeEnvironment.getApplication())
        val settings = AppSettings(cacheSaverEnabled = true, scheduleSystemEnabled = true, petSystemEnabled = true)
        val sched = CharacterDailyScheduleEntity("s1", "c1", at(0, 0), timezoneIdentifier = "Asia/Shanghai")
        val events = listOf(
            ScheduleEventEntity("e1", "s1", at(14, 0), at(16, 0), periodLabel = "下午", location = "工作室", activity = "画水彩"),
            ScheduleEventEntity("e2", "s1", at(18, 0), at(19, 0), periodLabel = "晚上", location = "家", activity = "煮番茄面"),
        )
        val history = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "conv1", roleRaw = "user", content = "在干嘛呀", timestamp = at(14, 59)),
        )
        val threeMeetings = listOf(
            "【见面 · 2026-04-01 10:00 · 公园】\n第一篇详细内容。",
            "【见面 · 2026-04-05 15:30 · 咖啡馆】\n第二篇详细内容。",
            "【见面 · 2026-04-10 19:00 · 书店】\n最新一篇完整内容。",
        ).joinToString("\n\n")

        val petV1 = CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 15, cleanliness = 95)
        val msgsV1 = PromptBuilder.buildMessages(
            character = character,
            sortedMessages = history,
            userProfile = profile,
            appSettings = settings,
            strings = strings,
            todaySchedule = sched,
            todayScheduleEvents = events,
            momentChatContext = MomentChatContext("今天 你发了动态：“喝了拿铁”", ""),
            economicState = CharacterEconomicChatState(ChatEconomicPressureLevel.FRUGAL, listOf("今天:买了奶茶")),
            giftHistory = "<gift_history>\n【小明送你的】共 1 份礼物\n最近:珍珠奶茶(今天)\n</gift_history>",
            pet = petV1,
            petRecentPurchaseNames = listOf("逗猫棒"),
            offlineMeetingMemoryText = threeMeetings,
            toolCallingEnabled = true,
            agentHistoryRecallEnabled = true,
            now = now,
        )
        val sysV1 = msgsV1.first().content.orEmpty()
        val allTextV1 = msgsV1.joinToString("\n---\n") { it.content.orEmpty() }
        // 省略 3 个全量块 & 经济流水 & 宠物易变数值/购入 & 更早见面正文
        assertFalse("轻底座不注入【你今天完整的日程】", allTextV1.contains("【你今天完整的日程】"))
        assertFalse("轻底座不注入朋友圈全量块", allTextV1.contains("[最近的朋友圈互动]") || allTextV1.contains("喝了拿铁"))
        assertFalse("轻底座不注入礼物历史块", allTextV1.contains("<gift_history>") || allTextV1.contains("珍珠奶茶"))
        assertFalse("轻底座不注入经济 7 天流水", allTextV1.contains("买了奶茶"))
        assertFalse("轻底座不注入宠物数值与 24h 购入", allTextV1.contains("吃得饱饱的") || allTextV1.contains("逗猫棒"))
        assertFalse("轻底座折叠更早见面正文", sysV1.contains("第一篇详细内容") || sysV1.contains("第二篇详细内容"))
        // 保留轻路标 + 最新 1 篇见面 + 末尾【此刻】
        assertTrue("保留宠物路标与 [PET:]", sysV1.contains("猫咪「团子」") && sysV1.contains("get_life_context(topic=\"pet\")"))
        assertTrue("保留经济压力档位", sysV1.contains("压力档位:精打细算"))
        assertTrue("保留最新 1 篇完整见面与合并索引", sysV1.contains("最新一篇完整内容") && sysV1.contains("【早期见面合并】共 2 次: 4/1 公园; 4/5 咖啡馆"))
        assertTrue("完整保留末尾【此刻】", allTextV1.contains("【此刻】") && allTextV1.contains("画水彩"))

        // E7: 易变生活态大幅变动（宠物饥饿/清洁/装扮/纸条/明信片/摸宠/24h 购入、新朋友圈、新礼物、新经济扣款）→ messages[0] 静态前缀逐字节完全不变！
        val petV2 = petV1.copy(
            hunger = 85,
            cleanliness = 20,
            happiness = 30,
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(
                    equippedHeadId = "crown",
                    coParentNotes = listOf(PetCoParentNote(timestamp = at(14, 0), actionKind = "feed", summary = "喂了小鱼干")),
                    walkPostcards = listOf(PetWalkPostcard(timestamp = at(13, 0), landmarkRegion = "海滨", landmarkName = "灯塔", eventDescription = "捡到贝壳")),
                    touchCounts = mapOf("head" to 5),
                    favoriteTouchZone = "head",
                ),
            ),
        )
        val msgsV2 = PromptBuilder.buildMessages(
            character = character,
            sortedMessages = history,
            userProfile = profile,
            appSettings = settings,
            strings = strings,
            todaySchedule = sched,
            todayScheduleEvents = events,
            momentChatContext = MomentChatContext("刚刚 你发了动态：“新发一条朋友圈！”", "刚刚 小明发了动态：“晚安”"),
            economicState = CharacterEconomicChatState(ChatEconomicPressureLevel.FRUGAL, listOf("刚刚:买大衣", "今天:吃火锅")),
            giftHistory = "<gift_history>\n【小明送你的】共 9 份礼物\n最近:钻戒(今天)\n</gift_history>",
            pet = petV2,
            petRecentPurchaseNames = listOf("新猫窝", "小鱼干"),
            offlineMeetingMemoryText = threeMeetings,
            toolCallingEnabled = true,
            agentHistoryRecallEnabled = true,
            now = now,
        )
        assertEquals("轻底座下 6 域易变明细更新绝不击穿 messages[0] 静态前缀缓存", sysV1, msgsV2.first().content.orEmpty())
    }

    @Test fun fallback_modes_restore_full_passive_injection_verbatim() {
        val strings = PromptStrings(RuntimeEnvironment.getApplication())
        val settings = AppSettings(cacheSaverEnabled = false, scheduleSystemEnabled = true, petSystemEnabled = true)
        val sched = CharacterDailyScheduleEntity("s1", "c1", at(0, 0), timezoneIdentifier = "Asia/Shanghai")
        val events = listOf(ScheduleEventEntity("e1", "s1", at(14, 0), at(16, 0), periodLabel = "下午", location = "工作室", activity = "画水彩"))
        val history = listOf(MessageEntity(messageUUID = "u1", conversationUuid = "conv1", roleRaw = "user", content = "在吗", timestamp = at(14, 59)))
        val pet = CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 55)
        val moments = MomentChatContext("今天 你发了动态：“喝了拿铁”", "")
        val econ = CharacterEconomicChatState(ChatEconomicPressureLevel.FRUGAL, listOf("今天:买了奶茶"))
        val gifts = "<gift_history>\n【小明送你的】共 1 份礼物\n最近:珍珠奶茶(今天)\n</gift_history>"
        val meetings = "【见面 · 2026-04-01 10:00 · 公园】\n一。\n\n【见面 · 2026-04-10 19:00 · 书店】\n二。"

        fun build(toolOn: Boolean, recallOn: Boolean, scene: PromptScene = PromptScene.ONLINE_CHAT) =
            PromptBuilder.buildMessages(
                character = character, sortedMessages = history, userProfile = profile, appSettings = settings,
                strings = strings, todaySchedule = sched, todayScheduleEvents = events, momentChatContext = moments,
                economicState = econ, giftHistory = gifts, pet = pet, offlineMeetingMemoryText = meetings,
                toolCallingEnabled = toolOn, agentHistoryRecallEnabled = recallOn, scene = scene, now = now,
            ).joinToString("\n") { it.content.orEmpty() }

        // 1) 非 FULL（toolCallingEnabled = false）即使 agentHistoryRecallEnabled = true 也 100% 恢复全量
        val nonFull = build(toolOn = false, recallOn = true)
        val baseline = build(toolOn = false, recallOn = false)
        assertEquals("非 FULL 时与关开关逐字节一致", baseline, nonFull)
        assertTrue(nonFull.contains("【你今天完整的日程】"))
        assertTrue(nonFull.contains("喝了拿铁"))
        assertTrue(nonFull.contains("珍珠奶茶"))
        assertTrue(nonFull.contains("买了奶茶"))
        assertTrue(nonFull.contains("饿了，需要喂食"))
        assertTrue(nonFull.contains("2026-04-01 10:00"))

        // 2) 关开关（agentHistoryRecallEnabled = false）即使 toolCallingEnabled = true 也全量注入
        val toggleOff = build(toolOn = true, recallOn = false)
        assertTrue(toggleOff.contains("【你今天完整的日程】"))
        assertTrue(toggleOff.contains("喝了拿铁"))
        assertTrue(toggleOff.contains("珍珠奶茶"))
        assertTrue(toggleOff.contains("买了奶茶"))
        assertTrue(toggleOff.contains("饿了，需要喂食"))

        // 3) 语音通话（VOICE_CALL）即使两开关都开也 100% 全量注入（绝不走轻底座）
        val voice = build(toolOn = true, recallOn = true, scene = PromptScene.VOICE_CALL)
        assertTrue(voice.contains("【你今天完整的日程】"))
        assertTrue(voice.contains("喝了拿铁"))
        assertTrue(voice.contains("珍珠奶茶"))
        assertTrue(voice.contains("买了奶茶"))
        assertTrue(voice.contains("饿了，需要喂食"))
        assertFalse("语音通话仍屏蔽 [PET:]", voice.contains("[PET:内容]"))
    }
}
