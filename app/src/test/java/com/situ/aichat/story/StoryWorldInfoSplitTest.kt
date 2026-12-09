package com.situ.aichat.story

import com.situ.aichat.data.local.dao.WorldBookDao
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.local.entity.WorldBookEntity
import com.situ.aichat.data.local.entity.WorldBookEntryEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.worldbook.WorldBookVectorService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T1-8（故事重构卷一 §7 · E8）：[StoryWorldInfoService.buildSplitWorldInfo] 双层缓存分层注入测试。
 */
class StoryWorldInfoSplitTest {

    private lateinit var worldBookDao: WorldBookDao
    private lateinit var worldBookVectorService: WorldBookVectorService
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var service: StoryWorldInfoService

    private val story = StoryEntity(
        id = "story-1",
        title = "雾港",
        genre = "奇幻",
        worldInfoEnabled = true,
        worldSetting = "雾港是蒸汽与旧神共存的港口",
        pendingChapterBeats = "旧废弃节拍关键词_FORBIDDEN",
    )
    private val roles = listOf(
        StoryCharacterRoleEntity(id = "r1", storyId = "story-1", roleName = "林晚", isUserRole = true),
        StoryCharacterRoleEntity(id = "r2", storyId = "story-1", roleName = "沈砚", isUserRole = false, characterId = "char-1"),
    )
    private val book = WorldBookEntity(uuid = "book-1", name = "雾港设定集", enabled = true)

    @Before
    fun setUp() {
        worldBookDao = mockk()
        worldBookVectorService = mockk()
        settingsRepository = mockk()
        coEvery { settingsRepository.getAppSettings() } returns AppSettings(worldSystemEnabled = true)
        coEvery { worldBookVectorService.matchedEntryUuids(any(), any(), any()) } returns emptySet()
        service = StoryWorldInfoService(worldBookDao, worldBookVectorService, settingsRepository)
    }

    @Test
    fun constantAndDynamicEntries_splitCleanlyWithIndependentBudgets() = runBlocking {
        val constantEntry = WorldBookEntryEntity(
            uuid = "e-const",
            bookUuid = "book-1",
            uid = 1,
            constant = true,
            enabled = true,
            insertionOrder = 10,
            content = "蓝灯常驻：{{char}}与{{user}}居住在雾港。",
        )
        val overflowConstant = WorldBookEntryEntity(
            uuid = "e-const-big",
            bookUuid = "book-1",
            uid = 2,
            constant = true,
            enabled = true,
            insertionOrder = 20,
            content = "超预算常驻_" + "甲".repeat(1_250),
        )
        val dynamicHit = WorldBookEntryEntity(
            uuid = "e-dyn-hit",
            bookUuid = "book-1",
            uid = 3,
            constant = false,
            enabled = true,
            keysJson = """["怀表"]""",
            content = "动态设定：黄铜怀表是旧时钟塔的钥匙。",
        )
        val dynamicMissOnDeprecatedBeats = WorldBookEntryEntity(
            uuid = "e-dyn-beats",
            bookUuid = "book-1",
            uid = 4,
            constant = false,
            enabled = true,
            keysJson = """["旧废弃节拍关键词_FORBIDDEN"]""",
            content = "不应因已废弃 pendingChapterBeats 触发。",
        )
        coEvery { worldBookDao.activeBooksForCharacter("char-1") } returns listOf(book)
        coEvery { worldBookDao.entriesForBooks(listOf("book-1")) } returns listOf(
            constantEntry, overflowConstant, dynamicHit, dynamicMissOnDeprecatedBeats,
        )

        val latest = StoryChapterEntity(
            id = "ch-1",
            storyId = "story-1",
            chapterNumber = 1,
            title = "雾起",
            content = "她在雨幕里翻开大衣，摸到了冰冷的物件。",
        )
        val split = service.buildSplitWorldInfo(
            story = story,
            roles = roles,
            latestChapter = latest,
            userDirection = "拿出怀表对照钟塔铭文",
        )

        // 常驻层：含宏展开的蓝灯条目，超 1,200 字预算的第 2 条被独立裁剪，且绝不含动态条目
        val staticConstant = split.staticConstant
        assertNotNull(staticConstant)
        assertTrue(staticConstant!!.contains("蓝灯常驻：沈砚与林晚居住在雾港。"))
        assertFalse(staticConstant.contains("超预算常驻_"))
        assertFalse(staticConstant.contains("黄铜怀表"))

        // 动态层：因 userDirection 命中「怀表」，不因已废弃 pendingChapterBeats 触发，且绝不重复常驻条目
        val dynamicTriggered = split.dynamicTriggered
        assertNotNull(dynamicTriggered)
        assertTrue(dynamicTriggered!!.contains("动态设定：黄铜怀表是旧时钟塔的钥匙。"))
        assertFalse(dynamicTriggered.contains("不应因已废弃"))
        assertFalse(dynamicTriggered.contains("蓝灯常驻"))
    }

    @Test
    fun disabledOrNoBooks_returnsBothNull() = runBlocking {
        val disabled = service.buildSplitWorldInfo(story.copy(worldInfoEnabled = false), roles, null, null)
        assertNull(disabled.staticConstant)
        assertNull(disabled.dynamicTriggered)

        coEvery { worldBookDao.activeBooksForCharacter("char-1") } returns emptyList()
        val noBooks = service.buildSplitWorldInfo(story, roles, null, null)
        assertNull(noBooks.staticConstant)
        assertNull(noBooks.dynamicTriggered)
    }

    @Test
    fun worldSystemDisabled_usesIgnoringWorldDaoQuery() = runBlocking {
        coEvery { settingsRepository.getAppSettings() } returns AppSettings(worldSystemEnabled = false)
        coEvery { worldBookDao.activeBooksForCharacterIgnoringWorld("char-1") } returns listOf(book)
        coEvery { worldBookDao.entriesForBooks(listOf("book-1")) } returns listOf(
            WorldBookEntryEntity(
                uuid = "e-const",
                bookUuid = "book-1",
                uid = 1,
                constant = true,
                enabled = true,
                content = "关闭期常驻设定",
            ),
        )

        val split = service.buildSplitWorldInfo(story, roles, null, null)
        assertNotNull(split.staticConstant)
        assertTrue(split.staticConstant!!.contains("关闭期常驻设定"))
        coVerify(exactly = 1) { worldBookDao.activeBooksForCharacterIgnoringWorld("char-1") }
        coVerify(exactly = 0) { worldBookDao.activeBooksForCharacter("char-1") }
    }
}
