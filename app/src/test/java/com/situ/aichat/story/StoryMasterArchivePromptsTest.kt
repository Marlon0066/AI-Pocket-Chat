package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-7（故事重构卷一 §7 · E4 / E6 / E7 / E13）：[StoryMasterArchivePrompts] 单源常量、
 * `0.78` 充裕全正文装包、超限首尾 600 字降级、`---CHAPTER_INDEX---` 解析与角色点名防丢测试。
 */
class StoryMasterArchivePromptsTest {

    @Test
    fun systemPrompt_containsSingleSourceConstantsAndFourSections() {
        val sys = StoryMasterArchivePrompts.buildSystemPrompt("悬疑")
        assertTrue(sys.contains("【剧情脉络】"))
        assertTrue(sys.contains(StoryMasterArchivePrompts.SECTION_CHARACTERS))
        assertTrue(sys.contains("【未解伏笔与线索】"))
        assertTrue(sys.contains("【关系与场景台账】"))
        assertTrue(sys.contains(StoryMasterArchivePrompts.FADED_LINE_PREFIX))
        assertTrue(sys.contains("已了结："))
        assertTrue(sys.contains(StoryMasterArchivePrompts.CHAPTER_INDEX_DELIMITER))
    }

    @Test
    fun packPeriodChapters_10x8000Chars_fitsFullTextUnderDefaultBudget() {
        val chapters = (1..10).map { n ->
            StoryChapterEntity(
                id = "c$n",
                storyId = "s1",
                chapterNumber = n,
                title = "章$n",
                content = "正".repeat(8_000),
            )
        }
        // 默认 120K × 0.78 = 93,600
        val packed = StoryMasterArchivePrompts.packPeriodChapters(chapters, fullTextBudgetTokens = 93_600)
        assertFalse("10 章 × 8,000 字在默认 0.78 预算下必须全正文直喂，不得截断", packed.contains("……（中略）……"))
        assertTrue(packed.contains("#### 第1章《章1》"))
        assertTrue(packed.contains("#### 第10章《章10》"))
    }

    @Test
    fun packPeriodChapters_overBudget_keepsLast3FullAndEdgesEarlierChapters() {
        val chapters = (1..6).map { n ->
            val head = "头${n}_" + "甲".repeat(700)
            val mid = "中段标记_${n}_" + "乙".repeat(2_000)
            val tail = "丙".repeat(700) + "_尾$n"
            StoryChapterEntity(id = "c$n", storyId = "s1", chapterNumber = n, title = "章$n", content = head + mid + tail)
        }
        val packed = StoryMasterArchivePrompts.packPeriodChapters(chapters, fullTextBudgetTokens = 5_000)
        // 第 1-3 章走首 600 + 末 600 降级
        assertTrue(packed.contains("……（中略）……"))
        assertFalse(packed.contains("中段标记_1_"))
        assertFalse(packed.contains("中段标记_3_"))
        assertTrue(packed.contains("头1_"))
        assertTrue(packed.contains("_尾1"))
        // 末 3 章（第 4-6 章）100% 完整正文
        assertTrue(packed.contains("中段标记_4_"))
        assertTrue(packed.contains("中段标记_5_"))
        assertTrue(packed.contains("中段标记_6_"))
    }

    @Test
    fun parseArchiveAndIndex_handlesNormalAndMissingDelimiter() {
        val raw = """
            <think>先整理总档再写索引</think>
            【剧情脉络】
            第1-3章渡口风云。

            ${StoryMasterArchivePrompts.CHAPTER_INDEX_DELIMITER}
            第1章：林晚在雨夜渡口捡到停摆怀表。
            - 第2章：沈砚揭示钟表匠十年前失踪真相。
            第3章: 两人潜入旧灯塔发现暗门。
        """.trimIndent()

        val parsed = StoryMasterArchivePrompts.parseArchiveAndIndex(raw)
        assertEquals("【剧情脉络】\n第1-3章渡口风云。", parsed.archiveBody)
        assertEquals(3, parsed.chapterIndexes.size)
        assertEquals("林晚在雨夜渡口捡到停摆怀表。", parsed.chapterIndexes[1])
        assertEquals("沈砚揭示钟表匠十年前失踪真相。", parsed.chapterIndexes[2])
        assertEquals("两人潜入旧灯塔发现暗门。", parsed.chapterIndexes[3])

        // 缺少分隔符：上半部仍完好解析，索引为空而不抛
        val missingDelim = StoryMasterArchivePrompts.parseArchiveAndIndex("【剧情脉络】\n纯总档内容。")
        assertEquals("【剧情脉络】\n纯总档内容。", missingDelim.archiveBody)
        assertTrue(missingDelim.chapterIndexes.isEmpty())
    }

    @Test
    fun extractProtectedNames_recognizesActiveAndFadedNames_failOpen() {
        val archive = """
            【剧情脉络】
            - 假角色｜不在人物段里不应提取
            【人物状态档案】
            - 沈砚｜刑警｜谨慎｜最后出场：第10章
            - 林晚｜修复师｜最后出场：第10章
            - 阿｜单字名跳过｜最后出场：第2章
            已淡出：周明（老船夫·第2章后未出场）、陈医生（法医·第1章后未出场）
            【未解伏笔与线索】
            - 怀表之谜（埋设：第1章｜状态：未回收）
        """.trimIndent()

        val names = StoryMasterArchivePrompts.extractProtectedNames(archive)
        assertEquals(setOf("沈砚", "林晚", "周明", "陈医生"), names)

        val missing = StoryMasterArchivePrompts.missingProtectedNames(
            existingArchive = archive,
            newArchive = "【人物状态档案】\n- 沈砚｜刑警\n- 林晚｜修复师\n已淡出：周明",
        )
        assertEquals(listOf("陈医生"), missing)
    }
}
