package com.situ.aichat.prompt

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * T2-3 迁移段（卷二 §3.6 / §5 E17 / §7）：
 * 1. `defaultModules()` 中 `STICKER_LIBRARY` 已在 `OUR_DAYS` 之后、`CALENDAR_AWARENESS` 之前；
 * 2. `migrateStickerBeforeSchedule` / `migratePromptModuleCacheOrder` 将老序（排在日程/朋友圈后）归位并重排 PREFIX 连续序且零并列；
 * 3. 用户手改至 SUFFIX 或已在日程/朋友圈前 → 不动；幂等；
 * 4. 真 DataStore `SettingsRepository.migratePromptModuleCacheOrderOnce`（含 once 守卫不覆盖后续手改）与 `applyBackupSettings` 链式补迁。
 */
class PromptModuleCacheOrderMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "cache_order.preferences_pb") })
        repo = SettingsRepository(store)
    }

    @After
    fun tearDown() = scope.cancel()

    /** 老序：STICKER_LIBRARY 在 PREFIX 但 sortOrder 排在 MOMENTS_CONTEXT 与 GENERAL_INSTRUCTIONS 之后（16）。 */
    private fun legacyOrderModules(): List<PromptModule> {
        val base = PromptModuleService.defaultModules().toMutableList()
        val sticker = base.removeAt(base.indexOfFirst { it.systemModuleType == SystemModuleType.STICKER_LIBRARY })
        val genIdx = base.indexOfFirst { it.systemModuleType == SystemModuleType.GENERAL_INSTRUCTIONS }
        base.add(genIdx + 1, sticker)
        return base.mapIndexed { idx, m -> m.copy(sortOrder = idx) }
    }

    @Test
    fun defaultModules_placesStickerRightAfterOurDaysAndBeforeCalendar() {
        val prefix = PromptModuleService.defaultModules()
            .filter { it.position == PromptModulePosition.PREFIX }
            .sortedBy { it.sortOrder }
        val ourIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.OUR_DAYS }
        val stickerIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }
        val calIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.CALENDAR_AWARENESS }
        assertEquals("STICKER_LIBRARY 紧随 OUR_DAYS", ourIdx + 1, stickerIdx)
        assertEquals("STICKER_LIBRARY 紧邻 CALENDAR_AWARENESS 之前", calIdx - 1, stickerIdx)
        // 默认序运行迁移应返回 null（零改动）
        assertNull(PromptModuleService.migratePromptModuleCacheOrder(PromptModuleService.encodeModules(PromptModuleService.defaultModules()), ""))
    }

    @Test
    fun legacyOrder_migratesStickerBeforeCalendar_prefixConsecutive_noTies_idempotent() {
        val mods = legacyOrderModules().toMutableList()
        assertTrue(PromptModuleService.migrateStickerBeforeSchedule(mods))

        val prefix = mods.filter { it.position == PromptModulePosition.PREFIX }.sortedBy { it.sortOrder }
        assertEquals("PREFIX sortOrder 连续 0..N-1", (0 until prefix.size).toList(), prefix.map { it.sortOrder })
        assertEquals("全局无并列 sortOrder", mods.size, mods.map { it.sortOrder }.toSet().size)

        val ourIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.OUR_DAYS }
        val stickerIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }
        val calIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.CALENDAR_AWARENESS }
        val schedIdx = prefix.indexOfFirst { it.systemModuleType == SystemModuleType.SCHEDULE_AWARENESS }
        assertEquals(ourIdx + 1, stickerIdx)
        assertEquals(calIdx - 1, stickerIdx)
        assertTrue(stickerIdx < schedIdx)

        // 幂等：再跑必 false 且列表逐字不动
        val snapshot = mods.map { it.copy() }
        assertFalse(PromptModuleService.migrateStickerBeforeSchedule(mods))
        assertEquals(snapshot, mods)
    }

    @Test
    fun userMovedToSuffixOrEarlier_untouched() {
        val inSuffix = legacyOrderModules().map {
            if (it.systemModuleType == SystemModuleType.STICKER_LIBRARY) it.copy(position = PromptModulePosition.SUFFIX) else it
        }.toMutableList()
        val beforeSuffix = inSuffix.map { it.copy() }
        assertFalse(PromptModuleService.migrateStickerBeforeSchedule(inSuffix))
        assertEquals(beforeSuffix, inSuffix)

        val movedTop = legacyOrderModules().map {
            if (it.systemModuleType == SystemModuleType.STICKER_LIBRARY) it.copy(sortOrder = -1) else it
        }.toMutableList()
        val beforeTop = movedTop.map { it.copy() }
        assertFalse(PromptModuleService.migrateStickerBeforeSchedule(movedTop))
        assertEquals(beforeTop, movedTop)
    }

    @Test
    fun repository_onceMigrationIsIdempotentAndRespectsLaterManualDrag() = runBlocking {
        val legacyJson = PromptModuleService.encodeModules(legacyOrderModules())
        repo.setPromptModulesJSON(legacyJson)

        repo.migratePromptModuleCacheOrderOnce()
        val migrated = PromptModuleService.loadGlobalModules(repo.appSettings.first().promptModulesJSON)
        val stickerOrder = migrated.first { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }.sortOrder
        val schedOrder = migrated.first { it.systemModuleType == SystemModuleType.SCHEDULE_AWARENESS }.sortOrder
        assertTrue(stickerOrder < schedOrder)
        assertEquals(true, store.data.first()[SettingsRepository.KEY_CACHE_MODULE_ORDER_MIGRATED])

        // 用户手动拖回末尾并保存；再跑 once 因 flag 已置绝不回迁
        val draggedBack = migrated.map {
            if (it.systemModuleType == SystemModuleType.STICKER_LIBRARY) it.copy(sortOrder = 99) else it
        }
        repo.setPromptModulesJSON(PromptModuleService.encodeModules(draggedBack))
        repo.migratePromptModuleCacheOrderOnce()
        val after = PromptModuleService.loadGlobalModules(repo.appSettings.first().promptModulesJSON)
        assertEquals(99, after.first { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }.sortOrder)
    }

    @Test
    fun repository_applyBackupSettings_migratesLegacyGlobalAndCharacterOrder() = runBlocking {
        val legacy = legacyOrderModules()
        val legacyJson = PromptModuleService.encodeModules(legacy)
        val legacyChar = PromptModuleService.setCharacterModules("c1", legacy, "")

        repo.applyBackupSettings(AppSettings(promptModulesJSON = legacyJson, characterPromptModulesJSON = legacyChar))
        val restored = repo.appSettings.first()

        val global = PromptModuleService.loadGlobalModules(restored.promptModulesJSON)
        assertTrue(
            global.first { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }.sortOrder <
                global.first { it.systemModuleType == SystemModuleType.CALENDAR_AWARENESS }.sortOrder,
        )
        val c1 = PromptModuleService.loadCharacterModules("c1", restored.characterPromptModulesJSON)
        assertNotNull(c1)
        assertTrue(
            c1!!.first { it.systemModuleType == SystemModuleType.STICKER_LIBRARY }.sortOrder <
                c1.first { it.systemModuleType == SystemModuleType.CALENDAR_AWARENESS }.sortOrder,
        )
    }
}
