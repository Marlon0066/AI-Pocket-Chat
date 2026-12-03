package com.situ.aichat.story

import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.remote.llm.ChatMessageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-2（故事重构卷一 §7 · E1 / E2）：[StoryStaticBaseBuilder]、[StoryTailDirectiveBuilder]、
 * [StoryPromptAssembler] 全部 6 类主创作流场景 + 400 缩窗组装与多模型严格交替不变量测试。
 */
class StoryPromptAssemblerTest {

    private val story = StoryEntity(
        id = "s-1",
        title = "雾港长夜",
        genre = "悬疑",
        writingStyle = "严肃文学",
        narrativePerson = StoryNarrativePerson.SECOND,
        chapterLengthPreference = 3_000,
        worldSetting = "蒸汽与潮雾笼罩的旧港口",
        plotDirection = "追查失踪的钟表匠",
    )

    private val roles = listOf(
        StoryCharacterRoleEntity(id = "r1", storyId = "s-1", roleName = "林晚", roleType = StoryRoleType.PROTAGONIST, isUserRole = true),
        StoryCharacterRoleEntity(id = "r2", storyId = "s-1", roleName = "沈砚", roleType = StoryRoleType.PROTAGONIST, isUserRole = false),
    )

    private fun buildBase(staticWorldInfo: String? = "雾港常驻设定：钟塔每逢整点停摆三秒。") =
        StoryStaticBaseBuilder.build(
            story = story,
            sortedRoles = roles,
            characterData = emptyMap(),
            voiceProfiles = "沈砚：低沉克制，爱停顿。",
            staticWorldInfo = staticWorldInfo,
            globalBannedExpressions = null,
            globalSceneBeats = null,
            globalTasteProfile = null,
        )

    private fun assertStrictAlternation(messages: List<ChatMessageDto>) {
        assertTrue("至少 2 条消息", messages.size >= 2)
        assertEquals("messages[0] 必须为 system", "system", messages[0].role)
        assertEquals("末条消息必须为 user（零 assistant prefill）", "user", messages.last().role)
        for (i in 1 until messages.size) {
            val expectedRole = if (i % 2 == 1) "user" else "assistant"
            assertEquals("第 $i 条消息应严格交替为 $expectedRole", expectedRole, messages[i].role)
        }
    }

    @Test
    fun scene1_firstChapter_hasTwoMessages_andStaticBaseByteIdenticalAcrossChapters() {
        val base1 = buildBase()
        val base10 = buildBase()
        assertEquals("首章与续章 messages[0] 必须逐字节 100% 一致", base1, base10)
        assertTrue(base1.contains("## 世界观常驻设定（背景底色，仅在剧情自然涉及时融入，不要生硬科普）"))
        assertTrue(base1.contains("雾港常驻设定：钟塔每逢整点停摆三秒。"))
        assertTrue(base1.contains(StoryStaticBaseBuilder.PURE_PROSE_OUTPUT_FORMAT))
        assertFalse("底座严禁出现章号", base1.contains("第 1 章"))
        assertFalse("底座严禁出现 METADATA 协议", base1.contains("---METADATA---"))
        assertFalse("底座严禁出现聊天参考", base1.contains("聊天影响"))

        val tail1 = StoryTailDirectiveBuilder.buildFirstChapterTail(
            story = story,
            openingDirection = "在雨夜渡口捡到停摆的怀表",
            dynamicWorldInfo = "动态设定：老渡口东侧灯塔已荒废十年。",
        )
        val msgs = StoryPromptAssembler.assembleCreationMessages(base1, story, emptyList(), tail1)

        assertEquals(2, msgs.size)
        assertStrictAlternation(msgs)
        assertTrue(tail1.contains("## 本章触发的世界书设定（仅在剧情自然涉及时融入，不要生硬科普）"))
        assertTrue(tail1.contains("在雨夜渡口捡到停摆的怀表"))
        assertTrue(tail1.contains("目标字数 2400-3600 字"))
        assertFalse(tail1.contains("读者反馈"))
        assertFalse(tail1.contains("选择分支"))
    }

    @Test
    fun scene2_sameCycleContinuation_replaysSentUserPromptAndStripsLegacyTags() {
        val base = buildBase()
        val ch1 = StoryChapterEntity(
            id = "c1",
            storyId = "s-1",
            chapterNumber = 1,
            title = "雨夜渡口",
            content = "[text:whisper]你听见潮声。[/text]\n---METADATA---\nmood: tense",
            sentUserPrompt = "第一轮原始尾针",
        )
        val tail2 = StoryTailDirectiveBuilder.buildNextChapterTail(
            story = story,
            chapterNumber = 2,
            userDirection = null,
            dynamicWorldInfo = null,
            vectorHits = emptyList(),
        )
        val msgs = StoryPromptAssembler.assembleCreationMessages(base, story, listOf(ch1), tail2)

        assertEquals(4, msgs.size)
        assertStrictAlternation(msgs)
        assertEquals("第一轮原始尾针", msgs[1].content)
        assertEquals("# 雨夜渡口\n\n你听见潮声。", msgs[2].content)
        assertFalse("老章旧方括号标签必须剥净", msgs[2].content!!.contains("[text:"))
        assertFalse("老章旧 METADATA 必须剥净", msgs[2].content!!.contains("---METADATA---"))
        assertTrue(msgs[3].content!!.contains("请自然承接上一章结尾的场景与情绪，继续创作第 2 章。"))
    }

    @Test
    fun scene3_cycleBoundaryChapter11_usesFourMessageArchiveBridgeAndVectorRecall() {
        val base = buildBase()
        val archivedStory = story.copy(
            storyMasterArchive = "【剧情脉络】\n第1-10章查明钟塔旧案。",
            lastArchiveChapter = 10,
        )
        val ch10 = StoryChapterEntity(
            id = "c10",
            storyId = "s-1",
            chapterNumber = 10,
            title = "停摆的钟",
            content = "第十章完整正文结尾。",
            sentUserPrompt = "第十章旧尾针",
        )
        val tail11 = StoryTailDirectiveBuilder.buildNextChapterTail(
            story = archivedStory,
            chapterNumber = 11,
            userDirection = "推开钟塔暗门",
            vectorHits = listOf(StoryChapterRecallHit(2, "旧怀表", "第2章发现怀表内侧刻字", 0.88)),
        )
        val msgs = StoryPromptAssembler.assembleCreationMessages(base, archivedStory, listOf(ch10), tail11)

        assertEquals(4, msgs.size)
        assertStrictAlternation(msgs)
        assertTrue(msgs[1].content!!.contains("## 故事总档（截至第 10 章的已发生事实 · 必须严格保持前后一致）"))
        assertTrue(msgs[1].content!!.contains("第1-10章查明钟塔旧案。"))
        assertTrue(msgs[1].content!!.contains("下面一条消息是第 10 章的完整正文"))
        assertEquals("# 停摆的钟\n\n第十章完整正文结尾。", msgs[2].content)
        assertTrue(msgs[3].content!!.contains("## 相关往事回忆"))
        assertTrue(msgs[3].content!!.contains("- 第2章《旧怀表》：第2章发现怀表内侧刻字"))
        assertTrue(msgs[3].content!!.contains("推开钟塔暗门"))
    }

    @Test
    fun scene4_rewritePrefix_isByteIdenticalToOriginalBeforeTail() {
        val base = buildBase()
        val ch1 = StoryChapterEntity(id = "c1", storyId = "s-1", chapterNumber = 1, title = "起雾", content = "首章正文", sentUserPrompt = "首章尾针")
        val origMsgs = StoryPromptAssembler.assembleCreationMessages(
            base,
            story,
            listOf(ch1),
            StoryTailDirectiveBuilder.buildNextChapterTail(story, 2),
        )
        val rewriteMsgs = StoryPromptAssembler.assembleCreationMessages(
            base,
            story,
            listOf(ch1),
            StoryTailDirectiveBuilder.buildNextChapterTail(story, 2, rewriteInstruction = "增加悬疑压迫感"),
        )
        assertEquals(origMsgs.dropLast(1), rewriteMsgs.dropLast(1))
        assertTrue(rewriteMsgs.last().content!!.contains("## 重写指令"))
        assertTrue(rewriteMsgs.last().content!!.contains("用户的补充要求：「增加悬疑压迫感」"))
        assertStrictAlternation(rewriteMsgs)
    }

    @Test
    fun scene5_singleChapterEnding_uses15xWordCount_andScene6ContinuationAppendsPrompt() {
        val endingStory = story.copy(
            requestedEndingType = StoryEndingType.CUSTOM,
            requestedEndingDetail = "两人一起离开雾港",
        )
        val tail = StoryTailDirectiveBuilder.buildNextChapterTail(endingStory, chapterNumber = 8)
        assertTrue(tail.contains("## 这是最终章（大结局）"))
        assertTrue(tail.contains("结局类型：用户指定方向——「两人一起离开雾港」（尊重该方向并自然收束关键伏笔）。"))
        assertTrue("3000 档结局字数 3600-5400", tail.contains("目标字数 3600-5400 字（常规章 1.5 倍，从容收束不赶工）"))

        val baseMsgs = StoryPromptAssembler.assembleCreationMessages(buildBase(), endingStory, emptyList(), tail)
        val contMsgs = StoryPromptAssembler.assembleContinuationMessages(baseMsgs, "# 终章\n\n雾气渐渐散去，然而钟声")
        assertEquals(4, contMsgs.size)
        assertStrictAlternation(contMsgs)
        assertEquals(StoryTailDirectiveBuilder.HOT_CONTINUATION_USER_PROMPT, contMsgs.last().content)
    }

    @Test
    fun overflowShrink_keepsBaseArchiveAndAtLeastLatestChapterWithStrictAlternation() {
        val archivedStory = story.copy(
            storyMasterArchive = "【剧情脉络】\n前十章事实。",
            lastArchiveChapter = 10,
        )
        val chapters = (10..15).map { n ->
            StoryChapterEntity(
                id = "c$n",
                storyId = "s-1",
                chapterNumber = n,
                title = "第${n}章",
                content = "字".repeat(4_000),
                sentUserPrompt = "尾针$n",
            )
        }
        val base = buildBase()
        val tail = StoryTailDirectiveBuilder.buildNextChapterTail(archivedStory, 16)
        val shrunk = StoryPromptAssembler.assembleShrunkForOverflow(
            staticBase = base,
            story = archivedStory,
            hotWindowChapters = chapters,
            tailUserPrompt = tail,
            targetBudgetTokens = 10_000,
        )
        assertStrictAlternation(shrunk)
        assertTrue("缩窗后必须保留最新第 15 章全文", shrunk.any { it.role == "assistant" && it.content!!.contains("# 第15章") })
        assertTrue("缩窗后必须比原 6 章更短", shrunk.size < 14)
        assertTrue("缩窗后仍保留总档桥", shrunk[1].content!!.contains("【剧情脉络】"))
        assertTrue("缩窗桥锚点应与 shrunk[2] 第 14 章一致", shrunk[2].content!!.contains("# 第14章"))
        assertTrue("缩窗桥必须准确标注实际锚点第 14 章", shrunk[1].content!!.contains("下面一条消息是第 14 章的完整正文"))
        assertFalse("缩窗桥绝不能把第 14 章误标为第 10 章", shrunk[1].content!!.contains("下面一条消息是第 10 章的完整正文"))
    }
}
