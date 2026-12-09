package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.OfflineMeetingMemoryEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageContentSentinels
import com.situ.aichat.data.remote.llm.ChatContentPart
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.repository.QuotedMessageRef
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
 * T1-1 / T1-2 / T1-4（卷二 §3.2 / §5 E1-E5, E7, E18 / §7）：
 * 历史消息绝对 `<time>` 尾标装配端到端测试。
 * 验证：
 * - 历史中段零 `【时间 · 】` system 分割线；
 * - user <5min 合并挂末条 `<time>`、≥5min（含恰 300_000ms vs 299_999ms）拆分各自挂 `<time>`；
 * - assistant <30min 同日合并、≥30min 或跨本地自然日拆分，且任何 assistant 永不含 `<time>`；
 * - 多模态语音 / 图片与宠物消息均在文本末尾挂 `<time>`；
 * - 时钟回拨（后条 < 前条）不崩且正常合并；
 * - 跨午夜（23:59 → 00:01）同一批历史（含普通消息、引用行、见面时间线注记）逐字节完全不变；
 * - 线下见面 / 语音通话 / 忙碌回复（now 门控关）不挂 `<time>`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class PromptBuilderTimeDividerTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var originalTz: TimeZone

    @Before
    fun pinTimeZone() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(originalTz)
    }

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, sec: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, sec).atZone(zone).toInstant().toEpochMilli()

    private fun inst(y: Int, mo: Int, d: Int, h: Int, mi: Int): Instant =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant()

    private fun msg(
        role: String,
        text: String,
        t: Long,
        uuid: String = "m$t-$role",
        isPet: Boolean = false,
        isVoice: Boolean = false,
        imagePath: String? = null,
        isOffline: Boolean = false,
        quotedUuid: String? = null,
        quotedContent: String? = null,
        quotedRole: String? = null,
    ) = MessageEntity(
        messageUUID = uuid,
        conversationUuid = "c1",
        roleRaw = role,
        content = text,
        timestamp = t,
        isPetMessage = isPet,
        isVoiceMessage = isVoice,
        imageRelativePath = imagePath,
        isOfflineMode = isOffline,
        offlineSessionId = if (isOffline) "sess1" else null,
        quotedMessageUUID = quotedUuid,
        quotedContent = quotedContent,
        quotedSenderRole = quotedRole,
    )

    private fun build(
        messages: List<MessageEntity>,
        now: Instant,
        scene: PromptScene = PromptScene.ONLINE_CHAT,
        conversation: ConversationEntity? = null,
        settings: AppSettings = AppSettings(),
        petName: String? = "团子",
        audioInputEnabled: Boolean = false,
        audioAttachments: Map<String, String> = emptyMap(),
        visionEnabled: Boolean = false,
        imageAttachments: Map<String, String> = emptyMap(),
        meetingTimeline: List<OfflineMeetingMemoryEntity> = emptyList(),
        quotedRefs: Map<String, QuotedMessageRef> = emptyMap(),
    ): List<ChatMessageDto> {
        val strings = PromptStrings(RuntimeEnvironment.getApplication())
        val character = CharacterEntity(uuid = "c1", name = "小雨", creationDate = 0L)
        return PromptBuilder.buildMessages(
            character = character,
            conversation = conversation,
            sortedMessages = messages,
            userProfile = null,
            appSettings = settings,
            strings = strings,
            pet = petName?.let { CharacterPetEntity(name = it) },
            audioInputEnabled = audioInputEnabled,
            audioAttachments = audioAttachments,
            visionEnabled = visionEnabled,
            imageAttachments = imageAttachments,
            scene = scene,
            meetingTimeline = meetingTimeline,
            quotedRefs = quotedRefs,
            now = now,
        )
    }

    private fun historySlice(msgs: List<ChatMessageDto>): List<ChatMessageDto> {
        val first = msgs.indexOfFirst { it.role != PromptBuilder.ROLE_SYSTEM }
        val last = msgs.indexOfLast { it.role != PromptBuilder.ROLE_SYSTEM }
        if (first < 0) return emptyList()
        return msgs.subList(first, last + 1)
    }

    private fun nonMeetingDividers(msgs: List<ChatMessageDto>): List<String> =
        msgs.filter { it.role == PromptBuilder.ROLE_SYSTEM }
            .mapNotNull { it.content }
            .filter { HistoryTimeDivider.isDivider(it) && !it.contains("这中间你们线下见了一面") }

    @Test
    fun e1_onlineChat_noSystemTimeDividers_userTagged_assistantNeverTagged() {
        val out = build(
            listOf(
                msg("user", "去洗澡", ms(2026, 9, 26, 21, 36), uuid = "u1"),
                msg("assistant", "好呀去吧", ms(2026, 9, 26, 21, 37), uuid = "a1"),
                msg("user", "洗完了", ms(2026, 9, 26, 21, 39), uuid = "u2"),
            ),
            now = inst(2026, 9, 26, 21, 40),
        )
        assertTrue("历史中段零【时间 · 】system 分割线", nonMeetingDividers(out).isEmpty())
        val hist = historySlice(out)
        assertEquals(3, hist.size)
        assertEquals("去洗澡\n<time>2026-09-26 周六 21:36 晚上</time>", hist[0].content)
        assertEquals("好呀去吧", hist[1].content)
        assertFalse("assistant 永不含 <time>", hist[1].content.orEmpty().contains("<time>"))
        assertEquals("洗完了\n<time>2026-09-26 周六 21:39 晚上</time>", hist[2].content)
    }

    @Test
    fun e1_e2_consecutiveUser_under5MinMerged_exact5MinSplit() {
        val t0 = ms(2026, 9, 26, 21, 36, 0)
        // 299_999ms (< 5min) → 合并，仅挂末条时间戳
        val merged = historySlice(
            build(
                listOf(
                    msg("user", "去洗澡", t0, uuid = "u1"),
                    msg("user", "洗完了", t0 + 299_999L, uuid = "u2"),
                ),
                now = inst(2026, 9, 26, 21, 45),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("去洗澡\n\n洗完了\n<time>2026-09-26 周六 21:40 晚上</time>", merged[0].content)

        // 恰 300_000ms (== 5min) → 拆分，各自挂自己的时间戳
        val split = historySlice(
            build(
                listOf(
                    msg("user", "去洗澡", t0, uuid = "u1"),
                    msg("user", "洗完了", t0 + 300_000L, uuid = "u2"),
                ),
                now = inst(2026, 9, 26, 21, 45),
            ),
        )
        assertEquals(2, split.size)
        assertEquals("去洗澡\n<time>2026-09-26 周六 21:36 晚上</time>", split[0].content)
        assertEquals("洗完了\n<time>2026-09-26 周六 21:41 晚上</time>", split[1].content)
    }

    @Test
    fun e3_consecutiveAssistant_29MinMerged_30MinOrCrossDaySplit_neverTagged() {
        // 29min 同日 → 合并
        val merged = historySlice(
            build(
                listOf(
                    msg("assistant", "第一句", ms(2026, 9, 26, 10, 0), uuid = "a1"),
                    msg("assistant", "第二句", ms(2026, 9, 26, 10, 29), uuid = "a2"),
                ),
                now = inst(2026, 9, 26, 11, 0),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("第一句\n\n第二句", merged[0].content)

        // 30min 同日 → 拆分，且均无 <time>
        val splitGap = historySlice(
            build(
                listOf(
                    msg("assistant", "第一句", ms(2026, 9, 26, 10, 0), uuid = "a1"),
                    msg("assistant", "第二句", ms(2026, 9, 26, 10, 30), uuid = "a2"),
                ),
                now = inst(2026, 9, 26, 11, 0),
            ),
        )
        assertEquals(2, splitGap.size)
        assertEquals("第一句", splitGap[0].content)
        assertEquals("第二句", splitGap[1].content)

        // 间隔仅 10min 但跨自然日（23:55 → 00:05）→ 拆分，且均无 <time>
        val splitCrossDay = historySlice(
            build(
                listOf(
                    msg("assistant", "晚安", ms(2026, 9, 26, 23, 55), uuid = "a1"),
                    msg("assistant", "早安", ms(2026, 9, 27, 0, 5), uuid = "a2"),
                ),
                now = inst(2026, 9, 27, 8, 0),
            ),
        )
        assertEquals(2, splitCrossDay.size)
        assertEquals("晚安", splitCrossDay[0].content)
        assertEquals("早安", splitCrossDay[1].content)
        assertTrue(splitCrossDay.none { it.content.orEmpty().contains("<time>") })
    }

    @Test
    fun e4_multimodalVoiceImageAndPet_getTrailingTimeTag() {
        val tVoice = ms(2026, 11, 28, 11, 5)
        val tImg = ms(2026, 11, 28, 11, 6)
        val tPet = ms(2026, 11, 28, 11, 7)
        val out = historySlice(
            build(
                listOf(
                    msg("user", "听听这个", tVoice, uuid = "v1", isVoice = true),
                    msg("user", MessageContentSentinels.IMAGE_PLACEHOLDER, tImg, uuid = "img1", imagePath = "/a.jpg"),
                    msg("assistant", "汪汪", tPet, uuid = "p1", isPet = true),
                ),
                now = inst(2026, 11, 28, 11, 10),
                audioInputEnabled = true,
                audioAttachments = mapOf("v1" to "UklGRg=="),
                visionEnabled = true,
                imageAttachments = mapOf("img1" to "data:image/jpeg;base64,QQ=="),
            ),
        )
        assertEquals(3, out.size)
        val voiceText = (out[0].contentParts?.first() as ChatContentPart.Text).text
        assertTrue("语音多模态带尾标：$voiceText", voiceText.endsWith("\n<time>2026-11-28 周六 11:05 上午</time>"))

        // 卷一：图片多模态顺序为 [ImageUrl..., Text(caption + <time>)] 以让缓存断点覆盖图片
        val imgText = (out[1].contentParts?.last() as ChatContentPart.Text).text
        assertEquals("发送了一张图片\n<time>2026-11-28 周六 11:06 上午</time>", imgText)

        assertEquals("[宠物·团子 说]: 汪汪\n<time>2026-11-28 周六 11:07 上午</time>", out[2].content)
    }

    @Test
    fun e18_clockSkewBackwards_mergesSafelyWithoutCrash() {
        val out = historySlice(
            build(
                listOf(
                    msg("user", "前一条", ms(2026, 11, 28, 11, 10), uuid = "u1"),
                    msg("user", "回拨后一条", ms(2026, 11, 28, 11, 5), uuid = "u2"),
                ),
                now = inst(2026, 11, 28, 11, 15),
            ),
        )
        assertEquals(1, out.size)
        assertEquals("前一条\n\n回拨后一条\n<time>2026-11-28 周六 11:05 上午</time>", out[0].content)
    }

    @Test
    fun e5_crossMidnight_historyQuoteAndMeetingAnnotation_byteIdentical() {
        val t1 = ms(2026, 11, 28, 14, 0)
        val tMeet = ms(2026, 11, 28, 16, 30)
        val t2 = ms(2026, 11, 28, 21, 15)
        val history = listOf(
            msg("assistant", "晚上见", t1, uuid = "a1"),
            msg(
                "user",
                "到家了",
                t2,
                uuid = "u1",
                quotedUuid = "a1",
                quotedContent = "晚上见",
                quotedRole = "assistant",
            ),
        )
        val meeting = listOf(
            OfflineMeetingMemoryEntity(
                uuid = "mm1",
                characterUuid = "c1",
                startedAtMillis = tMeet,
                location = "咖啡馆",
                activity = "聊天",
                createdAtMillis = 0,
                updatedAtMillis = 0,
            ),
        )
        val refs = mapOf("a1" to QuotedMessageRef(timestampMillis = t1, rawContent = "晚上见"))

        val beforeMidnight = historySlice(
            build(history, now = inst(2026, 11, 28, 23, 59), meetingTimeline = meeting, quotedRefs = refs),
        )
        val afterMidnight = historySlice(
            build(history, now = inst(2026, 11, 29, 0, 1), meetingTimeline = meeting, quotedRefs = refs),
        )
        assertEquals("跨午夜历史区（含引用行与见面注记）必须逐字节一致", beforeMidnight, afterMidnight)
        assertTrue(beforeMidnight.any { it.content == "【时间 · 2026-11-28 周六 16:30 · 这中间你们线下见了一面：咖啡馆，聊天】" })
        assertTrue(
            beforeMidnight.last().content!!.startsWith("【用户在回复你 2026-11-28 周六 14:00 说的这句：「晚上见」】\n到家了\n<time>2026-11-28 周六 21:15 晚上</time>"),
        )
    }

    @Test
    fun e7_offlineVoiceAndBusyScenes_noTimeTag() {
        val t1 = ms(2026, 11, 28, 10, 0)
        val t2 = ms(2026, 11, 28, 12, 0)
        val onlineStyleMsgs = listOf(
            msg("user", "你好", t1, uuid = "u1"),
            msg("user", "在吗", t2, uuid = "u2"),
        )

        val voiceOut = historySlice(build(onlineStyleMsgs, now = inst(2026, 11, 28, 12, 5), scene = PromptScene.VOICE_CALL))
        assertEquals(1, voiceOut.size)
        assertEquals("你好\n\n在吗", voiceOut[0].content)
        assertFalse(voiceOut[0].content.orEmpty().contains("<time>"))

        val busyOut = historySlice(build(onlineStyleMsgs, now = inst(2026, 11, 28, 12, 5), scene = PromptScene.BUSY_REPLY))
        assertEquals(1, busyOut.size)
        assertFalse(busyOut[0].content.orEmpty().contains("<time>"))

        val offlineConv = ConversationEntity(
            uuid = "c1", title = "t", characterUuid = "c1", creationDate = 0L,
            isInOfflineMode = true, currentOfflineSessionId = "sess1",
        )
        val offlineMsgs = listOf(
            msg("user", "走吧", t1, uuid = "ou1", isOffline = true),
            msg("assistant", "[对话]好[/对话]", t2, uuid = "oa1", isOffline = true),
        )
        val offlineOut = historySlice(
            build(offlineMsgs, now = inst(2026, 11, 28, 12, 5), scene = PromptScene.OFFLINE_MEETING, conversation = offlineConv),
        )
        assertTrue(offlineOut.none { it.content.orEmpty().contains("<time>") })
    }
}
