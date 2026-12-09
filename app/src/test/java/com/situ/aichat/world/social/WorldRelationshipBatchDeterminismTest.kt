package com.situ.aichat.world.social

import androidx.room.Room
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.WorldRelationshipEntity
import com.situ.aichat.data.local.entity.WorldRelationshipEventEntity
import com.situ.aichat.data.local.entity.WorldStateEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.util.StringListJson
import com.situ.aichat.world.SettlementDay
import com.situ.aichat.world.WorldClock
import com.situ.aichat.world.WorldIds
import com.situ.aichat.world.WorldSeeds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * 性能卷一 · T2-3（E9）：[WorldRelationshipEngine.settleDay] 批量加载 Phase A 后的确定性与等价性验证。
 *
 * 12 角色 × 30 天（含预置休眠边、弧线推进、渐远漂移、新结识与多次迭代）：
 * ① 两次独立内存库重跑产出逐条、逐字段等价的事件与边；
 * ② 与基于逐对查库规格独立反推的 Phase A 分类计划（arcs/drifts/hits）逐日逐对完全一致；
 * ③ 休眠边整对零新增事件。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldRelationshipBatchDeterminismTest {

    private fun newDb(): AppDatabase = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    private fun participants12(): List<CharacterEntity> = (1..12).map { i ->
        val id = "char-%02d".format(i)
        CharacterEntity(uuid = id, name = "角色$i", creationDate = 0L, joinedWorld = true, worldHomeCityId = WorldIds.HOME_CITY_ID)
    }

    private suspend fun seedDormantAndActiveBase(db: AppDatabase) {
        val dao = db.worldSocialDao()
        // 预置一对休眠边（char-01 <-> char-02）与一对已存在的旧关系边（供后续漂移/弧线测试）
        dao.upsertEdges(
            listOf(
                WorldRelationshipEntity(fromId = "char-01", toId = "char-02", typesJson = StringListJson.encode(listOf("相识")), closeness = 40, dormant = true),
                WorldRelationshipEntity(fromId = "char-02", toId = "char-01", typesJson = StringListJson.encode(listOf("相识")), closeness = 40, dormant = true),
                WorldRelationshipEntity(fromId = "char-03", toId = "char-04", typesJson = StringListJson.encode(listOf("相识")), closeness = 55, dormant = false),
                WorldRelationshipEntity(fromId = "char-04", toId = "char-03", typesJson = StringListJson.encode(listOf("相识")), closeness = 55, dormant = false),
            ),
        )
        val day0Noon = LocalDate.ofEpochDay(19_990L).atTime(12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        dao.upsertEvent(
            WorldRelationshipEventEntity(
                uuid = "seed-old-34",
                pairKey = WorldIds.pairKey("char-03", "char-04"),
                actorId = "char-03",
                targetId = "char-04",
                kindRaw = WorldRelationshipBeats.FIRST_MEET,
                arcId = null,
                summary = "旧相识",
                happenedAt = day0Noon,
                settledAt = day0Noon,
            ),
        )
    }

    private suspend fun runSimulation(db: AppDatabase, seed: Long, daysCount: Int): Pair<List<WorldRelationshipEventEntity>, List<WorldRelationshipEntity>> {
        val dao = db.worldSocialDao()
        val engine = WorldRelationshipEngine(db, WorldRelationshipCompactor(dao))
        val state = WorldStateEntity(seed = seed, userTimezoneId = "UTC", lastSettledAt = 0L, createdAt = LocalDate.ofEpochDay(20_000L).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli())
        val settings = AppSettings(worldRelationshipsEnabled = true, worldRomanceEnabled = true)
        val chars = participants12()
        seedDormantAndActiveBase(db)

        for (offset in 0 until daysCount) {
            val epochDay = 20_000L + offset
            val day = SettlementDay(LocalDate.ofEpochDay(epochDay), epochDay, WorldSeeds.derive(seed, "day", epochDay))
            engine.settleDay(state, settings, chars, day)
        }
        val events = dao.getAllEvents().sortedWith(compareBy({ it.happenedAt }, { it.pairKey }, { it.uuid }))
        val edges = dao.getAllEdges().sortedWith(compareBy({ it.fromId }, { it.toId }))
        return events to edges
    }

    @Test
    fun `12 角色 30 天批查结算完全确定且休眠边零事件`() = runBlocking {
        val db1 = newDb()
        val db2 = newDb()
        try {
            val (events1, edges1) = runSimulation(db1, seed = 20261208L, daysCount = 30)
            val (events2, edges2) = runSimulation(db2, seed = 20261208L, daysCount = 30)

            assertTrue("30 天 12 角色应产生足够多的关系事件以覆盖新结识/出事/弧线/漂移", events1.size >= 20)
            assertEquals("两次运行产出的全部事件必须逐字段等价", events1, events2)
            assertEquals("两次运行产出的全部有向边必须逐字段等价", edges1, edges2)

            val dormantKey = WorldIds.pairKey("char-01", "char-02")
            assertTrue("休眠边整对不得产生任何新事件", events1.none { it.pairKey == dormantKey })
        } finally {
            db1.close()
            db2.close()
        }
    }

    @Test
    fun `Phase A 批查分类结果与独立逐对查询 oracle 逐日逐对完全一致`() = runBlocking {
        val db = newDb()
        try {
            val dao = db.worldSocialDao()
            val engine = WorldRelationshipEngine(db, WorldRelationshipCompactor(dao))
            val seed = 99887766L
            val zone = ZoneId.of("UTC")
            val createdEpoch = 20_000L
            val state = WorldStateEntity(
                seed = seed, userTimezoneId = "UTC", lastSettledAt = 0L,
                createdAt = LocalDate.ofEpochDay(createdEpoch).atStartOfDay(zone).toInstant().toEpochMilli(),
            )
            val settings = AppSettings(worldRelationshipsEnabled = true, worldRomanceEnabled = false)
            val chars = participants12().sortedBy { it.uuid }
            seedDormantAndActiveBase(db)

            // 连续 15 天：每天结算前按原始逐对查库规格算 oracle 预期命中，结算后核对当日真实落库对集合
            for (offset in 0 until 15) {
                val epochDay = createdEpoch + offset
                val date = LocalDate.ofEpochDay(epochDay)
                val noon = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                val newbie = (epochDay - createdEpoch) < WorldRelationshipEngine.NEWBIE_WINDOW_DAYS

                val expectedArcPairs = mutableSetOf<String>()
                val expectedDriftPairs = mutableSetOf<String>()
                val expectedHitCandidates = mutableListOf<Pair<String, Long>>()

                for (i in chars.indices) {
                    for (j in i + 1 until chars.size) {
                        val a = chars[i]
                        val b = chars[j]
                        val pairKey = WorldIds.pairKey(a.uuid, b.uuid)
                        val fnv = WorldSeeds.fnv1a64(pairKey)
                        val rand = WorldSeeds.randomOf(WorldSeeds.derive(seed, "rel", fnv xor epochDay))
                        if (dao.getEdge(a.uuid, b.uuid)?.dormant == true || dao.getEdge(b.uuid, a.uuid)?.dormant == true) continue
                        val asOf = dao.eventsForPair(pairKey).filter { it.happenedAt <= noon }
                        val hasEdge = asOf.isNotEmpty()
                        val newest = asOf.lastOrNull()
                        if (hasEdge && (newest?.kindRaw == WorldRelationshipBeats.QUARREL_START || newest?.kindRaw == WorldRelationshipBeats.QUARREL_COLD)) {
                            expectedArcPairs += pairKey
                            continue
                        }
                        val p = (if (hasEdge) WorldRelationshipEngine.EDGE_EVENT_PROB else WorldRelationshipEngine.MEET_PROB) *
                            (if (newbie) WorldRelationshipEngine.NEWBIE_MULTIPLIER else 1)
                        if (rand.nextDouble() < p) {
                            expectedHitCandidates += pairKey to fnv
                        } else if (hasEdge) {
                            val lastSub = asOf.lastOrNull { it.kindRaw != WorldRelationshipBeats.DRIFT && it.kindRaw != WorldRelationshipBeats.COMPACT }
                            if (lastSub != null) {
                                val gap = epochDay - WorldClock.localDateOf(lastSub.happenedAt, zone).toEpochDay()
                                if (gap >= 14 && gap % 7 == 0L) expectedDriftPairs += pairKey
                            }
                        }
                    }
                }
                val expectedPairsToday = expectedArcPairs + expectedDriftPairs +
                    expectedHitCandidates.sortedBy { it.second }.take(WorldRelationshipEngine.MAX_NEW_EVENTS_PER_DAY).map { it.first }

                val day = SettlementDay(date, epochDay, WorldSeeds.derive(seed, "day", epochDay))
                engine.settleDay(state, settings, chars, day)

                val actualPairsToday = dao.getAllEvents()
                    .filter { it.happenedAt == noon && it.kindRaw != WorldRelationshipBeats.COMPACT }
                    .mapTo(mutableSetOf()) { it.pairKey }
                assertEquals("第 $offset 天批查结算命中的对集合必须与逐对查库 oracle 一致", expectedPairsToday, actualPairsToday)
            }
        } finally {
            db.close()
        }
    }
}
