package com.situ.aichat.data.local.dao

import androidx.room.Room
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.repository.CharacterRepository
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 性能卷一 · T1-2（E7, E15）：[CharacterDao] 三条瘦投影 SQL 的真 Room 行为。
 *
 * 验证：
 * - [CharacterDao.observeIdentities] 返回 3 列且按 `creationDate DESC` 排序；
 * - [CharacterDao.observeListItems] 返回 5 列（含 `personalityDescription` 与 `chatWallpaperPath`）且按 `creationDate DESC` 排序；
 * - [CharacterDao.getIdentitiesByUuids] 仅返回命中行，不存在的 uuid 静默跳过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CharacterProjectionDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var characterDao: CharacterDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        characterDao = db.characterDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `observeIdentities 与 observeListItems 按创建时间倒序返回精确投影列`() = runBlocking {
        characterDao.upsert(
            CharacterEntity(
                uuid = "c-old",
                name = "早角色",
                avatarPath = "/avatars/old.png",
                personalityDescription = "温柔细致",
                chatWallpaperPath = "/wallpapers/old.jpg",
                creationDate = 1_000L,
            ),
        )
        characterDao.upsert(
            CharacterEntity(
                uuid = "c-new",
                name = "新角色",
                avatarPath = null,
                personalityDescription = "活泼好奇",
                chatWallpaperPath = null,
                creationDate = 2_000L,
            ),
        )

        val identities = characterDao.observeIdentities().first()
        assertEquals(
            listOf(
                CharacterIdentity(uuid = "c-new", name = "新角色", avatarPath = null),
                CharacterIdentity(uuid = "c-old", name = "早角色", avatarPath = "/avatars/old.png"),
            ),
            identities,
        )

        val listItems = characterDao.observeListItems().first()
        assertEquals(
            listOf(
                CharacterListItem(
                    uuid = "c-new",
                    name = "新角色",
                    avatarPath = null,
                    personalityDescription = "活泼好奇",
                    chatWallpaperPath = null,
                ),
                CharacterListItem(
                    uuid = "c-old",
                    name = "早角色",
                    avatarPath = "/avatars/old.png",
                    personalityDescription = "温柔细致",
                    chatWallpaperPath = "/wallpapers/old.jpg",
                ),
            ),
            listItems,
        )
    }

    @Test
    fun `getIdentitiesByUuids 精准批查并静默跳过不存在的角色`() = runBlocking {
        characterDao.upsert(
            CharacterEntity(uuid = "c1", name = "甲", avatarPath = "/a.png", creationDate = 100L),
        )
        characterDao.upsert(
            CharacterEntity(uuid = "c2", name = "乙", avatarPath = "/b.png", creationDate = 200L),
        )
        characterDao.upsert(
            CharacterEntity(uuid = "c3", name = "丙", avatarPath = null, creationDate = 300L),
        )

        val fetched = characterDao.getIdentitiesByUuids(listOf("c3", "deleted-uuid", "c1"))
        val byUuid = fetched.associateBy { it.uuid }
        assertEquals(setOf("c1", "c3"), byUuid.keys)
        assertEquals(CharacterIdentity("c1", "甲", "/a.png"), byUuid["c1"])
        assertEquals(CharacterIdentity("c3", "丙", null), byUuid["c3"])
        assertTrue(characterDao.getIdentitiesByUuids(listOf("ghost")).isEmpty())
    }

    @Test
    fun `CharacterRepository getIdentitiesByUuids 超过 500 个去重分片零报错全取回`() = runBlocking {
        val total = 550
        val uuids = (1..total).map { i -> "char-chunk-$i" }
        uuids.forEachIndexed { idx, id ->
            characterDao.upsert(CharacterEntity(uuid = id, name = "角色$idx", avatarPath = null, creationDate = idx.toLong()))
        }
        val repo = CharacterRepository(
            dao = characterDao,
            milestoneDao = db.milestoneDao(),
            db = db,
            residentService = mockk(relaxed = true),
            archetypeCalibrator = mockk(relaxed = true),
        )
        // 传重复键 + 550 个唯一键，验证去重与分片无 SQLite 999 参数异常
        val fetched = repo.getIdentitiesByUuids(uuids + listOf("char-chunk-1", "char-chunk-550"))
        assertEquals(total, fetched.size)
        assertEquals(uuids.toSet(), fetched.map { it.uuid }.toSet())
        assertTrue(repo.getIdentitiesByUuids(emptyList()).isEmpty())
    }
}
