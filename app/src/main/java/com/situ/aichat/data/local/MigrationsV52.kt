package com.situ.aichat.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v51→v52（热聊缓存冻结与闲时无损收口 §3.1）：`conversations` 加 4 个热聊窗口锚点与分块收口草稿列。 */
val MIGRATION_51_52 = object : Migration(51, 52) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `conversations` ADD COLUMN `pinnedWindowStartTs` INTEGER")
        db.execSQL("ALTER TABLE `conversations` ADD COLUMN `compactionDraftNotes` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `conversations` ADD COLUMN `compactionDraftUntilMillis` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `conversations` ADD COLUMN `compactionDraftAnchorTs` INTEGER")
    }
}
