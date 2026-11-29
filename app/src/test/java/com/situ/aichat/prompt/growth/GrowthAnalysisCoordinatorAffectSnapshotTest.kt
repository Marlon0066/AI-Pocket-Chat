package com.situ.aichat.prompt.growth

import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.MilestoneDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AffectField
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.GrowthAnalysisMetadata
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.MoodHistoryEntry
import com.situ.aichat.data.model.PersonalitySpectrum
import com.situ.aichat.data.model.RelationshipQuality
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.CharacterWriteLock
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.maintenance.MaintenanceThrottleStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * [GrowthAnalysisCoordinator] 分析落场后追加 `affect:` 低频快照行为测试（在线情绪标签卸载卷一 T2-2 / E9）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrowthAnalysisCoordinatorAffectSnapshotTest {

    private val now = 1_760_000_000_000L
    private val zone = ZoneId.of("Asia/Shanghai")
    private val service = mockk<GrowthAnalysisService>()
    private val characterDao = mockk<CharacterDao>(relaxed = true)
    private val milestoneDao = mockk<MilestoneDao>(relaxed = true)
    private val writeLock = CharacterWriteLock()
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val throttle = mockk<MaintenanceThrottleStore>(relaxed = true)
    private val affectKernel = AffectKernel(characterDao)
    private val intentKernel = IntentKernel(characterDao)
    private val characterRepo = mockk<CharacterRepository>(relaxed = true)

    private val coordinator = GrowthAnalysisCoordinator(
        service = service,
        characterDao = characterDao,
        milestoneDao = milestoneDao,
        characterWriteLock = writeLock,
        settingsRepo = settingsRepo,
        throttleStore = throttle,
        affectKernel = affectKernel,
        intentKernel = intentKernel,
        clock = Clock.fixed(Instant.ofEpochMilli(now), zone),
        characterRepo = characterRepo,
    )

    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE,
        apiKey = "k",
        baseUrl = "https://x",
        modelName = "m",
    )

    private fun stubAnalysis(initialValence: Int) {
        val character = CharacterEntity(
            uuid = "u",
            name = "夏晴子",
            creationDate = 0L,
            personalitySpectrumJSON = GrowthJson.encode(PersonalitySpectrum.NEUTRAL),
            relationshipQualityJSON = GrowthJson.encode(RelationshipQuality()),
            growthMetadataJSON = GrowthJson.encode(GrowthAnalysisMetadata(lastAnalysisDate = now - 3_600_000L)),
        )
        val initialField = AffectField(
            valence = initialValence,
            updatedAt = now,
            budgetDayStart = localDayStart(now, zone),
        )
        coEvery { characterDao.getByUuid("u") } returns character
        coEvery { characterDao.getAffectFieldJson("u") } returns GrowthJson.encode(initialField)
        coEvery { characterDao.getIntentQueueJson("u") } returns ""
        coEvery { service.collectAnalysisWindow("u", any()) } returns AnalysisWindow(
            leadIn = emptyList(),
            fresh = listOf(
                MessageEntity(messageUUID = "m1", conversationUuid = "c", roleRaw = "user", content = "hi", timestamp = now - 1000L),
            ),
        )
        coEvery {
            service.analyzeGrowth(
                messages = any(), characterName = any(), spectrum = any(), quality = any(),
                interests = any(), config = any(), userName = any(), scheduleSystemEnabled = any(),
                characterUuid = any(), nowMillis = any(), leadInMessageCount = any(),
                customGainLabels = any(), intentSection = any(),
            )
        } returns GrowthAnalysisResult(
            personalityChanges = emptyMap(),
            relationshipChanges = emptyMap(),
            newInterests = emptyList(),
            interestHeatChanges = emptyMap(),
            events = emptyList(),
            narrative = "聊了一会儿",
        )
    }

    @Test
    fun `分析落场后退出写锁并追加低频 affect 快照`() = runTest {
        stubAnalysis(initialValence = -25)
        var lockFreeDuringAppend = false
        val entrySlot = slot<MoodHistoryEntry>()
        coEvery { characterRepo.appendMoodHistory("u", capture(entrySlot), AppSettings.DEFAULT_MOOD_HISTORY_MAX_COUNT) } coAnswers {
            // 验证此时 CharacterWriteLock 已释放（非嵌套可立即再获取）
            writeLock.withCharacterLock("u") { lockFreeDuringAppend = true }
        }

        coordinator.analyzeAndPersist("u", config, "小明", AppSettings())

        assertTrue("appendMoodHistory 必须在 CharacterWriteLock 释放后调用", lockFreeDuringAppend)
        assertEquals("affect:$now", entrySlot.captured.id)
        assertEquals(now, entrySlot.captured.timestamp)
        assertEquals("red", entrySlot.captured.colorName)
        assertEquals("😔", entrySlot.captured.emoji)
        assertEquals("情绪低落", entrySlot.captured.text)
    }

    @Test
    fun `E9_追加快照抛异常时不阻断且不回滚成长分析落库`() = runTest {
        stubAnalysis(initialValence = -25)
        coEvery { characterRepo.appendMoodHistory(any(), any(), any()) } throws IllegalStateException("disk busy")

        val res = coordinator.analyzeAndPersist("u", config, "小明", AppSettings())

        assertEquals("聊了一会儿", res.narrative)
        coVerify(exactly = 1) {
            characterDao.updateGrowthAnalysis("u", any(), any(), any(), any(), any(), any())
        }
        coVerify(exactly = 1) { characterDao.updateAffectField("u", any()) }
    }

    @Test
    fun `追加快照遇协程取消时原样重抛 CancellationException`() = runTest {
        stubAnalysis(initialValence = 0)
        coEvery { characterRepo.appendMoodHistory(any(), any(), any()) } throws CancellationException("cancelled")

        val err = runCatching {
            coordinator.analyzeAndPersist("u", config, "小明", AppSettings())
        }.exceptionOrNull()

        assertTrue("CancellationException 必须重抛", err is CancellationException)
    }
}
