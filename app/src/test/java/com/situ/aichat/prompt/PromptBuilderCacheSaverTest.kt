package com.situ.aichat.prompt

import androidx.room.Room
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.OpenLoopEntity
import com.situ.aichat.data.local.entity.OpenLoopType
import com.situ.aichat.data.local.entity.OurDayEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.data.repository.MessageRepository
import kotlinx.coroutines.runBlocking
import com.situ.aichat.tts.TtsProviderType
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.prompt.saver.CacheSaverLayout
import com.situ.aichat.tts.provider.MiniMaxVoiceTagsCapability
import com.situ.aichat.worldbook.WorldInfoActivationResult
import com.situ.aichat.worldbook.WorldInfoDiagnostics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * T1-6（卷二 §3.3 · E9–E11）：真 [PromptBuilder.buildMessages] 里的智能缓存优化——
 * P4 挪位（全部历史与最新 user 之后）、5 类动态内容收全、常驻世界书留前缀、
 * 4 条静态规则 + MiniMax 教学 + 完整反元守卫前移进前缀与分段、末尾精简提醒、关开关回滚旧布局、今日日程保留状态标签。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class PromptBuilderCacheSaverTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var originalTz: TimeZone

    @Before
    fun pinTimeZone() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After
    fun restoreTimeZone() = TimeZone.setDefault(originalTz)

    private val now: Instant = LocalDateTime.of(2026, 9, 28, 21, 40).atZone(zone).toInstant()
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 9, 28, h, m).atZone(zone).toInstant().toEpochMilli()

    private val character = CharacterEntity(uuid = "c1", name = "夏晴子", creationDate = 0L)
    private val profile = UserProfileEntity(nickname = "阿远")

    private val snippets = listOf(
        "[2026-06-14 22:33] 夏晴子：好想看看",
        "[2026-06-14 22:31] 阿远：小时候…",
        "[2026-06-20 20:00 · 线下见面] 夏晴子：到了吗",
        "[2025-12-01 09:15] 阿远：下雪了\n好冷",
    )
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
    private val worldContextText = "【世界近况】今天和林雾在书店聊到很晚。"
    private val sampleOpenLoops = listOf(
        OpenLoopEntity(
            uuid = "ol1",
            conversationUuid = "conv1",
            characterUuid = "c1",
            content = "阿远今晚要答辩",
            typeRaw = OpenLoopType.USER_EVENT,
            dueAt = now.toEpochMilli() - 3600_000L,
            createdAt = now.toEpochMilli() - 6 * 3600_000L,
        ),
    )
    private val moments = MomentChatContext(characterPostsSummary = "- 9月27日 20:10 发了晚霞照片", userPostsSummary = "")
    private val worldInfoLegacy = WorldInfoActivationResult(
        before = "【世界书前】雾港是座海边小城。",
        after = "【世界书后】这里常年起雾。",
        suffix = "",
        atDepth = emptyList(),
        newTimedStates = emptyList(),
        expiredTimedStates = emptyList(),
        diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
    )
    private val worldInfoSplit = WorldInfoActivationResult(
        before = "【常驻前】雾港是座海边小城。\n\n【触发前】港口灯塔今晚停电。",
        after = "【常驻后】夏晴子住在二楼阳台边。\n\n【触发后】码头刚停靠了一艘渔船。",
        suffix = "",
        atDepth = emptyList(),
        newTimedStates = emptyList(),
        expiredTimedStates = emptyList(),
        diagnostics = WorldInfoDiagnostics(emptyList(), emptyList(), emptyList(), 0, 0),
        constantBefore = "【常驻前】雾港是座海边小城。",
        constantAfter = "【常驻后】夏晴子住在二楼阳台边。",
        dynamicBefore = "【触发前】港口灯塔今晚停电。",
        dynamicAfter = "【触发后】码头刚停靠了一艘渔船。",
    )

    // MARK: - 手算期望（锁定文本重新打字）

    private val memSection = "## 与当前话题相关的历史对话片段\n" +
        "以下是从历史对话中检索到的、与当前话题最相关的对话片段：\n" +
        "6月14日，你说过：「好想看看」\n" +
        "6月14日，阿远说过：「小时候…」\n" +
        "[2026-06-20 20:00 · 线下见面] 夏晴子：到了吗\n" +
        "2025年12月1日，阿远说过：「下雪了\n好冷」"
    private val ourDaysBlock = "[我们的日子 · 按日期翻到的记录]\n" +
        "这是夏晴子和阿远当天的记录。同一天若与记忆里的概括有出入，以这里为准。\n" +
        "一年前的今天：[2025-09-28 周日] 夏晴子和阿远第一次一起看了海。"
    private val wiBefore = "【世界书前】雾港是座海边小城。"
    private val wiAfter = "【世界书后】这里常年起雾。"
    private val compactTailExpected =
        "【回复提醒】只说夏晴子此刻直接发给阿远的口语消息（可空行分条），绝不写括号动作/旁白，绝不外显思考过程或草稿。"

    private fun history(offline: Boolean = false) = listOf(
        MessageEntity(
            messageUUID = "a1",
            conversationUuid = "conv1",
            roleRaw = "assistant",
            content = "在干嘛呀",
            timestamp = at(21, 30),
            isOfflineMode = offline,
            offlineSessionId = if (offline) "os1" else null,
        ),
        MessageEntity(
            messageUUID = "u1",
            conversationUuid = "conv1",
            roleRaw = "user",
            content = "刚到家",
            timestamp = at(21, 39),
            isOfflineMode = offline,
            offlineSessionId = if (offline) "os1" else null,
        ),
    )

    private fun settings(saver: Boolean, edit: ((PromptModule) -> PromptModule)? = null): AppSettings {
        val base = AppSettings(cacheSaverEnabled = saver)
        if (edit == null) return base
        return base.copy(promptModulesJSON = PromptModuleService.encodeModules(PromptModuleService.defaultModules().map(edit)))
    }

    private fun build(
        appSettings: AppSettings,
        snippets: List<String> = this.snippets,
        ourDays: List<OurDayEntity> = this.ourDays,
        worldInfo: WorldInfoActivationResult? = null,
        worldContext: String? = null,
        openLoops: List<OpenLoopEntity> = emptyList(),
        todaySchedule: CharacterDailyScheduleEntity? = null,
        todayScheduleEvents: List<ScheduleEventEntity> = emptyList(),
        miniMaxVoiceTagsCapability: MiniMaxVoiceTagsCapability? = null,
        scene: PromptScene = PromptScene.ONLINE_CHAT,
        conversation: ConversationEntity? = null,
        offline: Boolean = false,
    ): PromptBuilder.PromptBuildResult {
        val segments = mutableListOf<ContextSegment>()
        val messages = PromptBuilder.buildMessages(
            character = character,
            conversation = conversation,
            sortedMessages = history(offline),
            userProfile = profile,
            appSettings = appSettings,
            strings = PromptStrings(RuntimeEnvironment.getApplication()),
            todaySchedule = todaySchedule,
            todayScheduleEvents = todayScheduleEvents,
            momentChatContext = moments,
            retrievedMemorySnippets = snippets,
            worldContext = worldContext,
            openLoops = openLoops,
            ourDays = ourDays,
            worldInfo = worldInfo,
            miniMaxVoiceTagsCapability = miniMaxVoiceTagsCapability,
            scene = scene,
            now = now,
            segmentSink = segments,
        )
        return PromptBuilder.PromptBuildResult(messages = messages, segments = segments)
    }

    private fun List<ChatMessageDto>.lastUserIndex(): Int = indexOfLast { it.role == "user" }
    private fun List<ChatMessageDto>.movedBlock(): ChatMessageDto = this[lastUserIndex() + 1]
    private fun List<ChatMessageDto>.all(): String = joinToString("\n\n") { it.content.orEmpty() }

    // MARK: - E11 关着回滚旧布局 + 默认开启

    @Test
    fun `E11_默认开启_关着回滚旧布局_动态留前缀_规则与完整反元留后置`() {
        assertTrue("卷二默认开启智能缓存优化", AppSettings().cacheSaverEnabled)

        val off = build(
            settings(saver = false),
            worldInfo = worldInfoSplit,
            worldContext = worldContextText,
            openLoops = sampleOpenLoops,
        )
        val sys = off.messages.first().content.orEmpty()
        assertEquals("system", off.messages.first().role)
        assertTrue(sys.contains("## 与当前话题相关的历史对话片段\n以下是从历史对话中检索到的、与当前话题最相关的对话片段：\n[2026-06-14 22:33] 夏晴子：好想看看"))
        assertTrue(sys.contains(worldContextText))
        assertTrue(sys.contains("阿远今晚要答辩"))
        assertTrue(sys.contains("[我们的日子 · 按日期翻到的记录]"))
        assertTrue(sys.contains("【常驻前】") && sys.contains("【触发前】"))
        assertTrue(sys.contains("【常驻后】") && sys.contains("【触发后】"))
        assertTrue(sys.contains("当前时刻：2026-09-28 21:40。以下是你和阿远最近 7 天在朋友圈的互动记录，"))
        assertFalse("关着不前移规则卡", sys.contains("【回复风格】"))
        assertFalse("关着不前移完整反元守卫", sys.contains("绝对禁令"))
        assertFalse(off.messages.all().contains("说过：「"))
        assertFalse(off.messages.all().contains("【回复提醒】"))
        assertFalse(off.segments.any { CacheSaverLayout.isSavedBlockSegmentName(it.name) })
        // 后置区应保留规则卡和完整反元守卫
        val afterUser = off.messages.drop(off.messages.lastUserIndex() + 1).all()
        assertTrue(afterUser.contains("【回复风格】"))
        assertTrue(afterUser.contains("绝对禁令"))
    }

    // MARK: - E9 P4 挪位 + 5 类动态收全 + 常驻世界书留前缀

    @Test
    fun `E9_开着_P4落在最新用户之后_5类动态收全_常驻世界书留前缀`() {
        val result = build(
            settings(saver = true),
            worldInfo = worldInfoSplit,
            worldContext = worldContextText,
            openLoops = sampleOpenLoops,
        )
        val msgs = result.messages
        val lastUserIdx = msgs.lastUserIndex()
        assertEquals("刚到家\n<time>2026-09-28 周一 21:39 晚上</time>", msgs[lastUserIdx].content)
        assertEquals("上一条 assistant 紧挨最新 user（P4 不再插在 user 前）", "在干嘛呀", msgs[lastUserIdx - 1].content)

        val moved = msgs.movedBlock()
        assertEquals("system", moved.role)
        val movedText = moved.content.orEmpty()
        assertTrue("触发前世界书进 P4", movedText.contains("【触发前】港口灯塔今晚停电。"))
        assertTrue("触发后世界书进 P4", movedText.contains("【触发后】码头刚停靠了一艘渔船。"))
        assertTrue("叙述化召回进 P4", movedText.contains(memSection))
        assertTrue("worldContext 进 P4", movedText.contains(worldContextText))
        assertTrue("openLoops 进 P4", movedText.contains("阿远今晚要答辩"))
        assertTrue("ourDays 进 P4", movedText.contains(ourDaysBlock))
        assertFalse("常驻前不进 P4", movedText.contains("【常驻前】"))
        assertFalse("常驻后不进 P4", movedText.contains("【常驻后】"))

        // 保持相对出现顺序：触发前 → 触发后 → 召回 → 世界近况 → 惦记 → 我们的日子
        val order = listOf("【触发前】", "【触发后】", "## 与当前话题相关的历史对话片段", worldContextText, "阿远今晚要答辩", "[我们的日子").map { movedText.indexOf(it) }
        assertTrue("5 类动态顺序保持原出现序：$order", order.all { it >= 0 } && order == order.sorted())

        val sys = msgs.first().content.orEmpty()
        assertTrue("常驻前留前缀", sys.contains("【常驻前】雾港是座海边小城。"))
        assertTrue("常驻后留前缀", sys.contains("【常驻后】夏晴子住在二楼阳台边。"))
        assertFalse("触发前不在前缀", sys.contains("【触发前】"))
        assertFalse("触发后不在前缀", sys.contains("【触发后】"))
        assertFalse("召回不在前缀", sys.contains("## 与当前话题相关的历史对话片段"))
        assertFalse("worldContext 不在前缀", sys.contains(worldContextText))
        assertFalse("openLoops 不在前缀", sys.contains("阿远今晚要答辩"))
        assertFalse("ourDays 不在前缀", sys.contains("[我们的日子"))
        assertTrue(sys.contains("当前日期：2026-09-28。以下是你和阿远最近 7 天在朋友圈的互动记录，"))
        assertFalse(msgs.all().contains("当前时刻：2026-09-28 21:40。"))
        assertFalse("原始方括号片段不再出现", msgs.all().contains("[2026-06-14 22:33] 夏晴子："))
    }

    // MARK: - E10 静态规则 + MiniMax + 完整反元守卫前移进前缀、末尾精简 2 行提醒 + 今日日程保留状态标签

    @Test
    fun `E10_开着_静态规则与反元守卫前移进前缀与分段_末尾仅精简提醒_今日日程保留状态标签`() {
        val sched = CharacterDailyScheduleEntity(
            uuid = "s1",
            characterUuid = "c1",
            date = at(0, 0),
            generatedAt = at(8, 0),
        )
        val events = listOf(
            ScheduleEventEntity("e1", "s1", at(9, 0), at(10, 0), "上午", "厨房", "煮早餐"),
            ScheduleEventEntity("e2", "s1", at(21, 0), at(22, 0), "晚上", "书桌", "看电影"),
            ScheduleEventEntity("e3", "s1", at(22, 30), at(23, 30), "睡前", "卧室", "写日记"),
        )
        val miniMaxCap = MiniMaxVoiceTagsCapability(
            providerType = TtsProviderType.MINIMAX,
            modelName = "speech-2.8-hd",
            characterHasRemoteVoice = true,
            userToggleEnabled = true,
            isVoiceMode = true,
            isOfflineMode = false,
        )
        val result = build(
            settings(saver = true),
            todaySchedule = sched,
            todayScheduleEvents = events,
            miniMaxVoiceTagsCapability = miniMaxCap,
        )
        val sys = result.messages.first().content.orEmpty()
        assertTrue("回复风格前移进前缀", sys.contains("【回复风格】"))
        assertTrue("聊天格式前移进前缀", sys.contains("【聊天格式】"))
        assertTrue("防重复前移进前缀", sys.contains("【防重复与质量】"))
        assertTrue("通用指令前移进前缀", sys.contains("App 语言"))
        assertTrue("完整反元守卫前移进前缀", sys.contains("绝对禁令"))
        assertTrue("MiniMax 语气标签教学前移进前缀", result.segments.any { it.name == "语气标签教学" && it.position == ContextSegment.POSITION_PREFIX })
        assertTrue("完整反元守卫记入前缀分段", result.segments.any { it.name == ANTI_META_SEGMENT_NAME && it.position == ContextSegment.POSITION_PREFIX })
        val prefixTypes = result.segments.filter { it.position == ContextSegment.POSITION_PREFIX }.mapNotNull { it.systemModuleType }.toSet()
        assertTrue(prefixTypes.containsAll(listOf("responseStyle", "chatFormat", "qualityControl", "generalInstructions")))

        // 今日日程仍保留三个状态标签
        assertTrue("今日日程保留已发生", sys.contains("[✓已发生]"))
        assertTrue("今日日程保留正在", sys.contains("[▶️正在]"))
        assertTrue("今日日程保留未来", sys.contains("[⏳未来·尚未发生]"))

        // 末尾守卫卡首段为锁定 2 行精简提醒（+ 活跃工具守卫），不含完整反元守卫和规则卡
        val tailAfterMoved = result.messages.drop(result.messages.lastUserIndex() + 2)
        assertEquals("末尾仅剩精简守卫卡 + 现在卡两条", 2, tailAfterMoved.size)
        assertEquals(compactTailExpected, tailAfterMoved[0].content.orEmpty().substringBefore("\n\n"))
        assertTrue(tailAfterMoved[1].content.orEmpty().contains("<time_context>"))
        assertFalse(tailAfterMoved.all().contains("绝对禁令"))
        assertFalse(tailAfterMoved.all().contains("【回复风格】"))
    }

    // MARK: - E3 / E4 兼容旧 WorldInfoActivationResult（未填 constant/dynamic）

    @Test
    fun `E3_开着_旧形态世界书前后锚全进P4开头`() {
        val msgs = build(settings(saver = true), worldInfo = worldInfoLegacy).messages
        assertEquals("$wiBefore\n\n$wiAfter\n\n$memSection\n\n$ourDaysBlock", msgs.movedBlock().content)
        val sys = msgs.first().content.orEmpty()
        assertFalse(sys.contains("【世界书前】"))
        assertFalse(sys.contains("【世界书后】"))
    }

    @Test
    fun `E4_开着_身份模块关闭_前锚最前后锚最后`() {
        val appSettings = settings(saver = true) {
            if (it.systemModuleType == SystemModuleType.CHARACTER_IDENTITY) it.copy(isEnabled = false) else it
        }
        val msgs = build(appSettings, worldInfo = worldInfoLegacy).messages
        assertEquals("$wiBefore\n\n$memSection\n\n$ourDaysBlock\n\n$wiAfter", msgs.movedBlock().content)
        assertFalse(msgs.first().content.orEmpty().contains("【世界书"))
    }

    // MARK: - E5 / E6 用户挪过 / 关掉角色记忆

    @Test
    fun `E5_开着_角色记忆在后置区_召回留原位不改叙述句`() {
        val appSettings = settings(saver = true) {
            if (it.systemModuleType == SystemModuleType.CHARACTER_MEMORY) it.copy(position = PromptModulePosition.SUFFIX) else it
        }
        val msgs = build(appSettings).messages
        assertEquals("只挪了日子", ourDaysBlock, msgs.movedBlock().content)
        val afterMoved = msgs.drop(msgs.lastUserIndex() + 2).all()
        assertTrue(afterMoved.contains("[2026-06-14 22:33] 夏晴子：好想看看"))
        assertFalse(msgs.all().contains("说过：「"))
    }

    @Test
    fun `E6_开着_角色记忆关闭_召回不出现`() {
        val appSettings = settings(saver = true) {
            if (it.systemModuleType == SystemModuleType.CHARACTER_MEMORY) it.copy(isEnabled = false) else it
        }
        val msgs = build(appSettings).messages
        assertEquals(ourDaysBlock, msgs.movedBlock().content)
        assertFalse(msgs.all().contains("好想看看"))
        assertFalse(msgs.all().contains("## 与当前话题相关的历史对话片段"))
    }

    // MARK: - E7 无可挪

    @Test
    fun `E7_开着_无可挪内容_不插P4动态块`() {
        val on = build(settings(saver = true), snippets = emptyList(), ourDays = emptyList())
        assertFalse(on.segments.any { CacheSaverLayout.isSavedBlockSegmentName(it.name) })
        val afterUser = on.messages.drop(on.messages.lastUserIndex() + 1)
        assertEquals("无可挪时最新 user 后直接接精简守卫卡 + 现在卡", 2, afterUser.size)
        assertEquals(compactTailExpected, afterUser[0].content.orEmpty().substringBefore("\n\n"))
        assertTrue(afterUser[1].content.orEmpty().contains("<time_context>"))
        assertTrue(on.messages.all().contains("当前日期：2026-09-28。"))
    }

    // MARK: - 挪位块顺序 = 关着时的出现顺序

    @Test
    fun `R1_我们的日子排到身份前面_P4块顺序跟着关着时的出现顺序`() {
        val ourDaysFirst: (PromptModule) -> PromptModule = {
            if (it.systemModuleType == SystemModuleType.OUR_DAYS) it.copy(sortOrder = -1) else it
        }
        val offSys = build(settings(saver = false, edit = ourDaysFirst), worldInfo = worldInfoLegacy).messages.first().content.orEmpty()
        val offOrder = listOf("[我们的日子", wiBefore, wiAfter, "## 与当前话题相关的历史对话片段").map { offSys.indexOf(it) }
        assertTrue("前提：关着时的出现顺序 = 日子 → 前锚 → 后锚 → 召回", offOrder.all { it >= 0 } && offOrder == offOrder.sorted())

        val on = build(settings(saver = true, edit = ourDaysFirst), worldInfo = worldInfoLegacy).messages
        assertEquals("$ourDaysBlock\n\n$wiBefore\n\n$wiAfter\n\n$memSection", on.movedBlock().content)
    }

    // MARK: - 前置区只剩可挪内容 + 后置区全关

    @Test
    fun `TODO1_开着_前置区只剩可挪内容且后置区全关_不走最小兜底_P4照插`() {
        val onlyMemory: (PromptModule) -> PromptModule = {
            if (it.systemModuleType == SystemModuleType.CHARACTER_MEMORY) it else it.copy(isEnabled = false)
        }
        val fallbackHead = "You are “夏晴子”"
        val off = build(settings(saver = false, edit = onlyMemory), worldInfo = worldInfoLegacy).messages
        assertFalse("关着：前置区有召回 + 世界书，本就不走兜底", off.all().contains(fallbackHead))
        assertTrue(off.first().content.orEmpty().contains("[2026-06-14 22:33] 夏晴子：好想看看"))

        val on = build(settings(saver = true, edit = onlyMemory), worldInfo = worldInfoLegacy).messages
        assertFalse("开着：内容只是挪走了，不能因此掉进最小兜底", on.all().contains(fallbackHead))
        assertEquals("身份模块缺席：前锚最前、后锚最后（同 E4）", "$wiBefore\n\n$memSection\n\n$wiAfter", on.movedBlock().content)
        assertTrue("系统提示词非空（含前移的完整反元守卫）", on.first().content.orEmpty().contains("绝对禁令"))
    }

    // MARK: - E14 分段

    @Test
    fun `E14_分段表_前置含前移规则与防线_对话历史_P4新分段名_后置`() {
        val on = build(settings(saver = true))
        val block = memSection + "\n\n" + ourDaysBlock
        val names = on.segments.map { it.name }
        val historyAt = names.indexOf("对话历史")
        assertTrue(historyAt > 0)
        val saved = on.segments[historyAt + 1]
        assertEquals(
            ContextSegment(
                "每轮会变的内容（智能缓存）",
                null,
                block.length,
                TokenEstimator.estimate(block),
                "history",
                fingerprint = ContextSegment.fingerprintOf("system\u0000" + block + "\u0000\u0000\u0000"),
            ),
            saved,
        )
        assertTrue(on.segments.take(historyAt).all { it.position == "prefix" })
        val antiMetaAt = names.indexOf(ANTI_META_SEGMENT_NAME)
        val momentsAt = names.indexOf("朋友圈上下文")
        assertTrue("反元守卫应在前置区且在朋友圈动态模块之前：$names", antiMetaAt in 0 until momentsAt && momentsAt < historyAt)
        assertTrue(on.segments.drop(historyAt + 2).isNotEmpty())
        assertTrue(on.segments.drop(historyAt + 2).all { it.position == "suffix" })

        val off = build(settings(saver = false))
        assertFalse(off.segments.any { CacheSaverLayout.isSavedBlockSegmentName(it.name) })
        assertEquals(1, off.segments.count { it.position == "history" })
    }

    @Test
    fun `E5_热聊前移规则卡与反元守卫排在日程与朋友圈动态前缀模块之前`() {
        val schedule = CharacterDailyScheduleEntity(
            uuid = "sch1",
            characterUuid = "c1",
            date = at(0, 0),
            generatedAt = at(8, 0),
        )
        val events = listOf(
            ScheduleEventEntity("ev1", "sch1", at(9, 0), at(11, 0), "上午", "美术馆", "看水彩展"),
        )
        val miniMaxCap = MiniMaxVoiceTagsCapability(
            providerType = TtsProviderType.MINIMAX,
            modelName = "speech-2.8-hd",
            characterHasRemoteVoice = true,
            userToggleEnabled = true,
            isVoiceMode = true,
            isOfflineMode = false,
        )
        val result = build(
            appSettings = settings(saver = true),
            todaySchedule = schedule,
            todayScheduleEvents = events,
            miniMaxVoiceTagsCapability = miniMaxCap,
        )
        val prefixNames = result.segments.filter { it.position == ContextSegment.POSITION_PREFIX }.map { it.name }
        val antiMetaIdx = prefixNames.indexOf(ANTI_META_SEGMENT_NAME)
        val miniMaxIdx = prefixNames.indexOf("语气标签教学")
        val scheduleIdx = prefixNames.indexOf("角色日程")
        val momentsIdx = prefixNames.indexOf("朋友圈上下文")
        assertTrue("应包含语气标签教学、反元守卫、角色日程与朋友圈：$prefixNames", miniMaxIdx >= 0 && antiMetaIdx > miniMaxIdx)
        assertTrue("动态模块应排在反元守卫之后：$prefixNames", scheduleIdx > antiMetaIdx && momentsIdx > antiMetaIdx)

        // 同步核对 system 文本真实物理序（prefixParts 与 segmentSink 同序）
        val sys = result.messages.first().content.orEmpty()
        val antiMetaPos = sys.indexOf("绝对禁令")
        val schedulePos = sys.indexOf("看水彩展")
        val momentsPos = sys.indexOf("晚霞照片")
        assertTrue("system 正文内反元守卫必须位于日程与朋友圈之前", antiMetaPos in 0 until schedulePos && antiMetaPos < momentsPos)
    }

    // MARK: - E16 语音通话 / 线下见面

    @Test
    fun `E16_语音通话_同样P4挪位`() {
        val msgs = build(settings(saver = true), scene = PromptScene.VOICE_CALL).messages
        assertEquals(memSection + "\n\n" + ourDaysBlock, msgs.movedBlock().content)
        assertFalse(msgs.first().content.orEmpty().contains("## 与当前话题相关的历史对话片段"))
    }

    @Test
    fun `E7_E16_线下见面_P4挪位但不前移规则卡与完整反元守卫`() {
        val conv = ConversationEntity(
            uuid = "conv1",
            title = "t",
            characterUuid = "c1",
            creationDate = 0L,
            isInOfflineMode = true,
            currentOfflineSessionId = "os1",
        )
        val result = build(settings(saver = true), scene = PromptScene.OFFLINE_MEETING, conversation = conv, offline = true)
        val msgs = result.messages
        assertEquals(memSection, msgs.movedBlock().content)
        val sys = msgs.first().content.orEmpty()
        assertFalse(sys.contains("## 与当前话题相关的历史对话片段"))
        assertFalse("线下不前移完整反元守卫", sys.contains("绝对禁令"))
        assertFalse("线下不启用我们的日子", msgs.all().contains("[我们的日子"))
        assertFalse("线下不出现精简提醒", msgs.all().contains("【回复提醒】"))
        assertTrue("线下后置保留完整反元守卫", msgs.drop(msgs.lastUserIndex() + 2).all().contains("绝对禁令"))
    }

    @Test
    fun `R1_Room真库长会话超500条_轻投影单调总轮数与在线过滤口径1比1一致`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.characterDao().upsert(character)
            db.conversationDao().upsert(
                ConversationEntity(uuid = "conv-long", title = "长聊", characterUuid = character.uuid, creationDate = 0L),
            )
            val all = mutableListOf<MessageEntity>()
            var ts = 1_000L
            // 130 轮多气泡在线聊天 = 650 条消息（突破 500 上限）
            for (r in 1..130) {
                all += MessageEntity(messageUUID = "u$r", conversationUuid = "conv-long", roleRaw = "user", content = "问$r", timestamp = ts++)
                for (b in 1..4) {
                    all += MessageEntity(messageUUID = "a${r}_$b", conversationUuid = "conv-long", roleRaw = "assistant", content = "答${r}_$b", timestamp = ts++)
                }
            }
            // 混入一段线下见面消息（应被在线 SQL 滤除）+ 1 条离场标记（应保留并算 1 特殊块轮）
            all += MessageEntity(messageUUID = "off1", conversationUuid = "conv-long", roleRaw = "user", content = "见面中", timestamp = ts++, isOfflineMode = true, offlineSessionId = "s1")
            all += MessageEntity(messageUUID = "off2", conversationUuid = "conv-long", roleRaw = "assistant", content = "嗯", timestamp = ts++, isOfflineMode = true, offlineSessionId = "s1")
            all += MessageEntity(messageUUID = "offEnd", conversationUuid = "conv-long", roleRaw = "system", content = "{}", timestamp = ts++, isOfflineMode = true, offlineSessionId = "s1", messageKindRaw = MessageKind.OFFLINE_MARKER_END.raw)
            // 混入一段通话（算 1 特殊块轮）+ 最新 user
            all += MessageEntity(messageUUID = "call1", conversationUuid = "conv-long", roleRaw = "user", content = "喂", timestamp = ts++, isPartOfVoiceCall = true)
            all += MessageEntity(messageUUID = "call2", conversationUuid = "conv-long", roleRaw = "assistant", content = "听得见", timestamp = ts++, isPartOfVoiceCall = true)
            all += MessageEntity(messageUUID = "u131", conversationUuid = "conv-long", roleRaw = "user", content = "刚挂电话", timestamp = ts)
            all.forEach { db.messageDao().upsert(it) }

            val repo = MessageRepository(db.messageDao())
            val slice500 = repo.recentChronological("conv-long", 500)
            assertEquals(500, slice500.size)

            val expectedOnline = all.filter { !it.isOfflineMode || it.kind() == MessageKind.OFFLINE_MARKER_END }
            val expectedTotalRounds = countChatRounds(expectedOnline)
            val dbTotalRounds = repo.totalOnlineChatRounds("conv-long")
            assertEquals("真 Room 轻投影总轮数必须与全量在线过滤完全一致", expectedTotalRounds, dbTotalRounds)
            assertTrue("真库总轮数应严格大于 500 条截断后的局部轮数", dbTotalRounds > countChatRounds(slice500.filter { !it.isOfflineMode || it.kind() == MessageKind.OFFLINE_MARKER_END }))
        } finally {
            db.close()
        }
    }
}
