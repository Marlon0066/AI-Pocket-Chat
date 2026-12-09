package com.situ.aichat.ui.character

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.CurrencyDao
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.MeetingAppointmentDao
import com.situ.aichat.data.local.dao.MessageDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.GiftRecordEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.DynamicInterest
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.GrowthLogEntry
import com.situ.aichat.data.model.PersonalitySpectrum
import com.situ.aichat.data.model.RelationshipQuality
import com.situ.aichat.data.model.StructuredMemory
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.OfflineMeetingMemoryRepository
import com.situ.aichat.data.repository.PromiseRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.profile.CompanionStats
import com.situ.aichat.profile.CompanionStatsService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * 性能卷一 · T2-10（E16）：[CharacterProfileViewModel] 流共享与 5 段 JSON 后台解码验证。
 *
 * 验证：
 * ① 同时收集全部 10+ 资料流时，`characterRepo.observe`、`messageDao.observeNonSystemForCharacter`、
 *    `giftDao.observeUserGiftsToCharacterDesc` 上游实际订阅次数均为 `1`；
 * ② 5 段 JSON（`dynamicInterests`、`growthLog`、`personalitySpectrum`、`relationshipQuality`、`structuredMemory`）
 *    均在 `Dispatchers.Default` 工作线程解码且产出正确数据（用 `first { ... }` + `withTimeout`，不靠 `advanceUntilIdle()`）；
 * ③ `characterFlow` 不盲加 `distinctUntilChanged()`，重复发射同值 character 时下游仍正常刷新。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CharacterProfileViewModelSharingTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `同时收集十余条资料流上游各仅1次订阅_五段JSON在后台解码_同值发射不被误吞`() = runBlocking {
        val callerThread = Thread.currentThread()
        val charSubCount = AtomicInteger(0)
        val msgSubCount = AtomicInteger(0)
        val giftSubCount = AtomicInteger(0)
        val statsComputeCount = AtomicInteger(0)

        val charUpstream = MutableSharedFlow<CharacterEntity?>(replay = 1)
        val msgUpstream = MutableStateFlow(12)
        val giftUpstream = MutableStateFlow(
            listOf(GiftRecordEntity(uuid = "g1", timestamp = 1_000L, giftItemId = "gift_tea", pricePaid = 20)),
        )

        val character = CharacterEntity(
            uuid = "c1",
            name = "林夕",
            creationDate = 100L,
            dynamicInterestsJSON = GrowthJson.encodeDynamicInterests(listOf(DynamicInterest(name = "观星", heat = 80))),
            growthLogJSON = GrowthJson.encodeGrowthLog(listOf(GrowthLogEntry(timestamp = 1_000L, summary = "聊得很投缘"))),
            personalitySpectrumJSON = GrowthJson.encode(PersonalitySpectrum(warmth = 88)),
            relationshipQualityJSON = GrowthJson.encode(RelationshipQuality(trust = 77)),
            structuredMemoryJSON = StructuredMemory(nicknameFromChar = "小星").encode(),
        )
        charUpstream.emit(character)

        val characterRepo = mockk<CharacterRepository>(relaxed = true)
        every { characterRepo.observe("c1") } returns charUpstream.onStart { charSubCount.incrementAndGet() }
        every { characterRepo.observeMilestones("c1") } returns flowOf(emptyList())

        val messageDao = mockk<MessageDao>(relaxed = true)
        every { messageDao.observeNonSystemForCharacter("c1") } returns msgUpstream.onStart { msgSubCount.incrementAndGet() }
        coEvery { messageDao.nonEmptyTimestampsForCharacter("c1") } returns listOf(1_000L, 2_000L)

        val giftDao = mockk<GiftDao>(relaxed = true)
        every { giftDao.observeUserGiftsToCharacterDesc("c1") } returns giftUpstream.onStart { giftSubCount.incrementAndGet() }

        val statsService = mockk<CompanionStatsService>(relaxed = true)
        coEvery { statsService.compute(any(), any()) } coAnswers {
            statsComputeCount.incrementAndGet()
            mockk<CompanionStats>(relaxed = true)
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        every { settingsRepo.appSettings } returns MutableStateFlow(AppSettings(scheduleSystemEnabled = false))

        val decodeThreads = Collections.synchronizedList(mutableListOf<Pair<String, Thread>>())
        mockkObject(GrowthJson)
        mockkObject(StructuredMemory.Companion)
        try {
            every { GrowthJson.decodeDynamicInterests(any()) } answers {
                decodeThreads += "dynamicInterests" to Thread.currentThread()
                callOriginal()
            }
            every { GrowthJson.decodeGrowthLog(any()) } answers {
                decodeThreads += "growthLog" to Thread.currentThread()
                callOriginal()
            }
            every { GrowthJson.decodePersonalitySpectrum(any()) } answers {
                decodeThreads += "personalitySpectrum" to Thread.currentThread()
                callOriginal()
            }
            every { GrowthJson.decodeRelationshipQuality(any()) } answers {
                decodeThreads += "relationshipQuality" to Thread.currentThread()
                callOriginal()
            }
            every { StructuredMemory.decode(any()) } answers {
                decodeThreads += "structuredMemory" to Thread.currentThread()
                callOriginal()
            }

            val vm = CharacterProfileViewModel(
                savedStateHandle = SavedStateHandle(mapOf(CharacterProfileViewModel.ARG_CHARACTER_UUID to "c1")),
                characterRepo = characterRepo,
                messageDao = messageDao,
                giftDao = giftDao,
                meetingAppointmentDao = mockk<MeetingAppointmentDao>(relaxed = true),
                currencyDao = mockk<CurrencyDao>(relaxed = true),
                scheduleDao = mockk<ScheduleDao>(relaxed = true),
                settingsRepo = settingsRepo,
                promiseRepository = mockk<PromiseRepository>(relaxed = true),
                scheduleCoordinator = mockk(relaxed = true),
                companionStatsService = statsService,
                offlineExtractor = mockk(relaxed = true),
                offlineRetryCoordinator = mockk(relaxed = true),
                salaryPayoutService = mockk(relaxed = true),
                economyLastViewed = mockk(relaxed = true),
                conversationRepo = mockk<ConversationRepository>(relaxed = true),
                manualMemoryOrganize = mockk(relaxed = true),
                offlineMeetingMemoryRepository = mockk<OfflineMeetingMemoryRepository>(relaxed = true),
            )

            // 同步启动 11 个收集器，模拟完整角色资料页同时观察全部卡片状态
            val jobs = listOf(
                launch { vm.character.collect { } },
                launch { vm.stats.collect { } },
                launch { vm.receivedGifts.collect { } },
                launch { vm.impressionTags.collect { } },
                launch { vm.dynamicInterests.collect { } },
                launch { vm.growthLog.collect { } },
                launch { vm.personalitySpectrum.collect { } },
                launch { vm.relationshipQuality.collect { } },
                launch { vm.structuredMemory.collect { } },
                launch { vm.memoryStats.collect { } },
                launch { vm.offlineSessions.collect { } },
            )
            try {
                val interests = withTimeout(5_000L) { vm.dynamicInterests.first { it.isNotEmpty() } }
                val logs = withTimeout(5_000L) { vm.growthLog.first { it.isNotEmpty() } }
                val spectrum = withTimeout(5_000L) { vm.personalitySpectrum.first { it.warmth == 88 } }
                val quality = withTimeout(5_000L) { vm.relationshipQuality.first { it.trust == 77 } }
                val mem = withTimeout(5_000L) { vm.structuredMemory.first { it.nicknameFromChar == "小星" } }
                withTimeout(5_000L) { vm.stats.first { it != null } }

                assertEquals("观星", interests.single().name)
                assertEquals("聊得很投缘", logs.single().summary)
                assertEquals(88, spectrum.warmth)
                assertEquals(77, quality.trust)
                assertEquals("小星", mem.nicknameFromChar)

                // 上游 3 条 Room 流各仅建立 1 条订阅
                assertEquals("characterRepo.observe 上游应仅 1 次订阅", 1, charSubCount.get())
                assertEquals("messageDao.observeNonSystemForCharacter 上游应仅 1 次订阅", 1, msgSubCount.get())
                assertEquals("giftDao.observeUserGiftsToCharacterDesc 上游应仅 1 次订阅", 1, giftSubCount.get())

                // 全部 5 段 JSON 解码均运行在工作线程（非调用方线程）
                val decodedNames = decodeThreads.map { it.first }.toSet()
                assertEquals(
                    setOf("dynamicInterests", "growthLog", "personalitySpectrum", "relationshipQuality", "structuredMemory"),
                    decodedNames,
                )
                assertTrue("5 段 JSON 解码不得落在调用方线程：$decodeThreads", decodeThreads.none { it.second === callerThread })

                // 验证 characterFlow 未盲加 distinctUntilChanged()：再次发射同值 character 仍驱动下游重算
                val countBefore = statsComputeCount.get()
                assertTrue("首轮应已实际执行过 statsService.compute", countBefore >= 1)
                charUpstream.emit(character.copy())
                withTimeout(5_000L) {
                    while (statsComputeCount.get() <= countBefore) {
                        kotlinx.coroutines.delay(10)
                    }
                }
                assertTrue("同值 character 重发后下游 stats 应照常重算", statsComputeCount.get() > countBefore)
            } finally {
                jobs.forEach { it.cancelAndJoin() }
                vm.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
                vm.viewModelScope.cancel()
            }
        } finally {
            unmockkObject(GrowthJson)
            unmockkObject(StructuredMemory.Companion)
        }
    }
}
