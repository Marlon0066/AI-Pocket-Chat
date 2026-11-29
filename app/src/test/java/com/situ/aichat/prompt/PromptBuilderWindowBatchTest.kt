package com.situ.aichat.prompt

import com.situ.aichat.data.local.dao.MessageRoundSlot
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.Instant

/**
 * T1-7（卷二 §3.3 / §5 E11, E12 / §7）：无状态 8 轮阶梯批量滑动窗口单测。
 * 验证 `baseTarget=30, batch=8` 在 30..46 轮每一点的输出严格符合阶梯公式、连续 7 轮窗口头消息不变、
 * 关缓存优化或线下模式时退回 `baseTarget`、确定性抗进程死亡。
 */
class PromptBuilderWindowBatchTest {

    @Test
    fun lockedBatchConstant_is8() {
        assertEquals(8, WINDOW_TRIM_BATCH_ROUNDS)
    }

    @Test
    fun e12_stepFormula_matchesEveryPointFrom29To47() {
        val expected = mapOf(
            29 to 30,
            30 to 30,
            31 to 31,
            32 to 32,
            33 to 33,
            34 to 34,
            35 to 35,
            36 to 36,
            37 to 37,
            38 to 30, // 一次淘汰 8 轮
            39 to 31,
            40 to 32,
            41 to 33,
            42 to 34,
            43 to 35,
            44 to 36,
            45 to 37,
            46 to 30, // 再一次淘汰 8 轮
            47 to 31,
        )
        for ((total, want) in expected) {
            assertEquals("totalRounds=$total", want, calculateCacheAlignedMemoryLength(total, baseTarget = 30, batchSize = 8))
        }
        // batchSize <= 1 安全退回 baseTarget
        assertEquals(30, calculateCacheAlignedMemoryLength(40, baseTarget = 30, batchSize = 1))
        assertEquals(30, calculateCacheAlignedMemoryLength(40, baseTarget = 30, batchSize = 0))
    }

    /** 构造 N 轮完整对话 + 最新一条 user（使 countChatRounds 恰等于 N）。 */
    private fun conversationOfRounds(rounds: Int, offline: Boolean = false): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = 1_000L
        for (r in 1..rounds) {
            list += MessageEntity(
                messageUUID = "u$r", conversationUuid = "c1", roleRaw = "user", content = "用户$r",
                timestamp = ts++, isOfflineMode = offline, offlineSessionId = if (offline) "s1" else null,
            )
            list += MessageEntity(
                messageUUID = "a$r", conversationUuid = "c1", roleRaw = "assistant", content = "回复$r",
                timestamp = ts++, isOfflineMode = offline, offlineSessionId = if (offline) "s1" else null,
            )
        }
        list += MessageEntity(
            messageUUID = "u${rounds + 1}", conversationUuid = "c1", roleRaw = "user", content = "最新问句",
            timestamp = ts, isOfflineMode = offline, offlineSessionId = if (offline) "s1" else null,
        )
        return list
    }

    @Test
    fun e12_cacheSaverOn_windowHeadStaysIdenticalFor8ConsecutiveTurnsThenJumpsBy8() {
        val settings = AppSettings(shortTermMemoryLength = 30, cacheSaverEnabled = true)
        val heads = (30..46).associateWith { total ->
            val (filtered, _, _) = prepareFilteredRecentMessages(
                sortedMessages = conversationOfRounds(total),
                appSettings = settings,
                isCurrentlyInOfflineMode = false,
                currentOfflineSessionId = null,
                unsummarizedRoundsOutsideBaseWindow = 0,
                now = Instant.ofEpochMilli(100_000L),
            )
            filtered.first().messageUUID
        }
        // 30..37 连续 8 轮窗口头恒为 "a1"（不打碎历史缓存）
        for (r in 30..37) {
            assertEquals("第 $r 轮窗口头必须保持不变", "a1", heads[r])
        }
        // 38..45 一次淘汰 8 轮，窗口头跳到 "a9" 并连续保持 8 轮
        for (r in 38..45) {
            assertEquals("第 $r 轮窗口头必须跳至 a9 并保持不变", "a9", heads[r])
        }
        // 46 再次淘汰 8 轮 → "a17"
        assertEquals("a17", heads[46])

        // 确定性验证：重跑 35 轮结果完全一致（无内存态，抗进程死亡）
        val (rerun, _, _) = prepareFilteredRecentMessages(
            sortedMessages = conversationOfRounds(35),
            appSettings = settings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = Instant.ofEpochMilli(100_000L),
        )
        assertEquals("a1", rerun.first().messageUUID)
    }

    @Test
    fun e11_e7_cacheSaverOffOrOfflineMode_fallsBackToBaseTargetPerTurnSlide() {
        val offSettings = AppSettings(shortTermMemoryLength = 30, cacheSaverEnabled = false)
        val (off30, _, _) = prepareFilteredRecentMessages(
            conversationOfRounds(30), offSettings, false, null, 0, Instant.ofEpochMilli(100_000L),
        )
        val (off31, _, _) = prepareFilteredRecentMessages(
            conversationOfRounds(31), offSettings, false, null, 0, Instant.ofEpochMilli(100_000L),
        )
        assertEquals("关开关第 30 轮窗口头 = a1", "a1", off30.first().messageUUID)
        assertEquals("关开关第 31 轮逐轮前滑 = a2", "a2", off31.first().messageUUID)

        // 线下模式即便 cacheSaverEnabled=true 也不启用阶梯窗口
        val onSettings = AppSettings(shortTermMemoryLength = 30, cacheSaverEnabled = true)
        val (offline31, _, _) = prepareFilteredRecentMessages(
            conversationOfRounds(31), onSettings, isCurrentlyInOfflineMode = true,
            currentOfflineSessionId = "s1", unsummarizedRoundsOutsideBaseWindow = 0, now = Instant.ofEpochMilli(100_000L),
        )
        assertEquals("线下模式不启用阶梯批裁剪", "a2", offline31.first().messageUUID)
    }

    /** 构造长会话（每轮 1 user + 4 assistant 气泡 = 5 条消息，超过 500 条截取上限）。 */
    private fun multiBubbleConversation(rounds: Int): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = 1_000L
        for (r in 1..rounds) {
            list += MessageEntity(messageUUID = "u$r", conversationUuid = "c1", roleRaw = "user", content = "问$r", timestamp = ts++)
            for (b in 1..4) {
                list += MessageEntity(messageUUID = "a${r}_$b", conversationUuid = "c1", roleRaw = "assistant", content = "答${r}_$b", timestamp = ts++)
            }
        }
        list += MessageEntity(messageUUID = "u${rounds + 1}", conversationUuid = "c1", roleRaw = "user", content = "最新问句", timestamp = ts)
        return list
    }

    @Test
    fun r1_longConversationOver500Messages_withMonotonicTotalRounds_keepsWindowHeadLockedFor8Turns() {
        val settings = AppSettings(shortTermMemoryLength = 30, cacheSaverEnabled = true)

        // 先反证旧缺陷：突破 500 条上限时若不传全会话单调总轮数，500 条滑窗每轮吐旧 1 轮，窗口头逐轮漂移
        val slice134 = multiBubbleConversation(134).takeLast(500)
        val slice135 = multiBubbleConversation(135).takeLast(500)
        val driftedHead134 = prepareFilteredRecentMessages(slice134, settings, false, null, 0, Instant.ofEpochMilli(100_000L)).first.first().messageUUID
        val driftedHead135 = prepareFilteredRecentMessages(slice135, settings, false, null, 0, Instant.ofEpochMilli(100_000L)).first.first().messageUUID
        assertNotEquals("不传全会话总轮数时，超 500 条窗口头逐轮滑动", driftedHead134, driftedHead135)

        // 修复后：传全会话轻投影算出的单调总轮数，虽只喂最近 500 条消息，窗口头仍连续 8 轮锁死并整批跳 8 轮
        val heads = (130..142).associateWith { total ->
            val full = multiBubbleConversation(total)
            val slice500 = full.takeLast(500)
            val slotsDesc = full.asReversed().map { MessageRoundSlot(it.roleRaw, it.isPartOfVoiceCall, it.isOfflineMode) }
            val monotonicTotal = countChatRoundsFromDescSlots(slotsDesc)
            assertEquals("全会话轻投影轮数精确等于 $total", total, monotonicTotal)
            prepareFilteredRecentMessages(
                sortedMessages = slice500,
                appSettings = settings,
                isCurrentlyInOfflineMode = false,
                currentOfflineSessionId = null,
                unsummarizedRoundsOutsideBaseWindow = 0,
                now = Instant.ofEpochMilli(100_000L),
                totalChatRounds = monotonicTotal,
            ).first.first().messageUUID
        }
        // 130..133: dropped=96, effective=34..37 → 窗口头恒为 a97_4
        for (r in 130..133) assertEquals("第 $r 轮窗口头锁定", "a97_4", heads[r])
        // 134..141: dropped=104, effective=30..37 → 连续 8 轮窗口头恒为 a105_4
        for (r in 134..141) assertEquals("第 $r 轮窗口头锁定 8 轮", "a105_4", heads[r])
        // 142: dropped=112, effective=30 → 整批跳 8 轮至 a113_4
        assertEquals("a113_4", heads[142])
    }

    @Test
    fun r1_slotCountParity_matchesEntityCountAcrossVoiceCallsOfflineEndAndMultiBubbles() {
        val mixed = listOf(
            MessageEntity(messageUUID = "u1", conversationUuid = "c1", roleRaw = "user", content = "早", timestamp = 1),
            MessageEntity(messageUUID = "u1b", conversationUuid = "c1", roleRaw = "user", content = "在吗", timestamp = 2),
            MessageEntity(messageUUID = "a1", conversationUuid = "c1", roleRaw = "assistant", content = "在", timestamp = 3),
            MessageEntity(messageUUID = "a1b", conversationUuid = "c1", roleRaw = "assistant", content = "刚起", timestamp = 4),
            MessageEntity(messageUUID = "v1", conversationUuid = "c1", roleRaw = "user", content = "喂", timestamp = 5, isPartOfVoiceCall = true),
            MessageEntity(messageUUID = "v2", conversationUuid = "c1", roleRaw = "assistant", content = "嗯", timestamp = 6, isPartOfVoiceCall = true),
            MessageEntity(messageUUID = "e1", conversationUuid = "c1", roleRaw = "system", content = "end", timestamp = 7, isOfflineMode = true, messageKindRaw = MessageKind.OFFLINE_MARKER_END.raw),
            MessageEntity(messageUUID = "u2", conversationUuid = "c1", roleRaw = "user", content = "回家啦", timestamp = 8),
        )
        val slotsDesc = mixed.asReversed().map { MessageRoundSlot(it.roleRaw, it.isPartOfVoiceCall, it.isOfflineMode) }
        assertEquals(countChatRounds(mixed), countChatRoundsFromDescSlots(slotsDesc))
        assertEquals(0, countChatRoundsFromDescSlots(emptyList()))
    }
}
