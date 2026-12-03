package com.situ.aichat

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.MIGRATION_52_53
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T3-1（故事重构卷一 §7 · E1 / E2）：v52 插入 3 本代表书 → 迁到 v53（`runMigrationsAndValidate` 对照 53.json）→
 * 校验 5 新列就位、追更解封与 `waitingChoice/paused → serializing` 归一、`storyMasterArchive` 无损合并、
 * `lastArchiveChapter` 初始化及新列可正常读写。
 *
 * 种子 INSERT 列清单按 52.json `stories`（19 NOT NULL 列）与 `story_chapters`（9 NOT NULL 列）机器推导（PITFALLS §1a）。
 */
@RunWith(AndroidJUnit4::class)
class StoryRefactorMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun migration52To53UpgradesLegacyStoriesAndUnlocksChaseChapters() {
        helper.createDatabase(TEST_DB, 52).apply {
            execSQL("PRAGMA foreign_keys=OFF")

            // 书①：waitingChoice + chase + 未来锁章 + 4 项旧叙事记录 + 旧压缩水位线
            execSQL(
                "INSERT INTO stories (" +
                    "id, title, genre, coverColorScheme, createdAt, updatedAt, writingStyle, " +
                    "chapterLengthPreference, autoExtendCount, chatInfluenceWeight, narrativePerson, " +
                    "updateMode, unlockHour, unlockMinute, worldInfoEnabled, status, " +
                    "pendingBeatsUserEdited, cachedChapterCount, cachedHasPendingChoice, " +
                    "storySummary, storyBible, intimacyLedger, sceneLedger, " +
                    "lastCompressedAtChapter, lastBibleCompressedAtChapter, cachedLatestChapterNumber" +
                    ") VALUES (" +
                    "'story-legacy', '渡口雨', '悬疑', 'amber', 1700000000000, 1700000010000, '严肃文学', " +
                    "3000, 0, 'medium', 'second', " +
                    "'chase', 20, 0, 1, 'waitingChoice', " +
                    "0, 12, 1, " +
                    "'前十章雾中渡口。', '- 沈砚｜刑警｜最后出场：第10章', '[里程碑] 第6章递伞', '第10章·旧渡口', " +
                    "8, 10, 12" +
                    ")",
            )
            // 书① 的 2 章（含未来 unlockAt）
            execSQL(
                "INSERT INTO story_chapters (" +
                    "id, storyId, chapterNumber, title, createdAt, content, mood, hasChoice, aiSuggestedEnding, unlockAt" +
                    ") VALUES (" +
                    "'ch-1', 'story-legacy', 1, '起雾', 1700000001000, '第一章正文', 'tense', 1, 0, 1999999999000" +
                    ")",
            )
            execSQL(
                "INSERT INTO story_chapters (" +
                    "id, storyId, chapterNumber, title, createdAt, content, mood, hasChoice, aiSuggestedEnding, unlockAt" +
                    ") VALUES (" +
                    "'ch-2', 'story-legacy', 2, '回声', 1700000002000, '第二章正文', 'peaceful', 0, 0, 1999999999999" +
                    ")",
            )

            // 书②：paused 旧书
            execSQL(
                "INSERT INTO stories (" +
                    "id, title, genre, coverColorScheme, createdAt, updatedAt, writingStyle, " +
                    "chapterLengthPreference, autoExtendCount, chatInfluenceWeight, narrativePerson, " +
                    "updateMode, unlockHour, unlockMinute, worldInfoEnabled, status, " +
                    "pendingBeatsUserEdited, cachedChapterCount, cachedHasPendingChoice" +
                    ") VALUES (" +
                    "'story-paused', '暂停旧书', '言情', 'rose', 1700000003000, 1700000004000, '轻松幽默', " +
                    "1500, 0, 'medium', 'second', " +
                    "'chase', 21, 30, 1, 'paused', " +
                    "0, 3, 0" +
                    ")",
            )

            // 书③：空白新书
            execSQL(
                "INSERT INTO stories (" +
                    "id, title, genre, coverColorScheme, createdAt, updatedAt, writingStyle, " +
                    "chapterLengthPreference, autoExtendCount, chatInfluenceWeight, narrativePerson, " +
                    "updateMode, unlockHour, unlockMinute, worldInfoEnabled, status, " +
                    "pendingBeatsUserEdited, cachedChapterCount, cachedHasPendingChoice" +
                    ") VALUES (" +
                    "'story-blank', '新开故事', '奇幻', 'violet', 1700000005000, 1700000006000, '古风', " +
                    "1500, 0, 'none', 'first', " +
                    "'free', 20, 0, 1, 'serializing', " +
                    "0, 0, 0" +
                    ")",
            )
            close()
        }

        helper.runMigrationsAndValidate(TEST_DB, 53, true, MIGRATION_52_53).use { db ->
            // 校验书①
            db.query(
                "SELECT status, updateMode, cachedHasPendingChoice, lastArchiveChapter, " +
                    "storyMasterArchive, archiveIntervalOverride IS NULL " +
                    "FROM stories WHERE id = 'story-legacy'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("serializing", c.getString(0))
                assertEquals("free", c.getString(1))
                assertEquals(0, c.getInt(2))
                assertEquals(10, c.getInt(3))
                val archive = c.getString(4)
                assertTrue(archive.contains("【剧情脉络】\n前十章雾中渡口。"))
                assertTrue(archive.contains("【人物状态档案】\n- 沈砚｜刑警｜最后出场：第10章"))
                assertTrue(archive.contains("【关系与场景台账】"))
                assertTrue(archive.contains("[里程碑] 第6章递伞"))
                assertTrue(archive.contains("第10章·旧渡口"))
                assertEquals(1, c.getInt(5))
            }

            // 校验书②
            db.query(
                "SELECT status, updateMode, cachedHasPendingChoice, lastArchiveChapter, storyMasterArchive IS NULL " +
                    "FROM stories WHERE id = 'story-paused'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("serializing", c.getString(0))
                assertEquals("free", c.getString(1))
                assertEquals(0, c.getInt(2))
                assertEquals(0, c.getInt(3))
                assertEquals(1, c.getInt(4))
            }

            // 校验书③
            db.query(
                "SELECT status, updateMode, lastArchiveChapter, storyMasterArchive IS NULL " +
                    "FROM stories WHERE id = 'story-blank'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("serializing", c.getString(0))
                assertEquals("free", c.getString(1))
                assertEquals(0, c.getInt(2))
                assertEquals(1, c.getInt(3))
            }

            // 校验旧章 unlockAt 全清、sentUserPrompt/embedding 初始 NULL
            db.query(
                "SELECT COUNT(*) FROM story_chapters WHERE unlockAt IS NOT NULL",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            db.query(
                "SELECT sentUserPrompt IS NULL, embedding IS NULL FROM story_chapters WHERE id = 'ch-1'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
                assertEquals(1, c.getInt(1))
            }

            // 校验新列可正常读写
            val sampleEmbedding = byteArrayOf(10, 20, 30, 40)
            db.execSQL(
                "UPDATE stories SET storyMasterArchive = '新版总档', lastArchiveChapter = 12, " +
                    "archiveIntervalOverride = 15 WHERE id = 'story-blank'",
            )
            db.execSQL(
                "UPDATE story_chapters SET sentUserPrompt = '尾针原文', embedding = ? WHERE id = 'ch-1'",
                arrayOf(sampleEmbedding),
            )
            db.query(
                "SELECT storyMasterArchive, lastArchiveChapter, archiveIntervalOverride " +
                    "FROM stories WHERE id = 'story-blank'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("新版总档", c.getString(0))
                assertEquals(12, c.getInt(1))
                assertEquals(15, c.getInt(2))
            }
            db.query(
                "SELECT sentUserPrompt, embedding FROM story_chapters WHERE id = 'ch-1'",
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("尾针原文", c.getString(0))
                assertTrue(sampleEmbedding.contentEquals(c.getBlob(1)))
            }
        }
    }

    private companion object {
        const val TEST_DB = "story-refactor-migration-test.db"
    }
}
