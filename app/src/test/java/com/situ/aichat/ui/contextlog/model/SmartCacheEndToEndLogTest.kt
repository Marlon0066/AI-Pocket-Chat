package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.OurDayEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.ChatRequestDto
import com.situ.aichat.data.remote.llm.ProviderMessageAdapter
import com.situ.aichat.diagnostics.CacheBreakAnalyzer
import com.situ.aichat.diagnostics.CacheBreakKind
import com.situ.aichat.diagnostics.CacheComparison
import com.situ.aichat.diagnostics.LogReplayRequest
import com.situ.aichat.diagnostics.LogRequestShape
import com.situ.aichat.prompt.ANTI_META_SEGMENT_NAME
import com.situ.aichat.prompt.ContextSegment
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.prompt.PromptStrings
import com.situ.aichat.prompt.saver.CacheSaverLayout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * T2-1（卷二 §7 · E10 / E16）：跨写入方真端到端测试——
 * 真 [PromptBuilder.buildMessagesWithSegments] 连续跑两轮 → 真 [LogRequestShape.of] → 真 [CacheBreakAnalyzer.analyze] →
 * 真 [buildContextMap] → 真 [promptOutline] → 真 [sentFromRequest]，验证 P4 断点归因、前移前缀目录零退化、
 * `<time>` 高亮与老日志向后兼容。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class SmartCacheEndToEndLogTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var originalTz: TimeZone
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false; isLenient = true }

    @Before
    fun pinTimeZone() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After
    fun restoreTimeZone() = TimeZone.setDefault(originalTz)

    private val now = LocalDateTime.of(2026, 9, 28, 21, 40).atZone(zone).toInstant()
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 9, 28, h, m).atZone(zone).toInstant().toEpochMilli()

    private val character = CharacterEntity(uuid = "c1", name = "夏晴子", creationDate = 0L)
    private val profile = UserProfileEntity(nickname = "阿远")
    private val turn1History = listOf(
        MessageEntity(messageUUID = "a1", conversationUuid = "conv1", roleRaw = "assistant", content = "在干嘛呀", timestamp = at(21, 30)),
        MessageEntity(messageUUID = "u1", conversationUuid = "conv1", roleRaw = "user", content = "刚到家", timestamp = at(21, 39)),
    )
    private val turn2History = turn1History + listOf(
        MessageEntity(messageUUID = "a2", conversationUuid = "conv1", roleRaw = "assistant", content = "辛苦啦", timestamp = at(21, 39)),
        MessageEntity(messageUUID = "u2", conversationUuid = "conv1", roleRaw = "user", content = "想吃夜宵", timestamp = at(21, 40)),
    )
    private val snippets = listOf("[2026-06-14 22:33] 夏晴子：好想看看")
    private val ourDays = listOf(
        OurDayEntity(
            uuid = "d1",
            characterUuid = "c1",
            dayKey = "2025-09-28",
            factLine = "夏晴子和阿远第一次一起看了海。",
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
        ),
    )

    private fun buildTurn(
        history: List<MessageEntity>,
        withDynamic: Boolean = true,
    ): PromptBuilder.PromptBuildResult = PromptBuilder.buildMessagesWithSegments(
        character = character,
        conversation = null,
        sortedMessages = history,
        userProfile = profile,
        appSettings = AppSettings(cacheSaverEnabled = true, calendarIntegrationEnabled = false),
        strings = PromptStrings(RuntimeEnvironment.getApplication()),
        retrievedMemorySnippets = if (withDynamic) snippets else emptyList(),
        ourDays = if (withDynamic) ourDays else emptyList(),
        now = now,
    )

    @Test
    fun `E10_E16_真两轮端到端_P4断在SAVED_BLOCK_无动态断TAIL_目录零退化_time高亮`() {
        // 1. 有动态内容两轮：第 2 轮断点必须落在第 1 轮 P4 挪位块（SAVED_BLOCK）
        val t1 = buildTurn(turn1History, withDynamic = true)
        val t2 = buildTurn(turn2History, withDynamic = true)
        val s1 = LogRequestShape.of(t1.messages)
        val s2 = LogRequestShape.of(t2.messages)
        val p4IndexT1 = t1.messages.indexOfLast { it.role == "user" } + 1

        val brk = CacheBreakAnalyzer.analyze(s2, t2.segments, s1, t1.segments)
        assertEquals(CacheBreakKind.SAVED_BLOCK, brk.kind)
        assertEquals(p4IndexT1, brk.messageIndex)

        // 2. 上下文地图精准定位第 2 轮 P4 挪位块，红框紧挨挪位块前，且与 TAIL 不重计 token
        val map = buildContextMap(s2, t2.segments, CacheComparison(brk, at(21, 39), t1.segments), segmentsPurged = false)
        val savedBlock = map.items.filterIsInstance<LogMapBlock>().single { it.savedBlock }
        assertEquals(listOf(CacheSaverLayout.SEGMENT_NAME), savedBlock.names)
        assertTrue("红框在 P4 挪位块之前", map.items[map.items.indexOf(savedBlock) - 1] is LogMapCut)
        val historyItem = map.items.filterIsInstance<LogMapHistory>().single()
        assertTrue("P4 挪位块落在历史之后", map.items.indexOf(savedBlock) > map.items.indexOf(historyItem))

        // 3. 系统提示词目录切分零退化，且切出前移的 4 条静态规则 + 完整反元守卫
        val outline = promptOutline(t2.messages.first().content.orEmpty(), t2.segments, t1.segments)
        assertNotNull("promptOutline 不应退化为 null", outline)
        val sections = outline!!.sections
        assertTrue("前缀目录零未分段空隙：${sections.map { it.title }}", sections.none { it.title == null })
        assertTrue("前缀目录含反元守卫节", sections.any { it.title == ANTI_META_SEGMENT_NAME })
        assertEquals(ANTI_META_SEGMENT_NAME, sections.last().title)
        val prefixNames = t2.segments.filter { it.position == ContextSegment.POSITION_PREFIX }.map { it.name }
        assertEquals("目录节标题与前置分段一一对应", prefixNames, sections.map { it.title })

        // 4. 阅读器（原样 + 改写双模式）高亮 user 消息尾标 <time> 为 TIME_MARKER
        val storedAsIs = LogReplayRequest.encodeForStore(json, ChatRequestDto(model = "m", messages = t2.messages, stream = true))
        val sentAsIs = sentFromRequest(json, storedAsIs, asIs = true)!!
        val lastUserAsIs = sentAsIs.messages.last { it.role == LogSentRole.USER }
        assertTrue(
            "原样模式应标出 <time> 为 TIME_MARKER：${lastUserAsIs.pieces}",
            lastUserAsIs.pieces.any { it is LogSentPiece.Added && it.kind == LogAddedKind.TIME_MARKER && it.text == "<time>2026-09-28 周一 21:40 晚上</time>" },
        )

        val adapted = ProviderMessageAdapter.adapt(t2.messages)
        val storedAdapted = LogReplayRequest.encodeForStore(json, ChatRequestDto(model = "m", messages = adapted.messages, stream = true))
        val sentAdapted = sentFromRequest(json, storedAdapted, asIs = false)!!
        val lastUserAdapted = sentAdapted.messages.last { it.role == LogSentRole.USER }
        assertTrue(
            "改写模式应标出 <time> 为 TIME_MARKER：${lastUserAdapted.pieces}",
            lastUserAdapted.pieces.any { it is LogSentPiece.Added && it.kind == LogAddedKind.TIME_MARKER && it.text == "<time>2026-09-28 周一 21:40 晚上</time>" },
        )

        // 5. 无动态块两轮：第 2 轮断点落 TAIL
        val noDyn1 = buildTurn(turn1History, withDynamic = false)
        val noDyn2 = buildTurn(turn2History, withDynamic = false)
        val noDynBrk = CacheBreakAnalyzer.analyze(
            LogRequestShape.of(noDyn2.messages),
            noDyn2.segments,
            LogRequestShape.of(noDyn1.messages),
            noDyn1.segments,
        )
        assertEquals(CacheBreakKind.TAIL, noDynBrk.kind)
    }

    @Test
    fun `E16_老日志旧分段名与P0下标向后兼容`() {
        val blockText = "## 与当前话题相关的历史对话片段\n6月14日，你说过：「好想看看」"
        val legacyMsgs1 = listOf(
            ChatMessageDto(role = "system", content = "你是夏晴子。"),
            ChatMessageDto(role = "assistant", content = "在干嘛"),
            ChatMessageDto(role = "system", content = blockText),
            ChatMessageDto(role = "user", content = "刚到家"),
            ChatMessageDto(role = "system", content = "<time_context>"),
        )
        val legacyMsgs2 = listOf(
            ChatMessageDto(role = "system", content = "你是夏晴子。"),
            ChatMessageDto(role = "assistant", content = "在干嘛"),
            ChatMessageDto(role = "user", content = "刚到家"),
            ChatMessageDto(role = "assistant", content = "辛苦啦"),
            ChatMessageDto(role = "system", content = "$blockText\n新增"),
            ChatMessageDto(role = "user", content = "想吃夜宵"),
            ChatMessageDto(role = "system", content = "<time_context>"),
        )
        val shape1 = LogRequestShape.of(legacyMsgs1)
        val shape2 = LogRequestShape.of(legacyMsgs2)
        val segs1 = listOf(
            ContextSegment("人设", "characterIdentity", 6, 3, ContextSegment.POSITION_PREFIX, ContextSegment.fingerprintOf("你是夏晴子。")),
            ContextSegment("每轮会变的内容（省钱模式）", null, blockText.length, 20, ContextSegment.POSITION_HISTORY, shape1.fingerprints[2]),
        )
        val segs2 = listOf(
            ContextSegment("人设", "characterIdentity", 6, 3, ContextSegment.POSITION_PREFIX, ContextSegment.fingerprintOf("你是夏晴子。")),
            ContextSegment("每轮会变的内容（省钱模式）", null, blockText.length + 3, 22, ContextSegment.POSITION_HISTORY, shape2.fingerprints[4]),
        )
        val brk = CacheBreakAnalyzer.analyze(shape2, segs2, shape1, segs1)
        assertEquals(CacheBreakKind.SAVED_BLOCK, brk.kind)
        assertEquals(2, brk.messageIndex)

        val map = buildContextMap(shape2, segs2, CacheComparison(brk, at(21, 39), segs1), segmentsPurged = false)
        val saved = map.items.filterIsInstance<LogMapBlock>().single { it.savedBlock }
        assertEquals(listOf("每轮会变的内容（省钱模式）"), saved.names)
        assertTrue(map.items[map.items.indexOf(saved) - 1] is LogMapCut)
    }

    @Test
    fun `E5_带动态前缀模块时静态规则前移且目录零空隙_朋友圈变字不破坏静态前缀_日程变字整条前缀不变`() {
        val schedule = CharacterDailyScheduleEntity(
            uuid = "sch1",
            characterUuid = "c1",
            date = at(0, 0),
            generatedAt = at(8, 0),
        )
        fun runWith(activity: String, momentText: String) = PromptBuilder.buildMessagesWithSegments(
            character = character,
            conversation = null,
            sortedMessages = turn1History,
            userProfile = profile,
            appSettings = AppSettings(cacheSaverEnabled = true, calendarIntegrationEnabled = false),
            strings = PromptStrings(RuntimeEnvironment.getApplication()),
            todaySchedule = schedule,
            todayScheduleEvents = listOf(
                ScheduleEventEntity("ev1", "sch1", at(9, 0), at(10, 0), "上午", "公园", activity),
            ),
            momentChatContext = MomentChatContext(characterPostsSummary = momentText, userPostsSummary = ""),
            now = now,
        )

        // 1. 朋友圈（动态前缀模块）变字：排在反元守卫之后，前面静态规则前缀逐字节命中缓存
        val m1 = runWith("上午散步", "- 9月27日 发了晚霞照片")
        val m2 = runWith("上午散步", "- 9月28日 发了拿铁照片")
        val sys1 = m1.messages.first().content.orEmpty()
        val sys2 = m2.messages.first().content.orEmpty()
        val outline = promptOutline(sys2, m2.segments, m1.segments)
        assertNotNull("带动态模块时 promptOutline 不应退化", outline)
        val sections = outline!!.sections
        assertTrue("零未分段空隙：${sections.map { it.title }}", sections.none { it.title == null })
        val antiIdx = sections.indexOfFirst { it.title == ANTI_META_SEGMENT_NAME }
        val momentsIdx = sections.indexOfFirst { it.title == "朋友圈上下文" }
        assertTrue("反元守卫必须在朋友圈上下文之前：${sections.map { it.title }}", antiIdx in 0 until momentsIdx)
        val antiSection = sections[antiIdx]
        assertEquals(
            "动态模块变字时前面的静态规则前缀必须逐字节命中缓存",
            sys1.substring(0, antiSection.end),
            sys2.substring(0, antiSection.end),
        )

        // 2. 日程活动变字：日程已迁入 P4，messages[0] 整条逐字节完全一致
        val s1 = runWith("上午散步", "- 9月27日 发了晚霞照片")
        val s2 = runWith("上午喝咖啡", "- 9月27日 发了晚霞照片")
        assertEquals("日程活动变字时 messages[0] 整条逐字节完全一致", s1.messages.first().content, s2.messages.first().content)
    }
}
