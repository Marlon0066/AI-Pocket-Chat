package com.situ.aichat.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v53→v54（卷二 §3.4 · 复合索引迁移）：
 * - 删除被新复合索引左前缀完全覆盖的两个旧索引；
 * - 新建 `(conversationUuid, timestamp, messageUUID)` 与
 *   `(conversationUuid, isOfflineMode, offlineSessionId, timestamp)`，消除热点查询 `USE TEMP B-TREE`。
 */
val MIGRATION_53_54 = object : Migration(53, 54) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_messages_conversationUuid`")
        db.execSQL("DROP INDEX IF EXISTS `index_messages_conversationUuid_timestamp`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_messages_conversationUuid_timestamp_messageUUID` " +
                "ON `messages` (`conversationUuid`, `timestamp`, `messageUUID`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_messages_conversationUuid_isOfflineMode_offlineSessionId_timestamp` " +
                "ON `messages` (`conversationUuid`, `isOfflineMode`, `offlineSessionId`, `timestamp`)",
        )
    }
}
