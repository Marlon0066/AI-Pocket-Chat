package com.situ.aichat.prompt.memory

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.chat.image.ImageDetailCache
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.data.repository.MessageRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3：[VectorMemoryService] + [MessageRepository] + [MessageEmbeddingMemoryPool] 全链路一致性测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VectorMemoryPoolConsistencyTest {

    private lateinit var db: AppDatabase
    private lateinit var pool: MessageEmbeddingMemoryPool
    private lateinit var repo: MessageRepository
    private lateinit var service: VectorMemoryService
    private lateinit var cursorOnlyService: VectorMemoryService

    private val embedder = mockk<TextEmbedder>()
    private val archiveIndex = mockk<MeetingArchiveVectorService>()
    private val ourDayIndex = mockk<OurDayVectorService>()

    private val queryVec = floatArrayOf(1f, 0f, 0f, 0f)
    private val queryText = "还记得我们上次一起看海边日落的回忆吗"

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        pool = MessageEmbeddingMemoryPool(db, db.messageEmbeddingDao(), db.conversationDao())
        repo = MessageRepository(db.messageDao(), ImageDetailCache(), pool)
        service = VectorMemoryService(
            db.messageDao(), db.conversationDao(), embedder, archiveIndex, ourDayIndex, mockk(relaxed = true), pool,
        )
        cursorOnlyService = VectorMemoryService(
            db.messageDao(), db.conversationDao(), embedder, archiveIndex, ourDayIndex, mockk(relaxed = true),
            MessageEmbeddingMemoryPool.cursorOnly(db.messageEmbeddingDao()),
        )

        every { embedder.isAvailable } returns true
        every { embedder.embed(any()) } returns queryVec
        every { embedder.embedDetailed(any()) } returns TextEmbedder.EmbedOutcome.Ok(queryVec)
        coEvery { archiveIndex.retrieval(any(), any(), any()) } returns
            MeetingArchiveVectorService.Retrieval(emptyList(), emptySet())
        coEvery { ourDayIndex.retrieval(any(), any(), any(), any()) } returns
            OurDayVectorService.Retrieval(emptyList())

        seedChar("c1", "conv-cur")
        db.conversationDao().upsert(ConversationEntity(uuid = "conv-old", title = "old", characterUuid = "c1", creationDate = 0L))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedChar(charUuid: String, convUuid: String) {
        db.characterDao().upsert(CharacterEntity(uuid = charUuid, name = charUuid, creationDate = 0L))
        db.conversationDao().upsert(ConversationEntity(uuid = convUuid, title = convUuid, characterUuid = charUuid, creationDate = 0L))
    }

    private fun vecWithCosine(cos: Double): FloatArray {
        val y = sqrt((1.0 - cos * cos).coerceAtLeast(0.0))
        return floatArrayOf(cos.toFloat(), y.toFloat(), 0f, 0f)
    }

    private suspend fun search(svc: VectorMemoryService = service, shortTerm: Int = 2, cutoff: Long? = null): List<String> =
        svc.searchRelevantMemories(
            query = queryText,
            characterUuid = "c1",
            currentConversationUuid = "conv-cur",
            userName = "阿远",
            characterName = "林晚",
            shortTermLength = shortTerm,
            thresholdPercent = 65,
            windowCutoffOverrideMillis = cutoff,
        )

    @Test
    fun warmPoolAndCursorFallback_produceBitExactIdenticalTopKAcrossAllFiltersAndBoundary() = runBlocking {
        coEvery { archiveIndex.retrieval(any(), any(), any()) } returns
            MeetingArchiveVectorService.Retrieval(emptyList(), excludedSessionIds = setOf("sess-excluded"))

        val below65 = vecWithCosine(0.6499)
        val at65 = vecWithCosine(0.6501)
        val high = vecWithCosine(0.95)
        val rows = listOf(
            // 0.6499 阈值下必须落选
            MessageEntity("m-below", "conv-old", "user", "边界下面零点六四九九的测试消息内容", 100L, embedding = service.serializeEmbedding(below65)),
            // >= 0.65 必须入选
            MessageEntity("m-at65", "conv-old", "user", "边界上面零点六五零一的测试消息内容", 200L, embedding = service.serializeEmbedding(at65)),
            // 线下见面来源标（非排除场次）
            MessageEntity("m-offline", "conv-old", "assistant", "[环境]海风轻轻吹过[对话]今天真开心啊", 300L, embedding = service.serializeEmbedding(high), isOfflineMode = true, offlineSessionId = "sess-ok"),
            // 被档案排除的线下场次
            MessageEntity("m-excluded-sess", "conv-old", "assistant", "[对话]这场已经被档案接管了不要再召回", 350L, embedding = service.serializeEmbedding(high), isOfflineMode = true, offlineSessionId = "sess-excluded"),
            // 脏消息（同时含【长期事实】与【近期经历】段标题复读）
            MessageEntity("m-dirty", "conv-old", "assistant", "【长期事实】喜欢咖啡\n【近期经历】这是被污染的复读内容不应该召回", 400L, embedding = service.serializeEmbedding(high)),
            // 结构化卡
            MessageEntity("m-card", "conv-old", "assistant", "{\"amount\":888,\"note\":\"红包原文\"}", 450L, embedding = service.serializeEmbedding(high), messageKindRaw = MessageKind.RED_PACKET.raw),
            // SYSTEM_HINT
            MessageEntity("m-hint", "conv-old", "user", "这是一条不应该进入长期记忆的系统耳语旁白", 460L, embedding = service.serializeEmbedding(high), messageKindRaw = MessageKind.SYSTEM_HINT.raw),
            // 当前会话：窗口外 vs 窗口内
            MessageEntity("m-cur-old", "conv-cur", "user", "当前会话里滑出窗口的旧海边回忆内容", 500L, embedding = service.serializeEmbedding(vecWithCosine(0.88))),
            MessageEntity("m-cur-in", "conv-cur", "user", "当前会话里仍在短期窗口内的最新消息", 900L, embedding = service.serializeEmbedding(high)),
        )
        rows.forEach { db.messageDao().upsert(it) }

        val fromPool = search(service, cutoff = 800L)
        val fromCursor = search(cursorOnlyService, cutoff = 800L)
        assertEquals("热池与游标回退结果必须 100% 逐条一致", fromCursor, fromPool)
        assertEquals(3, fromPool.size)
        assertTrue(fromPool[0].contains("线下见面") && fromPool[0].contains("今天真开心啊"))
        assertTrue(fromPool[1].contains("旧海边回忆内容"))
        assertTrue(fromPool[2].contains("零点六五零一"))
        assertTrue(fromPool.none { it.contains("零点六四九九") || it.contains("档案接管") || it.contains("长期事实") || it.contains("888") || it.contains("耳语") || it.contains("最新消息") })
    }

    @Test
    fun hotChat30Turns_keepsFullLoadCountAtOne_andNewMessageBecomesRecallableAfterWindowSlide() = runBlocking {
        // 预先种入 2 条窗口消息并冷加载一次（fullLoadCount = 1）
        db.messageDao().upsert(MessageEntity("seed-1", "conv-cur", "user", "预热用的第一条长消息内容", 1L, embedding = service.serializeEmbedding(vecWithCosine(0.1))))
        db.messageDao().upsert(MessageEntity("seed-2", "conv-cur", "user", "预热用的第二条长消息内容", 2L, embedding = service.serializeEmbedding(vecWithCosine(0.1))))
        search(shortTerm = 2)
        assertEquals(1, pool.fullLoadCount.get())

        // 连续 30 轮：repo.upsert(无向量) -> service.embedMessageIfNeeded(O(1) 追加) -> searchRelevantMemories
        for (turn in 1..30) {
            val msg = MessageEntity(
                messageUUID = "hot-$turn",
                conversationUuid = "conv-cur",
                roleRaw = "user",
                content = "热聊第 $turn 轮提到的独特暗号内容",
                timestamp = 100L + turn,
            )
            repo.upsert(msg)
            val turnVec = if (turn == 5) vecWithCosine(0.99) else vecWithCosine(0.1)
            every { embedder.embed(any()) } returns if (turn == 5) turnVec else queryVec
            // 嵌入该消息时用 turnVec，检索时用 queryVec
            every { embedder.embed(msg.content) } returns turnVec
            every { embedder.embed(queryText) } returns queryVec
            service.embedMessageIfNeeded(msg)

            val hits = search(shortTerm = 2)
            if (turn >= 7) {
                assertTrue("第 5 轮滑出短期窗口(len=2)后应立刻从热池召回", hits.any { it.contains("热聊第 5 轮") })
            }
        }
        assertEquals("连续 30 轮热聊全库重建次数必须恒为 1", 1, pool.fullLoadCount.get())
    }

    @Test
    fun deletionsCascadesBackupOverwriteBackfillAndCoalescedWrites_leaveZeroGhostMemories() = runBlocking {
        // 1. 通过 MessageRepository.deleteByUuid 删除单条
        val m1 = MessageEntity("del-repo", "conv-old", "user", "通过仓库删除的单条高相似记忆内容", 10L, embedding = service.serializeEmbedding(queryVec))
        val m2 = MessageEntity("del-dao", "conv-old", "user", "绕过仓库直调DAO删除的高相似记忆内容", 20L, embedding = service.serializeEmbedding(queryVec))
        val m3 = MessageEntity("del-coalesce", "conv-old", "user", "与热写并发合并通知删除的高相似记忆内容", 30L, embedding = service.serializeEmbedding(queryVec))
        listOf(m1, m2, m3).forEach { db.messageDao().upsert(it) }
        assertEquals(3, search(cutoff = 1000L).size)

        repo.deleteByUuid("del-repo")
        assertTrue(search(cutoff = 1000L).none { it.contains("通过仓库删除") })

        // 2. 绕过仓库直调 db.messageDao().deleteByUuid
        db.messageDao().deleteByUuid("del-dao")
        assertTrue(search(cutoff = 1000L).none { it.contains("绕过仓库直调") })

        // 3. 并发合并通知攻击：热写与直调 DAO 删除同刻发生
        repo.upsert(MessageEntity("hot-concurrent", "conv-cur", "user", "并发热写的一条新消息内容", 500L))
        db.messageDao().deleteByUuid("del-coalesce")
        assertTrue("并发合并通知后绝不可有幽灵记忆", search(cutoff = 1000L).none { it.contains("合并通知删除") })

        // 4. 删会话（FK ON DELETE CASCADE，SQLite 无子表触发器）
        db.messageDao().upsert(MessageEntity("fk-conv", "conv-old", "user", "随会话级联删除的高相似记忆内容", 40L, embedding = service.serializeEmbedding(queryVec)))
        assertTrue(search(cutoff = 1000L).any { it.contains("随会话级联删除") })
        db.conversationDao().deleteById("conv-old")
        assertTrue("删会话级联后绝不可有幽灵记忆", search(cutoff = 1000L).none { it.contains("随会话级联删除") })

        // 5. 备份式删旧插新 + clearAllEmbeddings + backfillMissingEmbeddings
        db.messageDao().upsert(MessageEntity("bk-old", "conv-cur", "user", "备份覆盖前的旧高相似记忆内容", 50L, embedding = service.serializeEmbedding(queryVec)))
        assertTrue(search(cutoff = 1000L).any { it.contains("备份覆盖前") })
        db.messageDao().deleteByUuid("bk-old")
        db.messageDao().upsert(MessageEntity("bk-new", "conv-cur", "user", "备份覆盖后的新高相似记忆内容", 60L, embedding = null))
        assertTrue(search(cutoff = 1000L).none { it.contains("备份覆盖前") })

        val backfilled = service.backfillMissingEmbeddings()
        assertTrue(backfilled >= 1)
        assertTrue("回填后新记忆应立即可召回", search(cutoff = 1000L).any { it.contains("备份覆盖后") })

        db.messageDao().clearAllEmbeddings()
        assertTrue("直调 clearAllEmbeddings 后应立刻返回空", search(cutoff = 1000L).isEmpty())

        // 6. 删角色（FK 级联）
        seedChar("c-del", "conv-c-del")
        db.messageDao().upsert(MessageEntity("fk-char", "conv-c-del", "user", "随角色级联删除的高相似记忆内容", 70L, embedding = service.serializeEmbedding(queryVec)))
        val beforeCharDel = service.searchRelevantMemories(queryText, "c-del", "conv-c-del", "阿远", "角色2", 1, 65, windowCutoffOverrideMillis = 1000L)
        assertEquals(1, beforeCharDel.size)
        db.characterDao().deleteByUuid("c-del")
        val afterCharDel = service.searchRelevantMemories(queryText, "c-del", "conv-c-del", "阿远", "角色2", 1, 65, windowCutoffOverrideMillis = 1000L)
        assertTrue("删角色级联后绝不可有幽灵记忆", afterCharDel.isEmpty())
    }

    @Test
    fun overflowFallback_otherCharacterWriteIsolation_andTransactionRollbackSelfHeal() = runBlocking {
        // 1. 单角色超上限（maxTotalEntries=4, 插 6 条）无缝退回游标分页召回完整 Top-5
        val tinyPool = MessageEmbeddingMemoryPool(db, db.messageEmbeddingDao(), db.conversationDao(), maxCachedCharacters = 2, maxTotalEntries = 4)
        val tinyService = VectorMemoryService(
            db.messageDao(), db.conversationDao(), embedder, archiveIndex, ourDayIndex, mockk(relaxed = true), tinyPool,
        )
        for (i in 1..6) {
            db.messageDao().upsert(
                MessageEntity("ov-$i", "conv-old", "user", "超限回退测试的第 $i 条高相似记忆内容", i.toLong(), embedding = service.serializeEmbedding(vecWithCosine(0.8 + i * 0.02))),
            )
        }
        val overflowHits = search(tinyService, cutoff = 1000L)
        assertEquals(VectorMemoryService.TOP_K, overflowHits.size)
        assertFalse("超上限角色不应入池", tinyPool.isCharacterCached("c1"))

        // 2. 非缓存角色消息写入不误清热角色池
        search(service, cutoff = 1000L)
        val loadsBeforeOtherChar = pool.fullLoadCount.get()
        seedChar("c-other", "conv-other")
        repo.upsert(MessageEntity("other-1", "conv-other", "user", "其他角色的新消息不应误清当前热角色池", 200L))
        search(service, cutoff = 1000L)
        assertEquals("非缓存角色写入不应触发热角色池重建", loadsBeforeOtherChar, pool.fullLoadCount.get())

        // 3. 外层事务回滚导致指纹漂移时，下次检索自动检出差异并自愈重建
        runCatching {
            db.runInTransaction {
                runBlocking {
                    repo.upsert(MessageEntity("rollback-msg", "conv-cur", "user", "即将回滚的事务内消息内容", 250L))
                    throw IllegalStateException("force rollback")
                }
            }
        }
        val healedHits = search(service, cutoff = 1000L)
        assertEquals(VectorMemoryService.TOP_K, healedHits.size)
        assertTrue("事务回滚后应自动重建自愈", pool.fullLoadCount.get() > loadsBeforeOtherChar)
    }

    @Test
    fun staleBackgroundEmbedAfterDelete_neverResurrectsGhostOrSticksPendingFlag() = runBlocking {
        val keep = MessageEntity("keep-1", "conv-old", "user", "保留在库里的高相似海边回忆内容", 10L, embedding = service.serializeEmbedding(queryVec))
        val victim = MessageEntity("victim-1", "conv-old", "user", "用户发完马上删除的短命高相似记忆", 20L, embedding = null)
        db.messageDao().upsert(keep)
        db.messageDao().upsert(victim)
        // 预热池子（含 keep-1）
        assertEquals(1, search(cutoff = 1000L).size)

        // 用户在后台 ONNX 算完前删除了 victim-1，随后再次预热
        repo.deleteByUuid(victim.messageUUID)
        assertEquals(1, search(cutoff = 1000L).size)

        // 此时过期的后台 embedMessageIfNeeded(victim) 才回来写回
        service.embedMessageIfNeeded(victim)
        val afterStaleEmbed = search(cutoff = 1000L)
        assertEquals(1, afterStaleEmbed.size)
        assertTrue("已删消息绝不可被延迟的 embed 复活为幽灵记忆", afterStaleEmbed.none { it.contains("短命高相似记忆") })

        // 紧接着直接原地清向量（不改变 rowid 指纹）：绝不可因残留 pendingHotInvalidation 被吞掉
        db.messageDao().clearAllEmbeddings()
        assertTrue("残留标记绝不可吞掉后续原地 clearAllEmbeddings", search(cutoff = 1000L).isEmpty())
    }

    @Test
    fun transactionRollbackFollowedByInPlaceClear_neverSwallowsInvalidation() = runBlocking {
        db.messageDao().upsert(
            MessageEntity("rb-keep", "conv-old", "user", "事务回滚前已在池子里的高相似记忆内容", 10L, embedding = service.serializeEmbedding(queryVec)),
        )
        assertEquals(1, search(cutoff = 1000L).size)

        // 外层事务内执行 repo.upsert 后回滚：Room 不会触发 onInvalidated，若冷重建不复位标记会留下残留
        runCatching {
            db.runInTransaction {
                runBlocking {
                    repo.upsert(MessageEntity("rb-new", "conv-cur", "user", "外层事务即将回滚的新消息内容", 200L))
                    throw IllegalStateException("force rollback")
                }
            }
        }
        // 轨一指纹检出回滚并完成冷重建自愈
        assertEquals(1, search(cutoff = 1000L).size)

        // 紧接着直接原地清向量（rowid 指纹不变，全靠轨二失效通知）：必须立刻清零
        db.messageDao().clearAllEmbeddings()
        assertTrue("回滚自愈后绝不可吞掉下一次原地清空", search(cutoff = 1000L).isEmpty())
    }
}
