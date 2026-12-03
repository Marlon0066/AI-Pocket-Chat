package com.situ.aichat.data.local

import androidx.room.Room
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.local.entity.LogEntryEntity
import com.situ.aichat.diagnostics.escapeSqlLike
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-1（状态与日志重构·卷一 §7）：
 * 验证 [LogDao] 轻投影新增三列（reasoningTokens / toolInfoJson / hasDetailText）、
 * 全文搜索 `searchRecent` 的 LIKE 特殊字符转义以及 `recentFailureCountSince` 窗口计数。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LogDaoSearchAndProjectionTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: LogDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.logDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun recent_mapsReasoningToolInfoAndHasDetailText() = runBlocking {
        val noTextId = dao.insert(
            LogEntryEntity(
                timestampMillis = 100,
                reasoningTokens = 0,
                toolInfoJson = "",
                fullContext = "",
                requestJson = "",
            ),
        )
        val fullContextOnlyId = dao.insert(
            LogEntryEntity(
                timestampMillis = 200,
                reasoningTokens = 320,
                toolInfoJson = """{"called":["record_promise"]}""",
                fullContext = "发给角色的正文",
                requestJson = "",
            ),
        )
        val requestJsonOnlyId = dao.insert(
            LogEntryEntity(
                timestampMillis = 300,
                reasoningTokens = 12,
                toolInfoJson = "",
                fullContext = "",
                requestJson = """{"messages":[]}""",
            ),
        )

        val rows = dao.recent(10).first().associateBy { it.id }

        val noText = rows.getValue(noTextId)
        assertEquals(0, noText.reasoningTokens)
        assertEquals("", noText.toolInfoJson)
        assertFalse(noText.hasDetailText)

        val fullOnly = rows.getValue(fullContextOnlyId)
        assertEquals(320, fullOnly.reasoningTokens)
        assertEquals("""{"called":["record_promise"]}""", fullOnly.toolInfoJson)
        assertTrue(fullOnly.hasDetailText)

        val reqOnly = rows.getValue(requestJsonOnlyId)
        assertEquals(12, reqOnly.reasoningTokens)
        assertTrue(reqOnly.hasDetailText)
    }

    @Test
    fun searchRecent_escapesLikeWildcardsLiterally() = runBlocking {
        val literalPercent = dao.insert(
            LogEntryEntity(timestampMillis = 100, fullContext = "进度达到 100% 完成"),
        )
        dao.insert(
            LogEntryEntity(timestampMillis = 200, fullContext = "进度达到 1000 完成"),
        )
        val literalUnderscore = dao.insert(
            LogEntryEntity(timestampMillis = 300, responseContent = "标签 foo_bar 已生效"),
        )
        dao.insert(
            LogEntryEntity(timestampMillis = 400, responseContent = "标签 fooxbar 已生效"),
        )
        val literalBackslash = dao.insert(
            LogEntryEntity(timestampMillis = 500, errorMessage = """path C:\logs\err"""),
        )
        dao.insert(
            LogEntryEntity(timestampMillis = 600, errorMessage = "path C:logs_err"),
        )

        val percentHits = dao.searchRecent(escapeSqlLike("100%"))
        assertEquals(listOf(literalPercent), percentHits.map { it.id })

        val underscoreHits = dao.searchRecent(escapeSqlLike("foo_bar"))
        assertEquals(listOf(literalUnderscore), underscoreHits.map { it.id })

        val backslashHits = dao.searchRecent(escapeSqlLike("""C:\logs"""))
        assertEquals(listOf(literalBackslash), backslashHits.map { it.id })
    }

    @Test
    fun searchRecent_matchesAcrossAllIndexedFieldsAndOrdersDescending() = runBlocking {
        val idTool = dao.insert(
            LogEntryEntity(timestampMillis = 100, toolInfoJson = """{"name":"calendar_action"}"""),
        )
        val idChar = dao.insert(
            LogEntryEntity(timestampMillis = 200, characterName = "星河calendar"),
        )
        val idModel = dao.insert(
            LogEntryEntity(timestampMillis = 200, modelName = "calendar-pro-v2"),
        )
        dao.insert(
            LogEntryEntity(timestampMillis = 300, fullContext = "无关内容"),
        )

        val hits = dao.searchRecent(escapeSqlLike("calendar"), limit = 2)
        assertEquals("同毫秒按 id DESC 排序且遵守 limit", listOf(idModel, idChar), hits.map { it.id })

        val allHits = dao.searchRecent(escapeSqlLike("calendar"), limit = 10)
        assertEquals(listOf(idModel, idChar, idTool), allHits.map { it.id })
    }

    @Test
    fun recentFailureCountSince_countsOnlyFailuresAtOrAfterBoundary() = runBlocking {
        dao.insert(LogEntryEntity(timestampMillis = 999, isSuccess = false))
        dao.insert(LogEntryEntity(timestampMillis = 1000, isSuccess = false))
        dao.insert(LogEntryEntity(timestampMillis = 1500, isSuccess = true))
        dao.insert(LogEntryEntity(timestampMillis = 2000, isSuccess = false))

        assertEquals(2, dao.recentFailureCountSince(1000).first())
        assertEquals(1, dao.recentFailureCountSince(2000).first())
        assertEquals(0, dao.recentFailureCountSince(2001).first())
    }
}
