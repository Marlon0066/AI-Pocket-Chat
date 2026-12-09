package com.situ.aichat.data.local.dao

import androidx.room.Room
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.WorldRelationshipEventEntity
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
 * 性能卷一 · T1-2（E8）：[WorldSocialDao.eventsForPairs] 与 [eventsByPairs] 批量分片查询验证。
 *
 * 覆盖：空集短路返回空 Map、多对事件按 pairKey 分组且每组严格 `happenedAt ASC`、
 * 传入 550 个对键跨越 `WORLD_SOCIAL_IN_CHUNK_SIZE = 500` 边界时不触碰 SQLite 变量上限且全部取回。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldSocialDaoBatchTest {

    private lateinit var db: AppDatabase
    private lateinit var socialDao: WorldSocialDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        socialDao = db.worldSocialDao()
    }

    @After
    fun tearDown() = db.close()

    private fun event(
        uuid: String,
        pairKey: String,
        happenedAt: Long,
        kindRaw: String = "chat",
    ) = WorldRelationshipEventEntity(
        uuid = uuid,
        pairKey = pairKey,
        actorId = "a",
        targetId = "b",
        kindRaw = kindRaw,
        arcId = null,
        summary = "summary-$uuid",
        happenedAt = happenedAt,
        settledAt = happenedAt,
    )

    @Test
    fun `eventsByPairs 空输入短路返回空Map`() = runBlocking {
        socialDao.upsertEvent(event("e1", "a|b", 100L))
        assertTrue(socialDao.eventsByPairs(emptyList()).isEmpty())
    }

    @Test
    fun `eventsByPairs 按对键分组并严格保持 happenedAt 升序`() = runBlocking {
        socialDao.upsertEvents(
            listOf(
                event("e-ab-3", "a|b", 300L),
                event("e-ab-1", "a|b", 100L),
                event("e-ab-2", "a|b", 200L),
                event("e-cd-2", "c|d", 250L),
                event("e-cd-1", "c|d", 50L),
                event("e-ef-1", "e|f", 999L),
            ),
        )

        val grouped = socialDao.eventsByPairs(listOf("a|b", "c|d", "a|b", "missing|pair"))
        assertEquals(setOf("a|b", "c|d"), grouped.keys)
        assertEquals(listOf("e-ab-1", "e-ab-2", "e-ab-3"), grouped["a|b"]!!.map { it.uuid })
        assertEquals(listOf("e-cd-1", "e-cd-2"), grouped["c|d"]!!.map { it.uuid })
    }

    @Test
    fun `eventsByPairs 超过 500 个对键自动分片零报错全取回`() = runBlocking {
        assertEquals(500, WORLD_SOCIAL_IN_CHUNK_SIZE)
        val totalPairs = 550
        val keys = (1..totalPairs).map { idx -> "p$idx|q$idx" }
        val events = keys.flatMapIndexed { idx, key ->
            val baseTs = (idx + 1) * 1000L
            listOf(
                event("ev-${idx}-late", key, baseTs + 20L),
                event("ev-${idx}-early", key, baseTs + 10L),
            )
        }
        socialDao.upsertEvents(events)

        val grouped = socialDao.eventsByPairs(keys)
        assertEquals(totalPairs, grouped.size)
        // 验证跨分片边界首尾（第 1 对、第 500 对、第 501 对、第 550 对）均完整且升序。
        for (checkIdx in listOf(0, 499, 500, 549)) {
            val key = keys[checkIdx]
            val list = grouped[key]!!
            assertEquals(listOf("ev-${checkIdx}-early", "ev-${checkIdx}-late"), list.map { it.uuid })
        }
    }
}
