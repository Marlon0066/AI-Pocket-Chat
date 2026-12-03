package com.situ.aichat.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.situ.aichat.story.StoryLegacyArchiveMerger

/**
 * v52→v53（故事重构卷一 §3.1）：
 * 1. `stories` 新增 `storyMasterArchive`、`lastArchiveChapter`、`archiveIntervalOverride` 3 列；
 * 2. `story_chapters` 新增 `sentUserPrompt`、`embedding` 2 列；
 * 3. 解封全部旧追更锁并将 `waitingChoice` / `paused` 平滑归一为 `serializing`；
 * 4. 以旧压缩水位线初始化 `lastArchiveChapter`，经 [StoryLegacyArchiveMerger] 无损合并老总档。
 */
val MIGRATION_52_53 = object : Migration(52, 53) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `stories` ADD COLUMN `storyMasterArchive` TEXT")
        db.execSQL("ALTER TABLE `stories` ADD COLUMN `lastArchiveChapter` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `stories` ADD COLUMN `archiveIntervalOverride` INTEGER")
        db.execSQL("ALTER TABLE `story_chapters` ADD COLUMN `sentUserPrompt` TEXT")
        db.execSQL("ALTER TABLE `story_chapters` ADD COLUMN `embedding` BLOB")

        // 1. 废弃 waitingChoice / paused 与追更锁：全部平滑归一为 free + serializing，解封全部旧锁章
        db.execSQL(
            "UPDATE `stories` SET `status` = 'serializing', `cachedHasPendingChoice` = 0 " +
                "WHERE `status` IN ('waitingChoice', 'paused') OR `cachedHasPendingChoice` != 0",
        )
        db.execSQL("UPDATE `stories` SET `updateMode` = 'free' WHERE `updateMode` != 'free'")
        db.execSQL("UPDATE `story_chapters` SET `unlockAt` = NULL WHERE `unlockAt` IS NOT NULL")

        // 2. 用既有压缩水位线初始化 lastArchiveChapter（夹在 0..cachedLatestChapterNumber）
        db.execSQL(
            "UPDATE `stories` SET `lastArchiveChapter` = " +
                "MIN(COALESCE(`cachedLatestChapterNumber`, 0), " +
                "MAX(COALESCE(`lastCompressedAtChapter`, 0), COALESCE(`lastBibleCompressedAtChapter`, 0))) " +
                "WHERE `lastArchiveChapter` = 0 " +
                "AND (COALESCE(`lastCompressedAtChapter`, 0) > 0 OR COALESCE(`lastBibleCompressedAtChapter`, 0) > 0)",
        )

        // 3. 将存量老书的旧摘要/圣经/账本无损合并进 storyMasterArchive（与老备份导入共单源 StoryLegacyArchiveMerger）
        val updates = mutableListOf<Pair<String, String>>()
        db.query(
            "SELECT `id`, `storySummary`, `storyBible`, `intimacyLedger`, `sceneLedger` " +
                "FROM `stories` WHERE `storyMasterArchive` IS NULL",
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val merged = StoryLegacyArchiveMerger.merge(
                    storySummary = if (c.isNull(1)) null else c.getString(1),
                    storyBible = if (c.isNull(2)) null else c.getString(2),
                    intimacyLedger = if (c.isNull(3)) null else c.getString(3),
                    sceneLedger = if (c.isNull(4)) null else c.getString(4),
                )
                if (merged != null) updates.add(id to merged)
            }
        }
        for ((id, merged) in updates) {
            db.execSQL("UPDATE `stories` SET `storyMasterArchive` = ? WHERE `id` = ?", arrayOf(merged, id))
        }
    }
}
