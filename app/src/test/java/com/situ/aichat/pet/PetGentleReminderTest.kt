package com.situ.aichat.pet

import com.situ.aichat.data.local.dao.NotificationTemplateDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.NotificationAlarmScheduler
import com.situ.aichat.notification.NotificationPayload
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-6：宠物温柔陪伴通知重构单测（免打扰跨午夜顺延 / 散步归来优先 / 角色静音守卫 / 共育轻拍 / 4 类清理键）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class PetGentleReminderTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun deferPastQuietHours_白昼原样返回_跨午夜顺延至静默结束_关开关不顺延() {
        val quietSettings = AppSettings(
            quietHoursEnabled = true,
            quietHoursStartMinute = 23 * 60, // 23:00
            quietHoursEndMinute = 7 * 60 + 30, // 07:30
        )

        // 白昼 14:15 → 原样返回
        val daytime = epoch(2026, 12, 1, 14, 15)
        assertEquals(daytime, PetReminderPredictor.deferPastQuietHours(daytime, quietSettings, zone))

        // 深夜 23:30 → 顺延至次日 07:30
        val lateNight = epoch(2026, 12, 1, 23, 30)
        val expectedNextMorning = epoch(2026, 12, 2, 7, 30)
        assertEquals(expectedNextMorning, PetReminderPredictor.deferPastQuietHours(lateNight, quietSettings, zone))

        // 凌晨 03:00 → 顺延至当日 07:30
        val earlyMorning = epoch(2026, 12, 2, 3, 0)
        val expectedSameMorning = epoch(2026, 12, 2, 7, 30)
        assertEquals(expectedSameMorning, PetReminderPredictor.deferPastQuietHours(earlyMorning, quietSettings, zone))

        // 关闭免打扰 → 不顺延
        val disabledSettings = quietSettings.copy(quietHoursEnabled = false)
        assertEquals(lateNight, PetReminderPredictor.deferPastQuietHours(lateNight, disabledSettings, zone))
    }

    @Test
    fun computePlan正在散步时优先产出散步归来计划_精准到walkStart加walkDurationMs() {
        val now = epoch(2026, 12, 1, 15, 0)
        val walkStart = now - 5 * 60_000L
        val walkDur = 15 * 60_000L
        val walkingPet = CharacterPetEntity(
            uuid = "p-walk",
            name = "奶团",
            characterUuid = "c1",
            hunger = 80, // 即使已饿也应优先散步归来
            lastInteractionDate = null, // 无互动记录也应支持散步归来
            petMetadataJson = PetJson.encodeMetadata(
                PetMetadata(walkStartTime = walkStart, walkDurationMs = walkDur),
            ),
        )

        val plan = PetReminderPredictor.computePlan(walkingPet, AppSettings(), now)
        assertNotNull(plan)
        assertEquals(PetReminderPredictor.CATEGORY_WALK_DONE, plan!!.category)
        assertEquals(walkStart + walkDur, plan.fireAtMillis)
    }

    @Test
    fun reschedule角色静音时撤4类闹钟且零次排程() = runBlocking {
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        coEvery { settingsRepo.isCharacterNotificationEnabled("c1") } returns false
        val alarmScheduler = mockk<NotificationAlarmScheduler>(relaxed = true)
        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        val scheduler = PetReminderScheduler(
            context = RuntimeEnvironment.getApplication(),
            settingsRepo = settingsRepo,
            petRepository = mockk<PetRepository>(relaxed = true),
            characterRepository = characterRepo,
            templateDao = mockk<NotificationTemplateDao>(relaxed = true),
            alarmScheduler = alarmScheduler,
        )
        val now = epoch(2026, 12, 1, 12, 0)
        val pet = CharacterPetEntity(
            uuid = "p1", name = "奶团", characterUuid = "c1", hunger = 80, lastInteractionDate = now,
        )

        scheduler.reschedule(pet, AppSettings(petSystemEnabled = true, quietHoursEnabled = false), now, zone)

        verify(exactly = 4) { alarmScheduler.cancel(any()) }
        verify(exactly = 0) { alarmScheduler.scheduleExact(any(), any(), any()) }
    }

    @Test
    fun reschedule共育轻拍早于饥饿预测时排CO_PARENT并带角色与宠物名_且purge覆盖4类键() = runBlocking {
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        coEvery { settingsRepo.isCharacterNotificationEnabled("c1") } returns true
        val characterRepo = mockk<CharacterRepository>()
        coEvery { characterRepo.get("c1") } returns CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
        val alarmScheduler = mockk<NotificationAlarmScheduler>(relaxed = true)
        val payloadSlot = slot<NotificationPayload>()
        every { alarmScheduler.scheduleExact(any(), any(), capture(payloadSlot)) } returns Unit

        val scheduler = PetReminderScheduler(
            context = RuntimeEnvironment.getApplication(),
            settingsRepo = settingsRepo,
            petRepository = mockk<PetRepository>(relaxed = true),
            characterRepository = characterRepo,
            templateDao = mockk<NotificationTemplateDao>(relaxed = true),
            alarmScheduler = alarmScheduler,
        )

        // 饥饿=0，衰减 2/h → 饥饿预测 35h 后；共育轻拍 12h 后（更早！）
        val now = epoch(2026, 12, 1, 10, 0)
        val pet = CharacterPetEntity(
            uuid = "p1",
            name = "奶团",
            characterUuid = "c1",
            hunger = 0,
            lastInteractionDate = now,
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(lastDecayDate = now)),
        )

        scheduler.reschedule(pet, AppSettings(petSystemEnabled = true, quietHoursEnabled = false), now, zone)

        verify(exactly = 1) {
            alarmScheduler.scheduleExact(
                "aichat_pet_c1_${PetReminderPredictor.CATEGORY_CO_PARENT}",
                now + PetReminderPredictor.CO_PARENT_NOTICE_DELAY_MS,
                any(),
            )
        }
        assertTrue(payloadSlot.captured.body.contains("小雨"))
        assertTrue(payloadSlot.captured.body.contains("奶团"))

        // 验证 purgeRequestKeys 覆盖全部 4 类键
        val keys = PetReminderScheduler.purgeRequestKeys("c1")
        assertEquals(4, keys.size)
        assertTrue(keys.any { it.endsWith(PetReminderPredictor.CATEGORY_HUNGRY) })
        assertTrue(keys.any { it.endsWith(PetReminderPredictor.CATEGORY_SICK) })
        assertTrue(keys.any { it.endsWith(PetReminderPredictor.CATEGORY_WALK_DONE) })
        assertTrue(keys.any { it.endsWith(PetReminderPredictor.CATEGORY_CO_PARENT) })
    }
}
