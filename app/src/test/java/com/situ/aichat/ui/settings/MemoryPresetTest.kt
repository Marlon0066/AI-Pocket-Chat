package com.situ.aichat.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 卷二 T1-5（E5）：独立字面量反推 [MemoryPreset] 三档 7 项参数、
 * [MemoryPreset.detectOrNull] 全命中与单字段偏移返回 null、以及 [SettingsRepository.applyMemoryPreset] 原子批写。
 */
class MemoryPresetTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tmp.root, "mem_preset.preferences_pb") },
        )
        repo = SettingsRepository(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun presetParameters_matchLockedSpecLiterals() {
        assertEquals(listOf(20, 12, 3000, 40, 2, 800, 68), MemoryPreset.LITE.tuple())
        assertEquals(listOf(30, 10, 5000, 30, 3, 1500, 65), MemoryPreset.BALANCED.tuple())
        assertEquals(listOf(45, 15, 8000, 25, 5, 2500, 62), MemoryPreset.DEEP.tuple())
    }

    @Test
    fun detectOrNull_matchesAllThreePresetsAndDefaultAppSettings() {
        assertEquals(MemoryPreset.BALANCED, MemoryPreset.detectOrNull(AppSettings()))

        for (preset in MemoryPreset.entries) {
            val s = AppSettings(
                shortTermMemoryLength = preset.shortTermLength,
                autoSummarizeInterval = preset.autoSummarizeInterval,
                memorySummaryMaxLength = preset.summaryMaxLength,
                structuredMemoryInterval = preset.structuredInterval,
                meetingMemoryInjectCount = preset.meetingInjectCount,
                meetingMemoryMaxLength = preset.meetingMaxLength,
                vectorSearchThreshold = preset.vectorThreshold,
            )
            assertEquals(preset, MemoryPreset.detectOrNull(s))
        }
    }

    @Test
    fun detectOrNull_returnsNullWhenAnyOfTheSevenFieldsDeviates() {
        val base = AppSettings()
        assertNull(MemoryPreset.detectOrNull(base.copy(shortTermMemoryLength = 31)))
        assertNull(MemoryPreset.detectOrNull(base.copy(autoSummarizeInterval = 11)))
        assertNull(MemoryPreset.detectOrNull(base.copy(memorySummaryMaxLength = 4900)))
        assertNull(MemoryPreset.detectOrNull(base.copy(structuredMemoryInterval = 29)))
        assertNull(MemoryPreset.detectOrNull(base.copy(meetingMemoryInjectCount = 4)))
        assertNull(MemoryPreset.detectOrNull(base.copy(meetingMemoryMaxLength = 1400)))
        assertNull(MemoryPreset.detectOrNull(base.copy(vectorSearchThreshold = 60)))
    }

    @Test
    fun repositoryApplyMemoryPreset_writesAllSevenFieldsAtomically() = runBlocking {
        val target = MemoryPreset.DEEP
        repo.applyMemoryPreset(
            shortTermLength = target.shortTermLength,
            autoSummarizeInterval = target.autoSummarizeInterval,
            summaryMaxLength = target.summaryMaxLength,
            structuredInterval = target.structuredInterval,
            meetingInjectCount = target.meetingInjectCount,
            meetingMaxLength = target.meetingMaxLength,
            vectorThreshold = target.vectorThreshold,
        )
        val loaded = repo.appSettings.first()
        assertEquals(MemoryPreset.DEEP, MemoryPreset.detectOrNull(loaded))
        assertEquals(45, loaded.shortTermMemoryLength)
        assertEquals(15, loaded.autoSummarizeInterval)
        assertEquals(8000, loaded.memorySummaryMaxLength)
        assertEquals(25, loaded.structuredMemoryInterval)
        assertEquals(5, loaded.meetingMemoryInjectCount)
        assertEquals(2500, loaded.meetingMemoryMaxLength)
        assertEquals(62, loaded.vectorSearchThreshold)
    }

    private fun MemoryPreset.tuple() = listOf(
        shortTermLength,
        autoSummarizeInterval,
        summaryMaxLength,
        structuredInterval,
        meetingInjectCount,
        meetingMaxLength,
        vectorThreshold,
    )
}
