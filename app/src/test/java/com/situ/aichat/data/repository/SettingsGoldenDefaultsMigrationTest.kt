package com.situ.aichat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.prompt.growth.AnalysisPacing
import com.situ.aichat.ui.chat.ChatMessageDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 卷二 T1-1（E1）：独立字面量断言 10 项黄金默认值 + 平衡档见面预算 1500、
 * [SettingsRepository.migrateGoldenDefaultsV1Once] 原子收敛与二次幂等、
 * 以及 [SettingsPreferences.migrateBottomNavOpacityV1Once] 收敛旧 0.88f 至 0.90f。
 */
class SettingsGoldenDefaultsMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var repo: SettingsRepository
    private lateinit var prefs: SettingsPreferences

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tmp.root, "golden_defaults.preferences_pb") },
        )
        repo = SettingsRepository(store)
        prefs = SettingsPreferences(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun goldenDefaults_allTenValuesAndMeetingBudgetAreLocked() = runBlocking {
        val fresh = repo.appSettings.first()
        val model = AppSettings()
        assertEquals(model, fresh)

        // 独立字面量反推规格，不照搬实现常量
        assertTrue(fresh.progressiveCompressionEnabled)
        assertEquals(1.2f, ChatMessageDispatcher.MIN_WAIT_SECONDS, 1e-4f)
        assertEquals(3.2f, ChatMessageDispatcher.MAX_WAIT_SECONDS, 1e-4f)
        assertEquals(1.8f, ChatMessageDispatcher.DEFAULT_WAIT_SECONDS, 1e-4f)
        assertEquals(1, fresh.momentCommentDelay)
        assertTrue(fresh.momentAutoLikeEnabled)
        assertEquals(2, fresh.diaryCommentDelay)
        assertEquals(25, fresh.growthAnalysisInterval)
        assertEquals(20, AnalysisPacing.GROWTH_SECOND_STEP)
        assertEquals(150, fresh.growthLogMaxCount)
        assertEquals(21, fresh.interestCooldownDays)
        assertEquals(200, fresh.moodHistoryMaxCount)
        assertEquals(30, fresh.memorySummaryCooldownMinutes)
        assertEquals(0.90f, prefs.bottomNavOpacity.first(), 1e-4f)
        assertEquals(1500, fresh.meetingMemoryMaxLength)
    }

    @Test
    fun migrateGoldenDefaultsV1Once_convergesLegacyValuesAndUpgradesDefault1200() = runBlocking {
        store.edit { p ->
            p[SettingsRepository.KEY_PROGRESSIVE_COMPRESSION] = false
            p[SettingsRepository.KEY_MOMENT_COMMENT_DELAY] = 3
            p[SettingsRepository.KEY_MOMENT_AUTO_LIKE] = false
            p[SettingsRepository.KEY_DIARY_COMMENT_DELAY] = 5
            p[SettingsRepository.KEY_GROWTH_ANALYSIS_INTERVAL] = 30
            p[SettingsRepository.KEY_GROWTH_LOG_MAX_COUNT] = 100
            p[SettingsRepository.KEY_INTEREST_COOLDOWN_DAYS] = 14
            p[SettingsRepository.KEY_MOOD_HISTORY_MAX_COUNT] = 80
            p[SettingsRepository.KEY_MEMORY_SUMMARY_COOLDOWN_MINUTES] = 15
            p[SettingsRepository.KEY_MEETING_MEMORY_MAX_LENGTH] = 1200
        }

        repo.migrateGoldenDefaultsV1Once()

        val migrated = repo.appSettings.first()
        assertTrue(migrated.progressiveCompressionEnabled)
        assertEquals(1, migrated.momentCommentDelay)
        assertTrue(migrated.momentAutoLikeEnabled)
        assertEquals(2, migrated.diaryCommentDelay)
        assertEquals(25, migrated.growthAnalysisInterval)
        assertEquals(150, migrated.growthLogMaxCount)
        assertEquals(21, migrated.interestCooldownDays)
        assertEquals(200, migrated.moodHistoryMaxCount)
        assertEquals(30, migrated.memorySummaryCooldownMinutes)
        assertEquals(1500, migrated.meetingMemoryMaxLength)
    }

    @Test
    fun migrateGoldenDefaultsV1Once_preservesCustomMeetingBudget_andIsIdempotent() = runBlocking {
        store.edit { p ->
            p[SettingsRepository.KEY_PROGRESSIVE_COMPRESSION] = false
            p[SettingsRepository.KEY_MEETING_MEMORY_MAX_LENGTH] = 2000
        }

        repo.migrateGoldenDefaultsV1Once()
        val firstPass = repo.appSettings.first()
        assertTrue(firstPass.progressiveCompressionEnabled)
        assertEquals(2000, firstPass.meetingMemoryMaxLength)

        // 二次执行完全幂等零写：即便底层被备份/setter 改过也不再被迁移覆盖
        repo.setMomentCommentDelay(4)
        repo.setMeetingMemoryMaxLength(1200)
        repo.migrateGoldenDefaultsV1Once()

        val secondPass = repo.appSettings.first()
        assertEquals(4, secondPass.momentCommentDelay)
        assertEquals(1200, secondPass.meetingMemoryMaxLength)
    }

    @Test
    fun migrateBottomNavOpacityV1Once_convergesLegacy088To090_andIsIdempotent() = runBlocking {
        prefs.setBottomNavOpacity(0.88f)
        assertEquals(0.88f, prefs.bottomNavOpacity.first(), 1e-4f)

        prefs.migrateBottomNavOpacityV1Once()
        assertEquals(0.90f, prefs.bottomNavOpacity.first(), 1e-4f)

        // 二次调用完全幂等零写
        prefs.setBottomNavOpacity(0.77f)
        prefs.migrateBottomNavOpacityV1Once()
        assertEquals(0.77f, prefs.bottomNavOpacity.first(), 1e-4f)
    }
}
