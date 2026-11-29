package com.situ.aichat.prompt.growth

import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.MilestoneDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AffectField
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.GrowthAnalysisMetadata
import com.situ.aichat.data.model.GrowthEventType
import com.situ.aichat.data.model.GrowthJson
import com.situ.aichat.data.model.GrowthLogEntry
import com.situ.aichat.data.model.IntentQueueState
import com.situ.aichat.data.model.PersonalitySpectrum
import com.situ.aichat.data.model.RelationshipQuality
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.CharacterWriteLock
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.maintenance.MaintenanceThrottleStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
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
 * 卷二 T1-4（E4）：验证 [GrowthAnalysisCoordinator] 修复硬编码 100 后，
 * 阶段跃迁（detectPhaseTransition）与闲置关系衰减（runIdleRelationshipDecay / applyRelationshipDecay）
 * 均严格按 settings.growthLogMaxCount（默认 150）保留成长日志，不再在 100 处误截断。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrowthLogRetentionTest {

    private val service = mockk<GrowthAnalysisService>()
    private val characterDao = mockk<CharacterDao>(relaxed = true)
    private val milestoneDao = mockk<MilestoneDao>(relaxed = true)
    private val settingsRepo = mockk<SettingsRepository>(relaxed = true)
    private val throttle = mockk<MaintenanceThrottleStore>(relaxed = true)
    private val affectKernel = AffectKernel(characterDao)
    private val intentKernel = IntentKernel(characterDao)
    private val now = 1_760_000_000_000L
    private val zone = ZoneId.of("Asia/Shanghai")
    private val coordinator = GrowthAnalysisCoordinator(
        service, characterDao, milestoneDao, CharacterWriteLock(), settingsRepo, throttle, affectKernel, intentKernel,
        Clock.fixed(Instant.ofEpochMilli(now), zone),
        mockk(relaxed = true),
    )
    private val config = ApiConfigValues(
        providerType = ApiProviderType.OPENAI_COMPATIBLE, apiKey = "k", baseUrl = "https://x", modelName = "m",
    )

    private fun seedLogs(count: Int): List<GrowthLogEntry> =
        (1..count).map { i ->
            GrowthLogEntry(timestamp = now - (count - i + 10) * 1000L, type = GrowthEventType.MAJOR_EVENT, summary = "历史足迹#$i")
        }

    @Test
    fun phaseTransition_retainsUpTo150Entries_insteadOfTruncatingAt100() = runBlocking {
        // 149 条历史日志 + 阶段跃迁写入「关系进入蜜月期」（共 150 条），不应被旧硬编码 100 截掉
        val quality = RelationshipQuality(
            familiarity = 60, trust = 60, closeness = 65, rapport = 60,
            respect = 60, funValue = 75, tension = 10, attachment = 50,
        )
        val character = CharacterEntity(
            uuid = "c-phase",
            name = "林初夏",
            creationDate = 0L,
            lastChatDate = now - 3_600_000L,
            personalitySpectrumJSON = GrowthJson.encode(PersonalitySpectrum.NEUTRAL),
            relationshipQualityJSON = GrowthJson.encode(quality),
            growthMetadataJSON = GrowthJson.encode(
                GrowthAnalysisMetadata(lastAnalysisDate = now - 7_200_000L, roundsSinceLastAnalysis = 25, currentPhase = null),
            ),
            growthLogJSON = GrowthJson.encodeGrowthLog(seedLogs(149)),
            intentQueueJSON = GrowthJson.encode(IntentQueueState()),
        )
        val field = AffectField(updatedAt = now, budgetDayStart = localDayStart(now, zone))
        coEvery { characterDao.getByUuid("c-phase") } returns character
        coEvery { characterDao.getAffectFieldJson("c-phase") } returns GrowthJson.encode(field)
        coEvery { characterDao.getIntentQueueJson("c-phase") } returns GrowthJson.encode(IntentQueueState())
        coEvery { milestoneDao.getForCharacter("c-phase") } returns emptyList()
        coEvery { service.collectAnalysisWindow("c-phase", any()) } returns AnalysisWindow(
            leadIn = emptyList(),
            fresh = listOf(MessageEntity(messageUUID = "m1", conversationUuid = "conv", roleRaw = "user", content = "hi", timestamp = now - 60_000L)),
        )
        coEvery {
            service.analyzeGrowth(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns GrowthAnalysisResult(
            personalityChanges = emptyMap(),
            relationshipChanges = emptyMap(),
            newInterests = emptyList(),
            interestHeatChanges = emptyMap(),
            events = emptyList(),
            narrative = "",
        )

        coordinator.analyzeAndPersist("c-phase", config, "用户", AppSettings())

        val logSlot = slot<String>()
        coVerify(exactly = 1) {
            characterDao.updateGrowthAnalysis("c-phase", any(), any(), any(), any(), capture(logSlot), any())
        }
        val written = GrowthJson.decodeGrowthLog(logSlot.captured)
        assertEquals(150, written.size)
        assertTrue(written.last().summary.contains("关系进入蜜月期"))
        assertEquals("历史足迹#1", written.first().summary)
    }

    @Test
    fun idleRelationshipDecay_retainsUpTo150Entries_insteadOfTruncatingAt100() = runBlocking {
        // 155 条历史日志 + 10 天未互动衰减写入 1 条 → 精确裁剪至 150 条，绝非 100 条
        val tenDaysMs = 10L * 86_400_000L
        val quality = RelationshipQuality(
            familiarity = 80, trust = 70, closeness = 80, rapport = 75,
            respect = 70, funValue = 70, tension = 25, attachment = 60,
        )
        val character = CharacterEntity(
            uuid = "c-decay",
            name = "顾言",
            creationDate = 0L,
            lastChatDate = now - tenDaysMs,
            personalitySpectrumJSON = GrowthJson.encode(PersonalitySpectrum.NEUTRAL),
            relationshipQualityJSON = GrowthJson.encode(quality),
            growthMetadataJSON = GrowthJson.encode(GrowthAnalysisMetadata()),
            growthLogJSON = GrowthJson.encodeGrowthLog(seedLogs(155)),
        )
        coEvery { throttle.isDue(any(), any(), any()) } returns true
        coEvery { settingsRepo.getAppSettings() } returns AppSettings()
        coEvery { characterDao.getAll() } returns listOf(character)
        coEvery { characterDao.getByUuid("c-decay") } returns character
        coEvery { milestoneDao.getForCharacter("c-decay") } returns emptyList()

        coordinator.runIdleRelationshipDecay(now = now, zone = zone)

        val logSlot = slot<String>()
        coVerify(exactly = 1) {
            characterDao.updateRelationshipDecay("c-decay", any(), any(), capture(logSlot), any())
        }
        val written = GrowthJson.decodeGrowthLog(logSlot.captured)
        assertEquals(150, written.size)
        assertTrue(written.last().summary.contains("关系维度自然衰减"))
    }
}
