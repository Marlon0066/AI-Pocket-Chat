package com.situ.aichat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.situ.aichat.data.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * T1-1（性能优化卷四 §3.1 · E1/E2/E3/E4）：世界系统一键总开关默认值、DataStore 读写与新旧备份 JSON 往返。
 */
class SettingsRepositoryWorldSystemTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var repo: SettingsRepository
    private val lenientJson = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "ws.preferences_pb") })
        repo = SettingsRepository(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun 默认关闭_缺失键读出false() = runBlocking {
        assertFalse(AppSettings.DEFAULT_WORLD_SYSTEM_ENABLED)
        assertFalse(AppSettings().worldSystemEnabled)
        assertFalse(repo.appSettings.first().worldSystemEnabled)
        assertFalse(repo.getAppSettings().worldSystemEnabled)
    }

    @Test
    fun setter持久化_键名锁定world_system_enabled() = runBlocking {
        assertEquals("world_system_enabled", SettingsRepository.KEY_WORLD_SYSTEM.name)
        repo.setWorldSystemEnabled(true)
        assertTrue(repo.appSettings.first().worldSystemEnabled)
        assertEquals(true, store.data.first()[SettingsRepository.KEY_WORLD_SYSTEM])

        repo.setWorldSystemEnabled(false)
        assertFalse(repo.appSettings.first().worldSystemEnabled)
        assertEquals(false, store.data.first()[SettingsRepository.KEY_WORLD_SYSTEM])
    }

    @Test
    fun 老备份无worldSystemEnabled字段_解码默认false并写回false() = runBlocking {
        repo.setWorldSystemEnabled(true)
        val legacy = lenientJson.decodeFromString(
            AppSettings.serializer(),
            """{"worldVividnessTier":"rich","worldRelationshipsEnabled":true}""",
        )
        assertFalse(legacy.worldSystemEnabled)
        assertEquals(AppSettings.WORLD_VIVIDNESS_RICH, legacy.worldVividnessTier)

        repo.applyBackupSettings(legacy)
        val restored = repo.getAppSettings()
        assertFalse(restored.worldSystemEnabled)
        assertEquals(AppSettings.WORLD_VIVIDNESS_RICH, restored.worldVividnessTier)
    }

    @Test
    fun 新备份JSON含worldSystemEnabled_true与false精确往返() = runBlocking {
        val enabledJson = lenientJson.encodeToString(AppSettings.serializer(), AppSettings(worldSystemEnabled = true))
        val decodedTrue = lenientJson.decodeFromString(AppSettings.serializer(), enabledJson)
        assertTrue(decodedTrue.worldSystemEnabled)
        repo.applyBackupSettings(decodedTrue)
        assertTrue(repo.getAppSettings().worldSystemEnabled)

        val disabledJson = lenientJson.encodeToString(AppSettings.serializer(), AppSettings(worldSystemEnabled = false))
        val decodedFalse = lenientJson.decodeFromString(AppSettings.serializer(), disabledJson)
        assertFalse(decodedFalse.worldSystemEnabled)
        repo.applyBackupSettings(decodedFalse)
        assertFalse(repo.getAppSettings().worldSystemEnabled)
    }
}
