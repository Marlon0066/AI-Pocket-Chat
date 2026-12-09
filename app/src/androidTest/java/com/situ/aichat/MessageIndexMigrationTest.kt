package com.situ.aichat

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.MIGRATION_53_54
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T3-1（卷二 §3.4 / §7 · E13）：验证 Room v53→v54 复合索引迁移：
 * 1) 线上/线下消息与 `embedding` BLOB 100% 无损保留，`runMigrationsAndValidate` 对照 `54.json` 通过；
 * 2) 两个旧冗余索引被移除，两条新复合索引就位；
 * 3) `observeVisibleWindowed`、`getRecent`、`observeOfflineSessionMessages` 的 `EXPLAIN QUERY PLAN`
 *    均命中目标复合索引且零 `TEMP B-TREE`。
 */
@RunWith(AndroidJUnit4::class)
class MessageIndexMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun migration53To54PreservesMessagesAndUsesCompositeIndexesWithoutTempBTree() {
        val onlineEmbedding = byteArrayOf(1, 2, 3, 4)
        val offlineEmbedding = byteArrayOf(9, 8, 7)

        helper.createDatabase(TEST_DB, 53).apply {
            execSQL("PRAGMA foreign_keys=OFF")
            // 种子父会话行（53.json conversations 全部 25 个 NOT NULL 列）
            execSQL(
                "INSERT INTO conversations (" +
                    "uuid, title, characterUuid, creationDate, isPinned, isArchived, " +
                    "isReservedForNotifications, lastMessagePreview, lastMessageRole, moodEmoji, moodText, " +
                    "moodColorName, cachedUnreadCount, voiceRoundsSinceLastVoice, voiceNextThreshold, " +
                    "isInOfflineMode, currentSceneProgress, pendingOfflineSummaryFailCount, " +
                    "offlineSummaryFallbackSessionIds, offlineEndHoldTurns, inSceneRecapText, " +
                    "inSceneRecapSessionKey, inSceneRecapUntilMillis, compactionDraftNotes, compactionDraftUntilMillis" +
                    ") VALUES (" +
                    "'conv-1', '测试会话', 'char-1', 1700000000000, 0, 0, " +
                    "0, 'hello', 'assistant', '😀', '', " +
                    "'blue', 0, 0, 3, " +
                    "0, '', 0, " +
                    "'', 0, '', " +
                    "'', 0, '', 0" +
                    ")",
            )
            // 种子消息行（53.json messages 全部 13 个 NOT NULL 列 + offlineSessionId + embedding）
            execSQL(
                "INSERT INTO messages (" +
                    "messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, " +
                    "isPartOfVoiceCall, mediaMemorySummary, isContentRevealed, isHeldForDelivery, " +
                    "isPetMessage, isOfflineMode, messageKindRaw, offlineSessionId, embedding" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    "msg-online-1", "conv-1", "user", "线上消息1", 1700000001000L, 0,
                    0, "", 1, 0,
                    0, 0, "plain_text", null, onlineEmbedding,
                ),
            )
            execSQL(
                "INSERT INTO messages (" +
                    "messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, " +
                    "isPartOfVoiceCall, mediaMemorySummary, isContentRevealed, isHeldForDelivery, " +
                    "isPetMessage, isOfflineMode, messageKindRaw, offlineSessionId, embedding" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    "msg-online-2", "conv-1", "assistant", "线上消息2", 1700000001000L, 0,
                    0, "", 1, 0,
                    0, 0, "plain_text", null, null,
                ),
            )
            execSQL(
                "INSERT INTO messages (" +
                    "messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, " +
                    "isPartOfVoiceCall, mediaMemorySummary, isContentRevealed, isHeldForDelivery, " +
                    "isPetMessage, isOfflineMode, messageKindRaw, offlineSessionId, embedding" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(
                    "msg-offline-1", "conv-1", "assistant", "线下剧场片段", 1700000002000L, 0,
                    0, "", 1, 0,
                    0, 1, "plain_text", "sess-1", offlineEmbedding,
                ),
            )
            close()
        }

        helper.runMigrationsAndValidate(TEST_DB, 54, true, MIGRATION_53_54).use { db ->
            // 1) 验证数据与 embedding BLOB 无损保留
            db.query("SELECT COUNT(*) FROM messages WHERE conversationUuid = 'conv-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(3, c.getInt(0))
            }
            db.query("SELECT content, embedding FROM messages WHERE messageUUID = 'msg-online-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("线上消息1", c.getString(0))
                assertArrayEquals(onlineEmbedding, c.getBlob(1))
            }
            db.query("SELECT content, offlineSessionId, embedding FROM messages WHERE messageUUID = 'msg-offline-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("线下剧场片段", c.getString(0))
                assertEquals("sess-1", c.getString(1))
                assertArrayEquals(offlineEmbedding, c.getBlob(2))
            }

            // 2) 验证索引集（旧冗余索引已删，新复合索引就位）
            val indexNames = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'messages'").use { c ->
                while (c.moveToNext()) indexNames.add(c.getString(0))
            }
            assertFalse(indexNames.contains("index_messages_conversationUuid"))
            assertFalse(indexNames.contains("index_messages_conversationUuid_timestamp"))
            assertTrue(indexNames.contains("index_messages_timestamp"))
            assertTrue(indexNames.contains(IDX_CONV_TS_UUID))
            assertTrue(indexNames.contains(IDX_CONV_OFFLINE))

            // 3) 验证 3 条高频查询 EXPLAIN QUERY PLAN 命中新索引且零 TEMP B-TREE
            val visiblePlan = explainQueryPlan(
                db,
                "SELECT messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, isPartOfVoiceCall, " +
                    "audioRelativePath, audioDuration, imageRelativePath, imageThumbnailRelativePath, mediaMemorySummary, " +
                    "isContentRevealed, isHeldForDelivery, scheduledDeliveryDate, quotedMessageUUID, quotedContent, " +
                    "quotedSenderRole, emotionTag, isPetMessage, isOfflineMode, offlineSessionId, messageKindRaw " +
                    "FROM messages WHERE conversationUuid = 'conv-1' AND isHeldForDelivery = 0 " +
                    "AND messageKindRaw != 'system_hint' " +
                    "AND (isOfflineMode = 0 OR messageKindRaw = 'offline_marker_end') " +
                    "AND isPartOfVoiceCall = 0 " +
                    "ORDER BY timestamp DESC, messageUUID DESC LIMIT 50",
            )
            assertTrue("observeVisibleWindowed 须命中复合索引，实际=$visiblePlan", visiblePlan.contains(IDX_CONV_TS_UUID))
            assertFalse("observeVisibleWindowed 不可出现 TEMP B-TREE，实际=$visiblePlan", visiblePlan.contains("TEMP B-TREE", ignoreCase = true))

            val recentPlan = explainQueryPlan(
                db,
                "SELECT messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, isPartOfVoiceCall, " +
                    "audioRelativePath, audioDuration, imageRelativePath, imageThumbnailRelativePath, mediaMemorySummary, " +
                    "isContentRevealed, isHeldForDelivery, scheduledDeliveryDate, quotedMessageUUID, quotedContent, " +
                    "quotedSenderRole, emotionTag, isPetMessage, isOfflineMode, offlineSessionId, messageKindRaw " +
                    "FROM messages WHERE conversationUuid = 'conv-1' " +
                    "ORDER BY timestamp DESC, messageUUID DESC LIMIT 50",
            )
            assertTrue("getRecent 须命中复合索引，实际=$recentPlan", recentPlan.contains(IDX_CONV_TS_UUID))
            assertFalse("getRecent 不可出现 TEMP B-TREE，实际=$recentPlan", recentPlan.contains("TEMP B-TREE", ignoreCase = true))

            val offlinePlan = explainQueryPlan(
                db,
                "SELECT messageUUID, conversationUuid, roleRaw, content, timestamp, isVoiceMessage, isPartOfVoiceCall, " +
                    "audioRelativePath, audioDuration, imageRelativePath, imageThumbnailRelativePath, mediaMemorySummary, " +
                    "isContentRevealed, isHeldForDelivery, scheduledDeliveryDate, quotedMessageUUID, quotedContent, " +
                    "quotedSenderRole, emotionTag, isPetMessage, isOfflineMode, offlineSessionId, messageKindRaw " +
                    "FROM messages WHERE conversationUuid = 'conv-1' AND isOfflineMode = 1 " +
                    "AND offlineSessionId = 'sess-1' AND isHeldForDelivery = 0 " +
                    "ORDER BY timestamp ASC",
            )
            assertTrue("observeOfflineSessionMessages 须命中线下复合索引，实际=$offlinePlan", offlinePlan.contains(IDX_CONV_OFFLINE))
            assertFalse("observeOfflineSessionMessages 不可出现 TEMP B-TREE，实际=$offlinePlan", offlinePlan.contains("TEMP B-TREE", ignoreCase = true))
        }
    }

    private fun explainQueryPlan(db: SupportSQLiteDatabase, sql: String): String {
        val lines = mutableListOf<String>()
        db.query("EXPLAIN QUERY PLAN $sql").use { c ->
            val detailCol = c.getColumnIndex("detail").takeIf { it >= 0 } ?: (c.columnCount - 1)
            while (c.moveToNext()) {
                lines.add(c.getString(detailCol))
            }
        }
        return lines.joinToString("\n")
    }

    private companion object {
        const val TEST_DB = "message-index-migration-test.db"
        const val IDX_CONV_TS_UUID = "index_messages_conversationUuid_timestamp_messageUUID"
        const val IDX_CONV_OFFLINE = "index_messages_conversationUuid_isOfflineMode_offlineSessionId_timestamp"
    }
}
