package com.situ.aichat.maintenance

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.WorldNativeStateEntity
import com.situ.aichat.util.BundledArt
import com.situ.aichat.world.WorldIds
import io.mockk.coEvery
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * T2-2（卷一图纸 §7 / E4, E5）：[WorldNativePortraitBackfill] 一次性补账、保护自定义头像、
 * 忽略用户自建居民、幂等性，以及 DB 异常时不打标可重试契约。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldNativePortraitBackfillTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var prefs: SettingsPreferences

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val ds = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempFolder.newFolder(), "settings.preferences_pb") },
        )
        prefs = SettingsPreferences(ds)
    }

    @After
    fun tearDown() {
        db.close()
        dsScope.cancel()
    }

    private fun character(uuid: String, name: String, avatarPath: String? = null) = CharacterEntity(
        uuid = uuid,
        name = name,
        creationDate = 1_700_000_000_000L,
        avatarPath = avatarPath,
    )

    private fun nativeState(slug: String, recruitedUuid: String?) = WorldNativeStateEntity(
        nativeId = WorldIds.nativeId(slug),
        discovered = true,
        recruitedCharacterUuid = recruitedUuid,
    )

    @Test
    fun backfillsBlankOfficialNativesOnceAndProtectsCustomAndUserResidents() = runBlocking {
        db.characterDao().upsert(character("u-blank", "苏晚", avatarPath = null))
        db.characterDao().upsert(character("u-empty", "林墨雨", avatarPath = ""))
        db.characterDao().upsert(character("u-custom", "周百川", avatarPath = "/files/avatars/custom.jpg"))
        db.characterDao().upsert(character("u-resident", "自建邻居", avatarPath = null))

        db.worldNativeDao().upsertAll(
            listOf(
                nativeState("su_wan", "u-blank"),
                nativeState("lin_moyu", "u-empty"),
                nativeState("zhou_baichuan", "u-custom"),
                nativeState("resident_001", "u-resident"),
                nativeState("wen_qing", null), // 未招募
            ),
        )

        val backfill = WorldNativePortraitBackfill(db.worldNativeDao(), db.characterDao(), prefs)
        val firstWritten = backfill.runOnceIfNeeded()

        assertEquals(2, firstWritten)
        assertTrue(prefs.isNativePortraitsBackfilled())
        assertEquals(BundledArt.nativePortraitUri("su_wan"), db.characterDao().getByUuid("u-blank")!!.avatarPath)
        assertEquals(BundledArt.nativePortraitUri("lin_moyu"), db.characterDao().getByUuid("u-empty")!!.avatarPath)
        assertEquals("/files/avatars/custom.jpg", db.characterDao().getByUuid("u-custom")!!.avatarPath)
        assertNull(db.characterDao().getByUuid("u-resident")!!.avatarPath)

        // 用户手动清空头像后再次启动不会反复写回
        val cleared = db.characterDao().getByUuid("u-blank")!!.copy(avatarPath = null)
        db.characterDao().upsert(cleared)
        assertEquals(0, backfill.runOnceIfNeeded())
        assertNull(db.characterDao().getByUuid("u-blank")!!.avatarPath)
    }

    @Test
    fun partialFailureSkipsMarkAndRetriesIdempotently() = runBlocking {
        db.characterDao().upsert(character("u-su", "苏晚", avatarPath = null))
        db.characterDao().upsert(character("u-lin", "林墨雨", avatarPath = null))
        db.worldNativeDao().upsertAll(
            listOf(
                nativeState("su_wan", "u-su"),
                nativeState("lin_moyu", "u-lin"),
            ),
        )

        val spyCharDao = spyk(db.characterDao())
        coEvery { spyCharDao.fillAvatarPathIfBlank("u-lin", any()) } throws RuntimeException("db busy")

        val failingBackfill = WorldNativePortraitBackfill(db.worldNativeDao(), spyCharDao, prefs)
        assertEquals(1, failingBackfill.runOnceIfNeeded())
        assertFalse("中途异常时不应写入完成标", prefs.isNativePortraitsBackfilled())
        assertEquals(BundledArt.nativePortraitUri("su_wan"), db.characterDao().getByUuid("u-su")!!.avatarPath)
        assertNull(db.characterDao().getByUuid("u-lin")!!.avatarPath)

        // 下次启动恢复正常：幂等补齐剩余一条并打标
        val retryBackfill = WorldNativePortraitBackfill(db.worldNativeDao(), db.characterDao(), prefs)
        assertEquals(1, retryBackfill.runOnceIfNeeded())
        assertTrue(prefs.isNativePortraitsBackfilled())
        assertEquals(BundledArt.nativePortraitUri("lin_moyu"), db.characterDao().getByUuid("u-lin")!!.avatarPath)
    }
}
