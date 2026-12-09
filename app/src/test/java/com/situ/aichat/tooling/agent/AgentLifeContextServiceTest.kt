package com.situ.aichat.tooling.agent

import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.GiftRecordEntity
import com.situ.aichat.data.local.entity.OfflineMeetingMemoryEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CharacterEconomicChatState
import com.situ.aichat.data.model.ChatEconomicPressureLevel
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.pet.PetInventoryPromptService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * T1-2 / T1-3（卷三 §7 / E3 / E4 / E5 / E12）：
 * 验证 `AgentLifeContextService` 六域只读查询、角色隔离、线下日程提示、关键词过滤与无命中回退、
 * 关开关/空态/老备份播种兜底、3,500 字截断以及 `gifts`/`economy` 钱路隐私零泄漏红线。
 */
class AgentLifeContextServiceTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowZdt = ZonedDateTime.of(2026, 12, 8, 14, 30, 0, 0, zone)
    private val nowMillis = nowZdt.toInstant().toEpochMilli()
    private val todayStartMillis = nowZdt.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    private val characterRepo = mockk<CharacterRepository>(relaxed = true)
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val scheduleDao = mockk<ScheduleDao>(relaxed = true)
    private val momentService = mockk<MomentChatContextService>(relaxed = true)
    private val petRepo = mockk<PetRepository>(relaxed = true)
    private val petInventoryService = mockk<PetInventoryPromptService>(relaxed = true)
    private val giftDao = mockk<GiftDao>(relaxed = true)
    private val economicService = mockk<CharacterEconomicStateService>(relaxed = true)
    private val meetingRepo = mockk<OfflineMeetingMemoryRepository>(relaxed = true)

    private fun newService() = AgentLifeContextService(
        characterRepository = characterRepo,
        settingsRepository = settingsRepo,
        scheduleDao = scheduleDao,
        momentChatContextService = momentService,
        petRepository = petRepo,
        petInventoryPromptService = petInventoryService,
        giftDao = giftDao,
        economicStateService = economicService,
        offlineMeetingMemoryRepository = meetingRepo,
    )

    private fun sampleChar(uuid: String, name: String, legacyBlob: String = "") = CharacterEntity(
        uuid = uuid,
        name = name,
        creationDate = 0L,
        offlineMeetingMemorySummary = legacyBlob,
    )

    @Test fun schedule_online_offline_and_disabled_or_empty() = runTest {
        val svc = newService()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(scheduleSystemEnabled = false)
        assertTrue(
            svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.SCHEDULE), nowMillis = nowMillis, zone = zone)
                .contains("未开启角色日程系统"),
        )

        coEvery { settingsRepo.getAppSettings() } returns AppSettings(scheduleSystemEnabled = true)
        coEvery { scheduleDao.scheduleFor("c1", todayStartMillis) } returns null
        coEvery { scheduleDao.eventsForCharacterSince("c1", any()) } returns emptyList()
        assertTrue(
            svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.SCHEDULE), nowMillis = nowMillis, zone = zone)
                .contains("暂无详细日程记录"),
        )

        val sched = CharacterDailyScheduleEntity(uuid = "s1", characterUuid = "c1", date = todayStartMillis, timezoneIdentifier = "Asia/Shanghai")
        val ev1 = ScheduleEventEntity(
            uuid = "e1", scheduleUuid = "s1",
            startTime = nowZdt.withHour(14).withMinute(0).toInstant().toEpochMilli(),
            endTime = nowZdt.withHour(16).withMinute(0).toInstant().toEpochMilli(),
            periodLabel = "下午", location = "工作室", activity = "整理画稿",
        )
        coEvery { scheduleDao.scheduleFor("c1", todayStartMillis) } returns sched
        coEvery { scheduleDao.eventsForSchedule("s1") } returns listOf(ev1)

        val online = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.SCHEDULE), inOfflineMode = false, nowMillis = nowMillis, zone = zone)
        assertTrue(online.contains("【你今天完整的日程】"))
        assertTrue(online.contains("整理画稿"))
        assertFalse(online.contains("当前正处于线下见面中"))

        val offline = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.SCHEDULE), inOfflineMode = true, nowMillis = nowMillis, zone = zone)
        assertTrue(offline.startsWith("（当前正处于线下见面中，以下日程仅作生活背景参考"))
        assertTrue(offline.contains("整理画稿"))
        coVerify { scheduleDao.scheduleFor("c1", todayStartMillis) }
    }

    @Test fun moments_query_filter_fallback_and_empty() = runTest {
        val svc = newService()
        val char = sampleChar("c1", "林夕")
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(scheduleSystemEnabled = true)
        coEvery { characterRepo.get("c1") } returns char
        coEvery { momentService.buildMomentContext(char, "小明", true, nowMillis, zone, false) } returns null

        assertTrue(
            svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MOMENTS), nowMillis = nowMillis, zone = zone)
                .contains("朋友圈暂无新动态"),
        )

        coEvery { momentService.buildMomentContext(char, "小明", true, nowMillis, zone, false) } returns MomentChatContext(
            characterPostsSummary = "12月7日 09:00 你发了动态：“喝了桂花拿铁”\n12月6日 18:00 你发了动态：“去公园散步”",
            userPostsSummary = "12月7日 20:00 小明发了动态：“加班中” ← 你点赞了",
        )
        val matched = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MOMENTS, query = "拿铁", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue(matched.contains("[你（林夕）发的朋友圈动态]："))
        assertTrue(matched.contains("桂花拿铁"))
        assertFalse(matched.contains("公园散步"))
        assertFalse(matched.contains("加班中"))

        val fallback = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MOMENTS, query = "不存在关键词", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue(fallback.startsWith("未找到包含「不存在关键词」的动态，以下是最近 7 天全部朋友圈互动：\n"))
        assertTrue(fallback.contains("桂花拿铁"))
        assertTrue(fallback.contains("[小明发的朋友圈动态（你有互动的）]："))

        // 🟡-2 加固：多行动态按条完整保留 + 小 limit 下双方均衡分配不饿死用户动态
        coEvery { momentService.buildMomentContext(char, "小明", true, nowMillis, zone, false) } returns MomentChatContext(
            characterPostsSummary = "12月7日 09:00 你发了动态：“今天去海边\n晚风好舒服” ← 小明点赞了\n12月6日 18:00 你发了动态：“去公园散步”",
            userPostsSummary = "12月7日 20:00 小明发了动态：“加班中\n好想喝奶茶” ← 你点赞了\n12月6日 21:00 小明发了动态：“晚安” ← 你点赞了",
        )
        val multilineHit = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MOMENTS, query = "晚风", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue("多行动态命中第二行时必须完整保留第一行发帖时间与内容", multilineHit.contains("今天去海边\n晚风好舒服"))
        assertFalse(multilineHit.contains("公园散步"))

        val balancedSmallLimit = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MOMENTS, query = null, limit = 2), nowMillis = nowMillis, zone = zone)
        assertTrue("limit=2 时双方均衡展示角色动态", balancedSmallLimit.contains("[你（林夕）发的朋友圈动态]："))
        assertTrue("limit=2 时绝不饿死用户动态", balancedSmallLimit.contains("[小明发的朋友圈动态（你有互动的）]："))
    }

    @Test fun pet_detail_other_pets_and_guards() = runTest {
        val svc = newService()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(petSystemEnabled = false)
        assertTrue(svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.PET), nowMillis = nowMillis, zone = zone).contains("未开启宠物系统"))

        coEvery { settingsRepo.getAppSettings() } returns AppSettings(petSystemEnabled = true)
        coEvery { petRepo.getForCharacter("c1") } returns null
        assertTrue(svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.PET), nowMillis = nowMillis, zone = zone).contains("还没有共同养宠物"))

        val myPet = CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 60, cleanliness = 70)
        val otherPet = CharacterPetEntity(uuid = "p2", name = "豆豆", speciesRaw = "dog", characterUuid = "c2")
        coEvery { petRepo.getForCharacter("c1") } returns myPet
        coEvery { petRepo.getAll() } returns listOf(myPet, otherPet)
        coEvery { characterRepo.get("c2") } returns sampleChar("c2", "苏晴")
        coEvery { petInventoryService.recentPetShopItemNames(nowMillis, zone, false) } returns listOf("猫薄荷球")

        val out = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.PET), nowMillis = nowMillis, zone = zone)
        assertTrue(out.contains("[宠物状态]"))
        assertTrue(out.contains("团子"))
        assertTrue(out.contains("饿了，需要喂食"))
        assertTrue(out.contains("猫薄荷球"))
        assertTrue(out.contains("苏晴 的 豆豆"))
    }

    @Test fun gifts_and_economy_enforce_strict_money_and_privacy_redline() = runTest {
        val svc = newService()
        val sensitiveGift = GiftRecordEntity(
            uuid = "g1",
            timestamp = nowMillis - 3_600_000L,
            senderType = "user",
            receiverCharacterUUID = "c1",
            giftItemId = "gift_custom_diy",
            pricePaid = 98765,
            isDIY = true,
            diyTitle = "星夜音乐盒",
            diyContent = "刻了你的名字",
            diyImagePath = "/data/user/0/com.situ.aichat/files/gift_diy/secret_path_99.jpg",
            senderMessage = "生日快乐",
            reactionText = "超喜欢！",
            affinityGain = 4321,
            relationshipImpactJSON = """{"closeness":777,"familiarity":888}""",
        )
        coEvery { giftDao.userGiftsToCharacterDesc("c1") } returns listOf(sensitiveGift)
        coEvery { giftDao.characterGiftsToUserDesc("c1") } returns emptyList()

        val giftOut = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.GIFTS, query = "音乐盒", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue(giftOut.contains("星夜音乐盒"))
        assertTrue(giftOut.contains("刻了你的名字"))
        assertTrue(giftOut.contains("生日快乐"))
        assertFalse("严禁泄漏 pricePaid", giftOut.contains("98765"))
        assertFalse("严禁泄漏 affinityGain", giftOut.contains("4321"))
        assertFalse("严禁泄漏 relationshipImpactJSON", giftOut.contains("closeness") || giftOut.contains("777"))
        assertFalse("严禁泄漏 diyImagePath", giftOut.contains("secret_path_99") || giftOut.contains("gift_diy"))

        coEvery { economicService.resolveChatState("c1", nowMillis, zone, false) } returns CharacterEconomicChatState(
            level = ChatEconomicPressureLevel.FRUGAL,
            recentEventSummaries = listOf("昨天:买了画材", "2 天前:交水电费"),
        )
        // 🟡-1 加固：带 query 时从宽池检索，即便 limit=1 也能命中靠后的第 3 条花销并按 limit 截断
        coEvery { economicService.recentEventSummaries("c1", nowMillis, any(), zone, false) } returns listOf(
            "今天:买咖啡", "昨天:交水电费", "3 天前:买了画材",
        )

        val econMatched = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.ECONOMY, query = "画材", limit = 1), nowMillis = nowMillis, zone = zone)
        assertTrue(econMatched.contains("压力档位:精打细算"))
        assertTrue("带 query 应先在全量近 7 天池中检索再按 limit 截断", econMatched.contains("3 天前:买了画材"))
        assertFalse(econMatched.contains("交水电费"))
        assertFalse("绝不暴露金币余额/月薪字段", econMatched.contains("coinBalance") || econMatched.contains("monthlySalary") || econMatched.contains("金币"))

        val econFallback = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.ECONOMY, query = "不存在", limit = 2), nowMillis = nowMillis, zone = zone)
        assertTrue(econFallback.contains("未找到包含「不存在」的花销记录"))
        assertTrue(econFallback.contains("买咖啡") && econFallback.contains("交水电费"))
        assertFalse("无命中回退亦应遵守 limit 截断", econFallback.contains("买了画材"))
    }

    @Test fun meeting_diary_seeds_orders_filters_falls_back_and_truncates() = runTest {
        val svc = newService()
        // 空行时兜底旧 blob
        coEvery { meetingRepo.byCharacter("c1") } returns emptyList()
        coEvery { characterRepo.get("c1") } returns sampleChar("c1", "林夕", legacyBlob = "【早期见面合并】共 2 次: 1/2 书店; 2/3 公园")
        val legacyOut = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY), nowMillis = nowMillis, zone = zone)
        assertTrue(legacyOut.contains("【早期见面合并】"))
        coVerify { meetingRepo.ensureSeeded("c1") }

        val m1 = OfflineMeetingMemoryEntity(
            uuid = "m1", characterUuid = "c1", kindRaw = "meeting",
            startedAtMillis = nowZdt.minusDays(10).toInstant().toEpochMilli(),
            location = "海边栈道", activity = "看日落", summary = "吹着海风聊了很久",
            createdAtMillis = 1L, updatedAtMillis = 1L,
        )
        val m2 = OfflineMeetingMemoryEntity(
            uuid = "m2", characterUuid = "c1", kindRaw = "meeting",
            startedAtMillis = nowZdt.minusDays(2).toInstant().toEpochMilli(),
            location = "老城咖啡馆", activity = "喝手冲", summary = "窗外下着小雨",
            createdAtMillis = 2L, updatedAtMillis = 2L,
        )
        coEvery { meetingRepo.byCharacter("c1") } returns listOf(m1, m2)

        val allOut = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue("最新见面排前", allOut.indexOf("老城咖啡馆") < allOut.indexOf("海边栈道"))
        assertTrue(allOut.contains("（共 2 次见面记录）"))

        val queryHit = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, query = "日落", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue(queryHit.contains("海边栈道"))
        assertFalse(queryHit.contains("老城咖啡馆"))

        val queryMiss = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, query = "雪山", limit = 1), nowMillis = nowMillis, zone = zone)
        assertTrue(queryMiss.startsWith("未找到包含「雪山」的见面日记，以下是最近 1 次完整见面回忆：\n"))
        assertTrue(queryMiss.contains("老城咖啡馆"))

        // 🟡-4 加固：query 命中 legacy 行不漏查，且 highlightsJson 解码后匹配（不被 JSON 括号误触发）
        val legacyRow = OfflineMeetingMemoryEntity(
            uuid = "leg1", characterUuid = "c1", kindRaw = "legacy",
            startedAtMillis = 0L, summary = "更早以前一起坐过摩天轮看夜景。",
            createdAtMillis = 0L, updatedAtMillis = 0L,
        )
        val mWithHighlight = m2.copy(highlightsJson = """["送了一束向日葵"]""")
        coEvery { meetingRepo.byCharacter("c1") } returns listOf(legacyRow, m1, mWithHighlight)

        val legacyHit = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, query = "摩天轮", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue("query 应能命中 legacy 行回忆", legacyHit.contains("坐过摩天轮看夜景"))
        assertFalse(legacyHit.contains("未找到包含"))

        val highlightHit = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, query = "向日葵", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue("query 应命中解码后的 highlightsJson", highlightHit.contains("老城咖啡馆"))

        val bracketMiss = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY, query = "[\"", limit = 5), nowMillis = nowMillis, zone = zone)
        assertTrue("JSON 语法符号不应误命中 highlightsJson", bracketMiss.startsWith("未找到包含「[\"」的见面日记"))

        // 超长 3,500 字截断守卫
        val hugeMeeting = m2.copy(uuid = "m3", summary = "长回忆内容".repeat(1_000))
        coEvery { meetingRepo.byCharacter("c1") } returns listOf(hugeMeeting)
        val capped = svc.query("c1", "小明", "林夕", GetLifeContextArgs(AgentLifeTopic.MEETING_DIARY), nowMillis = nowMillis, zone = zone)
        assertTrue("超长输出必须截断至 ≤ 3,500", capped.length <= AgentLifeContextService.MAX_OUTPUT_CHARS)
        assertTrue(capped.endsWith("\n…（已截断，可传更具体关键词或更小 limit 再查）"))
    }
}
