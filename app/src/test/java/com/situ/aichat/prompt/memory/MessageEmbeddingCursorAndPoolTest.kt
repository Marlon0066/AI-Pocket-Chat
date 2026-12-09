package com.situ.aichat.prompt.memory

import android.content.ComponentCallbacks2
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.dao.EmbeddedMessageRow
import com.situ.aichat.data.local.dao.MessageEmbeddingDao
import com.situ.aichat.data.local.dao.MessageTableFingerprint
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2：[MessageEmbeddingDao] 复合游标分页、分片覆盖索引指纹，以及 [MessageEmbeddingMemoryPool]
 * 2 角色 LRU、单角色超限早退、`onTrimMemory` 三档与加载中途竞态拦截单测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MessageEmbeddingCursorAndPoolTest {

    private lateinit var db: AppDatabase
    private lateinit var embeddingDao: MessageEmbeddingDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        embeddingDao = db.messageEmbeddingDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedCharacter(charUuid: String, convUuid: String) {
        db.characterDao().upsert(CharacterEntity(uuid = charUuid, name = charUuid, creationDate = 0L))
        db.conversationDao().upsert(
            ConversationEntity(uuid = convUuid, title = convUuid, characterUuid = charUuid, creationDate = 0L),
        )
    }

    private suspend fun insertMsg(
        uuid: String,
        convUuid: String,
        ts: Long,
        embedding: ByteArray? = VectorMemoryService.serializeEmbedding(floatArrayOf(1f, 0f, 0f, 0f)),
        content: String = "一段用于向量池测试的正常聊天内容",
    ) {
        db.messageDao().upsert(
            MessageEntity(
                messageUUID = uuid,
                conversationUuid = convUuid,
                roleRaw = "user",
                content = content,
                timestamp = ts,
                embedding = embedding,
            ),
        )
    }

    @Test
    fun cursorPagination_sameMillisecond6MessagesAndSentinel_zeroDropZeroDuplicate() = runBlocking {
        seedCharacter("c1", "conv-1")
        val uuids = listOf("m-a", "m-b", "m-c", "m-d", "m-e", "m-f")
        for (u in uuids) insertMsg(u, "conv-1", ts = 1000L)
        // 插入 0 字节哨兵与 NULL 行，SQL 层必须直接跳过
        insertMsg("m-sentinel", "conv-1", ts = 1000L, embedding = ByteArray(0))
        insertMsg("m-null", "conv-1", ts = 1000L, embedding = null)

        val collected = ArrayList<String>()
        val pool = MessageEmbeddingMemoryPool.cursorOnly(embeddingDao)
        pool.forEachCursorPage("conv-1", pageSize = 2) { page ->
            collected.addAll(page.map { it.messageUUID })
        }

        assertEquals(listOf("m-f", "m-e", "m-d", "m-c", "m-b", "m-a"), collected)
        assertEquals(6, collected.toSet().size)
    }

    @Test
    fun emptyTableFingerprint_andChunked520Conversations_matchExactRowIds() = runBlocking {
        seedCharacter("c1", "conv-empty")
        val pool = MessageEmbeddingMemoryPool(db, embeddingDao, db.conversationDao(), 2, 100)
        assertEquals(
            MessageTableFingerprint(0L, 0L, 0L),
            pool.readFingerprintChunked(embeddingDao, listOf("conv-empty")),
        )

        val convIds = (1..520).map { "conv-$it" }
        for (cid in convIds) {
            db.conversationDao().upsert(
                ConversationEntity(uuid = cid, title = cid, characterUuid = "c1", creationDate = 0L),
            )
        }
        insertMsg("m1", "conv-1", ts = 10L)
        insertMsg("m2", "conv-500", ts = 20L)
        insertMsg("m3", "conv-520", ts = 30L)
        val r1 = embeddingDao.rowIdByUuid("m1")!!
        val r2 = embeddingDao.rowIdByUuid("m2")!!
        val r3 = embeddingDao.rowIdByUuid("m3")!!

        val fp = pool.readFingerprintChunked(embeddingDao, convIds)
        assertEquals(3L, fp.rowCount)
        assertEquals(maxOf(r1, r2, r3), fp.maxRowId)
        assertEquals(r1 + r2 + r3, fp.sumRowId)
    }

    @Test
    fun lru2CharactersEviction_andMaxTotalEntriesEarlyBailout() = runBlocking {
        seedCharacter("cA", "convA")
        seedCharacter("cB", "convB")
        seedCharacter("cC", "convC")
        insertMsg("a1", "convA", 10L)
        insertMsg("b1", "convB", 10L)
        insertMsg("c1", "convC", 10L)

        val pool = MessageEmbeddingMemoryPool(db, embeddingDao, db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = 5)
        assertNotNull(pool.getOrLoad("cA", listOf("convA")))
        assertNotNull(pool.getOrLoad("cB", listOf("convB")))
        // 再次命中 cA 刷新其活跃顺序（cB 变为最久未用）
        assertNotNull(pool.getOrLoad("cA", listOf("convA")))
        assertEquals(2, pool.fullLoadCount.get())

        // cC 进入时淘汰 cB，保留 cA 与 cC
        assertNotNull(pool.getOrLoad("cC", listOf("convC")))
        assertEquals(2, pool.cachedCharacterCount())
        assertTrue(pool.isCharacterCached("cA"))
        assertFalse(pool.isCharacterCached("cB"))
        assertTrue(pool.isCharacterCached("cC"))

        // 单角色超 maxTotalEntries=5（插满 6 条）：加载中途早退返回 null 且不入池
        seedCharacter("cBig", "convBig")
        for (i in 1..6) insertMsg("big-$i", "convBig", i.toLong())
        assertNull("超上限应早退回退游标分页", pool.getOrLoad("cBig", listOf("convBig")))
        assertFalse(pool.isCharacterCached("cBig"))
    }

    @Suppress("DEPRECATION")
    @Test
    fun onTrimMemory_appliesThreeTiersExactly() = runBlocking {
        seedCharacter("cA", "convA")
        seedCharacter("cB", "convB")
        insertMsg("a1", "convA", 10L)
        insertMsg("b1", "convB", 10L)

        val pool = MessageEmbeddingMemoryPool(db, embeddingDao, db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = 100)
        pool.getOrLoad("cA", listOf("convA"))
        pool.getOrLoad("cB", listOf("convB"))

        // UI_HIDDEN(20) / RUNNING_MODERATE(5) -> NONE（保持 2 角色热态）
        pool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        pool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
        assertEquals(2, pool.cachedCharacterCount())

        // RUNNING_LOW(10) -> KEEP_ONE（保留最近活跃的 cB，淘汰 cA）
        pool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(1, pool.cachedCharacterCount())
        assertFalse(pool.isCharacterCached("cA"))
        assertTrue(pool.isCharacterCached("cB"))

        // BACKGROUND(40) -> CLEAR_ALL
        pool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(0, pool.cachedCharacterCount())

        // RUNNING_CRITICAL(15) -> CLEAR_ALL
        pool.getOrLoad("cA", listOf("convA"))
        assertEquals(1, pool.cachedCharacterCount())
        pool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, pool.cachedCharacterCount())
    }

    @Test
    fun midLoadConcurrentInvalidate_blocksStaleSnapshotCaching() = runBlocking {
        seedCharacter("cRace", "convRace")
        insertMsg("r1", "convRace", 10L)

        var invalidateOnce: (() -> Unit)? = null
        val interceptingDao = object : MessageEmbeddingDao by embeddingDao {
            override suspend fun getEmbeddedPageFirst(conversationUuid: String, limit: Int): List<EmbeddedMessageRow> {
                val rows = embeddingDao.getEmbeddedPageFirst(conversationUuid, limit)
                invalidateOnce?.let { trigger ->
                    invalidateOnce = null
                    trigger()
                }
                return rows
            }
        }
        val pool = MessageEmbeddingMemoryPool(db, interceptingDao, db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = 100)
        invalidateOnce = { pool.invalidateAll() }

        val first = pool.getOrLoad("cRace", listOf("convRace"))
        assertEquals(1, first?.size)
        assertFalse("加载中途发生 invalidate 绝不可缓存半旧快照", pool.isCharacterCached("cRace"))
        assertEquals(1, pool.fullLoadCount.get())

        // 下一次调用重新冷加载并正常入池
        val second = pool.getOrLoad("cRace", listOf("convRace"))
        assertEquals(1, second?.size)
        assertTrue(pool.isCharacterCached("cRace"))
        assertEquals(2, pool.fullLoadCount.get())
    }

    @Test
    fun overflowBailout_multiPageConversation_stopsPaginationImmediately() = runBlocking {
        seedCharacter("cHuge", "convHuge")
        val emb = VectorMemoryService.serializeEmbedding(floatArrayOf(1f, 0f, 0f, 0f))
        fun makePage(pageIndex: Int, size: Int): List<EmbeddedMessageRow> = (0 until size).map { offset ->
            val seq = pageIndex * size + offset
            EmbeddedMessageRow(
                messageUUID = "huge-%05d".format(seq),
                conversationUuid = "convHuge",
                roleRaw = "user",
                content = "多页超限早退验证消息 $seq",
                timestamp = 100_000L - seq,
                imageRelativePath = null,
                mediaMemorySummary = "",
                embedding = emb,
                isOfflineMode = false,
                offlineSessionId = null,
                messageKindRaw = "plain_text",
            )
        }
        val afterCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val totalPages = 5
        val pagingDao = object : MessageEmbeddingDao by embeddingDao {
            override suspend fun getEmbeddedPageFirst(conversationUuid: String, limit: Int): List<EmbeddedMessageRow> =
                makePage(0, limit)

            override suspend fun getEmbeddedPageAfter(
                conversationUuid: String, beforeTimestamp: Long, beforeMessageUuid: String, limit: Int,
            ): List<EmbeddedMessageRow> {
                val idx = afterCalls.incrementAndGet()
                return if (idx < totalPages) makePage(idx, limit) else emptyList()
            }
        }

        // 1. maxTotalEntries = 5：第 1 页第 6 条即超限，绝不可继续翻第 2..5 页（afterCalls == 0）
        val poolSmall = MessageEmbeddingMemoryPool(db, pagingDao, db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = 5)
        assertNull(poolSmall.getOrLoad("cHuge", listOf("convHuge")))
        assertEquals("第 1 页超限时必须立即停止翻页", 0, afterCalls.get())

        // 2. maxTotalEntries = PAGE_SIZE(500)：第 1 页刚好满 500，第 2 页第 1 条超限，绝不可继续翻第 3..5 页（afterCalls == 1）
        afterCalls.set(0)
        val poolExactPage = MessageEmbeddingMemoryPool(
            db, pagingDao, db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = MessageEmbeddingMemoryPool.PAGE_SIZE,
        )
        assertNull(poolExactPage.getOrLoad("cHuge", listOf("convHuge")))
        assertEquals("第 2 页超限时必须立即停止翻页", 1, afterCalls.get())
    }
}
