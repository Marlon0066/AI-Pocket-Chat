package com.situ.aichat.pet

import android.content.Context
import com.situ.aichat.data.local.dao.ConversationDao
import com.situ.aichat.data.local.dao.PetDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MomentTriggerType
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.MomentRepository
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.data.repository.PetWriteLock
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.gift.GiftMomentQueueService
import com.situ.aichat.moments.MomentGenerationService
import com.situ.aichat.moments.MomentInteractionService
import com.situ.aichat.moments.MomentNewPostNotifier
import com.situ.aichat.prompt.schedule.CharacterSleepChecker
import com.situ.aichat.work.BackgroundScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-4：宠物温情高光朋友圈触发决策（4 类优先级 + 48h 硬冷却）与 `MomentGenerationService` 第 3 顺位回落测试。
 */
class PetWarmMomentQueueServiceTest {

    private val hourMs = 3_600_000L
    private val now = 1_764_576_000_000L

    private fun makePet(
        adoptedDate: Long = now - 200 * hourMs,
        growthLogs: List<PetGrowthLogEntry> = emptyList(),
        metadata: PetMetadata = PetMetadata.EMPTY,
    ) = CharacterPetEntity(
        uuid = "pet-1",
        name = "奶团",
        speciesRaw = "cat",
        personalityTypeRaw = "lively",
        growthStageRaw = "adult",
        adoptedDate = adoptedDate,
        petGrowthLogJson = PetJson.encodeGrowthLog(growthLogs),
        petMetadataJson = PetJson.encodeMetadata(metadata),
        characterUuid = "char-1",
    )

    @Test
    fun 四类高光优先级_迎新大于升阶大于学技大于纪念品() {
        val allFour = makePet(
            adoptedDate = now - 2 * hourMs,
            growthLogs = listOf(
                PetGrowthLogEntry(id = "g1", timestamp = now - 1 * hourMs, type = PetGrowthEventType.EVOLVED.raw, summary = "升阶成年"),
                PetGrowthLogEntry(id = "g2", timestamp = now - 1 * hourMs, type = PetGrowthEventType.TRICK_LEARNED.raw, summary = "学会转圈"),
            ),
            metadata = PetMetadata(
                souvenirs = listOf(PetSouvenir(id = "s1", name = "贝壳", emoji = "🐚", obtainedDate = now - 1 * hourMs)),
            ),
        )
        assertEquals(
            PetWarmMomentQueueService.WarmEventKind.ADOPTED,
            PetWarmMomentQueueService.resolveWarmBranch(allFour, now)?.kind,
        )

        val evolvedVsTrick = makePet(
            growthLogs = listOf(
                PetGrowthLogEntry(id = "g1", timestamp = now - 5 * hourMs, type = PetGrowthEventType.EVOLVED.raw, summary = "升阶成年"),
                PetGrowthLogEntry(id = "g2", timestamp = now - 1 * hourMs, type = PetGrowthEventType.TRICK_LEARNED.raw, summary = "学会转圈"),
            ),
        )
        assertEquals(
            PetWarmMomentQueueService.WarmEventKind.EVOLVED,
            PetWarmMomentQueueService.resolveWarmBranch(evolvedVsTrick, now)?.kind,
        )

        val trickVsSouvenir = makePet(
            growthLogs = listOf(
                PetGrowthLogEntry(id = "g2", timestamp = now - 3 * hourMs, type = PetGrowthEventType.TRICK_LEARNED.raw, summary = "学会转圈"),
            ),
            metadata = PetMetadata(
                souvenirs = listOf(PetSouvenir(id = "s1", name = "贝壳", emoji = "🐚", obtainedDate = now - 1 * hourMs)),
            ),
        )
        assertEquals(
            PetWarmMomentQueueService.WarmEventKind.TRICK_LEARNED,
            PetWarmMomentQueueService.resolveWarmBranch(trickVsSouvenir, now)?.kind,
        )

        val souvenirOnly = makePet(
            metadata = PetMetadata(
                souvenirs = listOf(PetSouvenir(id = "s1", name = "贝壳", emoji = "🐚", obtainedDate = now - 1 * hourMs)),
            ),
        )
        val branch = PetWarmMomentQueueService.resolveWarmBranch(souvenirOnly, now)
        assertNotNull(branch)
        assertEquals(PetWarmMomentQueueService.WarmEventKind.WALK_SOUVENIR, branch!!.kind)
        assertTrue(branch.promptHint.contains("[Pet Milestone Moment Inspiration]"))
    }

    @Test
    fun 四十八小时硬冷却内返回null_过冷却且有新事件才再次触发() {
        val coolingPet = makePet(
            metadata = PetMetadata(
                lastWarmMomentAt = now - 47 * hourMs,
                souvenirs = listOf(PetSouvenir(id = "s1", name = "松果", emoji = "🌰", obtainedDate = now - 1 * hourMs)),
            ),
        )
        assertNull("48h 冷却期内应静默拦截", PetWarmMomentQueueService.resolveWarmBranch(coolingPet, now))

        val cooledWithOldEvent = makePet(
            metadata = PetMetadata(
                lastWarmMomentAt = now - 49 * hourMs,
                souvenirs = listOf(PetSouvenir(id = "s1", name = "松果", emoji = "🌰", obtainedDate = now - 50 * hourMs)),
            ),
        )
        assertNull("无新事件不应重复晒旧事", PetWarmMomentQueueService.resolveWarmBranch(cooledWithOldEvent, now))

        val cooledWithNewEvent = makePet(
            metadata = PetMetadata(
                lastWarmMomentAt = now - 49 * hourMs,
                souvenirs = listOf(PetSouvenir(id = "s2", name = "四叶草", emoji = "🍀", obtainedDate = now - 2 * hourMs)),
            ),
        )
        assertEquals(
            PetWarmMomentQueueService.WarmEventKind.WALK_SOUVENIR,
            PetWarmMomentQueueService.resolveWarmBranch(cooledWithNewEvent, now)?.kind,
        )
    }

    @Test
    fun MomentGenerationService无礼物无贵价商店时回落温情分支并调用markPosted() = runBlocking {
        val context = mockk<Context>(relaxed = true)
        every { context.getString(any()) } returns "prompt"
        val contextLog = mockk<ContextLogService>(relaxed = true)
        coEvery {
            contextLog.completion(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns "奶团今天学会了新本领，一直在我脚边得意地转圈圈，太可爱啦。"
        val apiConfigRepo = mockk<ApiConfigRepository>()
        coEvery { apiConfigRepo.resolveConfigValues(any()) } returns mockk(relaxed = true)
        val character = CharacterEntity(uuid = "char-1", name = "小雨", creationDate = 0L)
        val characterRepo = mockk<CharacterRepository>()
        coEvery { characterRepo.get("char-1") } returns character
        val momentRepo = mockk<MomentRepository>(relaxed = true)
        coEvery { momentRepo.countPostsForCharacterSince(any(), any()) } returns 0
        coEvery { momentRepo.recentPostsForCharacter(any(), any()) } returns emptyList()
        coEvery { momentRepo.recentUserPosts(any()) } returns emptyList()
        val settingsRepo = mockk<SettingsRepository>()
        coEvery { settingsRepo.getAppSettings() } returns AppSettings(
            momentAutoPostFrequency = 2,
            petSystemEnabled = true,
            scheduleSystemEnabled = false,
        )
        val giftQueue = mockk<GiftMomentQueueService>()
        coEvery { giftQueue.resolveGiftBranch(any(), any()) } returns null
        val petShopQueue = mockk<PetShopMomentQueueService>()
        coEvery { petShopQueue.resolveMomentBranch(any(), any()) } returns null

        val pet = makePet(
            growthLogs = listOf(
                PetGrowthLogEntry(id = "g1", timestamp = now - hourMs, type = PetGrowthEventType.TRICK_LEARNED.raw, summary = "学会转圈"),
            ),
        )
        val petDao = mockk<PetDao>(relaxed = true)
        coEvery { petDao.getForCharacter("char-1") } returns pet
        coEvery { petDao.getByUuid("pet-1") } returns pet
        val petRepo = mockk<PetRepository>(relaxed = true)
        coEvery { petRepo.getForCharacter("char-1") } returns pet

        val warmQueue = PetWarmMomentQueueService(petDao, PetWriteLock())
        val service = MomentGenerationService(
            context = context,
            contextLog = contextLog,
            apiConfigRepo = apiConfigRepo,
            characterRepo = characterRepo,
            momentRepo = momentRepo,
            scheduleDao = mockk<ScheduleDao>(relaxed = true),
            sleepChecker = mockk<CharacterSleepChecker>(relaxed = true),
            settingsRepo = settingsRepo,
            interactionService = mockk<MomentInteractionService>(relaxed = true),
            backgroundScheduler = mockk<BackgroundScheduler>(relaxed = true),
            giftQueue = giftQueue,
            petShopQueue = petShopQueue,
            petRepository = petRepo,
            newPostNotifier = mockk<MomentNewPostNotifier>(relaxed = true),
            userProfileDao = mockk<UserProfileDao>(relaxed = true),
            conversationDao = mockk<ConversationDao>(relaxed = true),
        )
        service.bindPetWarmMomentQueue(warmQueue)

        service.catchUpPost("char-1", nowMillis = now)

        val savedPet = slot<CharacterPetEntity>()
        coVerify(exactly = 1) { momentRepo.upsert(match { it.triggerTypeRaw == MomentTriggerType.AUTO_DRAFT.raw }) }
        coVerify(exactly = 1) { petDao.upsert(capture(savedPet)) }
        assertEquals(now, savedPet.captured.metadata.lastWarmMomentAt)
    }
}
