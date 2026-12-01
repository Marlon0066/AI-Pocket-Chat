package com.situ.aichat

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.MIGRATION_51_52
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T3-1（热聊缓存冻结与闲时无损收口 §7·E1）：v51 插入存量 `conversations` 行 → 迁到 v52
 * （`runMigrationsAndValidate` 对照 52.json）→ ①旧行全部列原值不变；②4 个新列落 `NULL / '' / 0 / NULL`；
 * ③4 个新列可正常更新与回读。
 * 种子 INSERT 列清单 = 51.json `conversations` 里「NOT NULL 且无 SQL DEFAULT」的全部 23 列（机器推导·PITFALLS §1a）。
 */
@RunWith(AndroidJUnit4::class)
class HotSessionMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun migration51To52AddsHotSessionColumnsPreservingExistingRows() {
        helper.createDatabase(TEST_DB, 51).apply {
            execSQL("PRAGMA foreign_keys=OFF")
            execSQL(
                "INSERT INTO conversations (" +
                    "uuid, title, characterUuid, creationDate, isPinned, isArchived, isReservedForNotifications, " +
                    "lastMessagePreview, lastMessageRole, moodEmoji, moodText, moodColorName, cachedUnreadCount, " +
                    "voiceRoundsSinceLastVoice, voiceNextThreshold, isInOfflineMode, currentSceneProgress, " +
                    "pendingOfflineSummaryFailCount, offlineSummaryFallbackSessionIds, offlineEndHoldTurns, " +
                    "inSceneRecapText, inSceneRecapSessionKey, inSceneRecapUntilMillis" +
                    ") VALUES (" +
                    "'conv-1', '林晚', 'char-1', 1700000000000, 1, 0, 0, " +
                    "'晚安呀', 'assistant', '😊', '开心', 'green', 2, " +
                    "3, 8, 0, '', " +
                    "0, '', 0, " +
                    "'recap-sentinel', 'session-sentinel', 1700000050000" +
                    ")",
            )
            close()
        }

        helper.runMigrationsAndValidate(TEST_DB, 52, true, MIGRATION_51_52).use { db ->
            db.query(
                "SELECT title, characterUuid, isPinned, lastMessagePreview, inSceneRecapText, " +
                    "pinnedWindowStartTs IS NULL, compactionDraftNotes, compactionDraftUntilMillis, " +
                    "compactionDraftAnchorTs IS NULL " +
                    "FROM conversations WHERE uuid = 'conv-1'",
            ).use { c ->
                assertTrue("存量会话行必须还在", c.moveToFirst())
                assertEquals("林晚", c.getString(0))
                assertEquals("char-1", c.getString(1))
                assertEquals(1, c.getInt(2))
                assertEquals("晚安呀", c.getString(3))
                assertEquals("recap-sentinel", c.getString(4))
                assertEquals("pinnedWindowStartTs 落 NULL", 1, c.getInt(5))
                assertEquals("compactionDraftNotes 落空串", "", c.getString(6))
                assertEquals("compactionDraftUntilMillis 落 0", 0L, c.getLong(7))
                assertEquals("compactionDraftAnchorTs 落 NULL", 1, c.getInt(8))
            }

            db.execSQL(
                "UPDATE conversations SET pinnedWindowStartTs = 1700000100000, " +
                    "compactionDraftNotes = 'draft-note', compactionDraftUntilMillis = 1700000200000, " +
                    "compactionDraftAnchorTs = 1700000300000 WHERE uuid = 'conv-1'",
            )
            db.query(
                "SELECT pinnedWindowStartTs, compactionDraftNotes, compactionDraftUntilMillis, compactionDraftAnchorTs " +
                    "FROM conversations WHERE uuid = 'conv-1'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1700000100000L, c.getLong(0))
                assertEquals("draft-note", c.getString(1))
                assertEquals(1700000200000L, c.getLong(2))
                assertEquals(1700000300000L, c.getLong(3))
            }
        }
    }

    private companion object {
        const val TEST_DB = "hot-session-migration-test.db"
    }
}
