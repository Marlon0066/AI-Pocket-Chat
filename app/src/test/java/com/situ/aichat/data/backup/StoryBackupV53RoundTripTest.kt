package com.situ.aichat.data.backup

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.story.StoryStatus
import com.situ.aichat.story.StoryUpdateMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-10（故事重构卷一 §7 · E3）：v53 新字段备份往返 + 老备份导入平滑升级测试。
 */
class StoryBackupV53RoundTripTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun v53Fields_roundTripWithoutLoss_andNeverExportEmbedding() {
        val story = StoryEntity(
            id = "s-v53",
            title = "渡口长夜",
            genre = "悬疑",
            storyMasterArchive = "【剧情脉络】\n第1-10章渡口线索展开。",
            lastArchiveChapter = 10,
            archiveIntervalOverride = 15,
            cachedLatestChapterNumber = 12,
        )
        val chapter = StoryChapterEntity(
            id = "c-11",
            storyId = "s-v53",
            chapterNumber = 11,
            title = "潮声",
            content = "正文内容",
            sentUserPrompt = "请继续创作第 11 章。",
            embedding = byteArrayOf(1, 2, 3, 4),
        )

        val export = story.toExport(listOf(chapter.toExport()), emptyList())
        val raw = json.encodeToString(StoryExport.serializer(), export)
        assertFalse("embedding 绝不进备份 JSON", raw.contains("embedding"))

        val decoded = json.decodeFromString(StoryExport.serializer(), raw)
        val restoredStory = decoded.toEntity()
        val restoredChapter = decoded.chapters!!.single().toEntity(story.id)

        assertEquals(story.storyMasterArchive, restoredStory.storyMasterArchive)
        assertEquals(10, restoredStory.lastArchiveChapter)
        assertEquals(15, restoredStory.archiveIntervalOverride)
        assertEquals("请继续创作第 11 章。", restoredChapter.sentUserPrompt)
        assertNull("导入时向量置 null 交后台重嵌", restoredChapter.embedding)
        assertNull(restoredChapter.unlockAt)
    }

    @Test
    fun legacyBackupImport_mergesArchiveAndUnlocksChaseAndNormalizesStatus() {
        val legacyJson = """
            {
              "id": "s-old",
              "title": "旧书",
              "genre": "言情",
              "updateMode": "chase",
              "status": "waitingChoice",
              "storySummary": "前十章相识。",
              "storyBible": "- 陆沉｜建筑师｜最后出场：第8章",
              "intimacyLedger": "[里程碑] 第5章雨中撑伞",
              "sceneLedger": "第8章·画廊闭馆",
              "lastCompressedAtChapter": 6,
              "lastBibleCompressedAtChapter": 8,
              "cachedLatestChapterNumber": 10,
              "cachedHasPendingChoice": true,
              "chapters": [
                {
                  "id": "c-old-1",
                  "chapterNumber": 1,
                  "title": "初见",
                  "content": "旧正文",
                  "unlockAt": 1999999999000
                }
              ]
            }
        """.trimIndent()

        val decoded = json.decodeFromString(StoryExport.serializer(), legacyJson)
        val story = decoded.toEntity()
        val chapter = decoded.chapters!!.single().toEntity(story.id)

        assertEquals(StoryUpdateMode.FREE, story.updateMode)
        assertEquals(StoryStatus.SERIALIZING, story.status)
        assertFalse(story.cachedHasPendingChoice)
        assertEquals(8, story.lastArchiveChapter)
        assertNull(story.archiveIntervalOverride)
        val archive = story.storyMasterArchive!!
        assertTrue(archive.contains("【剧情脉络】\n前十章相识。"))
        assertTrue(archive.contains("【人物状态档案】\n- 陆沉｜建筑师｜最后出场：第8章"))
        assertTrue(archive.contains("【关系与场景台账】"))
        assertTrue(archive.contains("[里程碑] 第5章雨中撑伞"))
        assertTrue(archive.contains("第8章·画廊闭馆"))
        assertNull("老备份锁章必须解封", chapter.unlockAt)
        assertNull(chapter.sentUserPrompt)
        assertNull(chapter.embedding)
    }

    @Test
    fun legacyBackupImport_pausedStatusNormalizesToSerializing() {
        val pausedExport = StoryExport(
            id = "s-paused",
            title = "暂停旧书",
            status = StoryStatus.PAUSED,
            updateMode = StoryUpdateMode.CHASE,
            cachedHasPendingChoice = true,
        )
        val entity = pausedExport.toEntity()
        assertEquals(StoryStatus.SERIALIZING, entity.status)
        assertEquals(StoryUpdateMode.FREE, entity.updateMode)
        assertFalse(entity.cachedHasPendingChoice)
        assertNull(entity.storyMasterArchive)
        assertEquals(0, entity.lastArchiveChapter)
    }
}
