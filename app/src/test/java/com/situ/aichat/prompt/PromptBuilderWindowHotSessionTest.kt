package com.situ.aichat.prompt

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.MessageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * T1-2（热聊缓存冻结与闲时无损收口 §7 · E3/E4/E16）：
 * 验证 `prepareFilteredRecentMessages` 锚定窗口锁死头部、单删锚点首条平滑顺延、整会话删空不崩、
 * 关闭开关或线下模式回退原行为。
 */
class PromptBuilderWindowHotSessionTest {

    private val now = Instant.ofEpochMilli(1_700_000_000_000L)

    private fun buildRounds(count: Int, startTs: Long = 1000L): List<MessageEntity> {
        val list = mutableListOf<MessageEntity>()
        var ts = startTs
        for (i in 1..count) {
            list += MessageEntity(
                messageUUID = "u$i",
                conversationUuid = "conv1",
                roleRaw = PromptBuilder.ROLE_USER,
                content = "第${i}轮用户消息",
                timestamp = ts,
            )
            ts += 100L
            list += MessageEntity(
                messageUUID = "a$i",
                conversationUuid = "conv1",
                roleRaw = PromptBuilder.ROLE_ASSISTANT,
                content = "第${i}轮角色回复",
                timestamp = ts,
            )
            ts += 100L
        }
        return list
    }

    @Test
    fun `锚定期间连续聊50轮_窗口头完全锁死不滑窗`() {
        val settings = AppSettings(cacheSaverEnabled = true, shortTermMemoryLength = 10, autoSummarizeInterval = 10)
        val initial = buildRounds(20)
        val anchorTs = computeInitialPinnedWindowStartTs(initial, settings, isCurrentlyInOfflineMode = false)
        // truncateToRecentRounds 按倒序 user→assistant 交界计满 10 轮并保留交界 assistant（a10..a20）
        val expectedAnchor = initial.first { it.messageUUID == "a10" }.timestamp
        assertEquals(expectedAnchor, anchorTs)

        // 续聊到 50 轮（远超 8 轮阶梯）
        val grown = buildRounds(50)
        val (filtered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = grown,
            appSettings = settings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = anchorTs,
        )
        assertEquals("窗口首条必须锁死在 a10", "a10", filtered.first().messageUUID)
        assertEquals("窗口尾条为最新 a50", "a50", filtered.last().messageUUID)
        assertEquals("保留从 a10 到 a50 全部 81 条消息", 81, filtered.size)
    }

    @Test
    fun `锚定期间仍照常剥离脏消息与OFFLINE_END_CARD`() {
        val settings = AppSettings(cacheSaverEnabled = true, shortTermMemoryLength = 10)
        val base = buildRounds(5).toMutableList()
        val anchorTs = base.first().timestamp
        base += MessageEntity(
            messageUUID = "end-card",
            conversationUuid = "conv1",
            roleRaw = PromptBuilder.ROLE_ASSISTANT,
            content = "{}",
            timestamp = 5000L,
            messageKindRaw = MessageKind.OFFLINE_END_CARD.raw,
        )
        val (filtered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = base,
            appSettings = settings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = anchorTs,
        )
        assertTrue(filtered.none { it.messageUUID == "end-card" })
        assertEquals(10, filtered.size)
    }

    @Test
    fun `单删等于锚点首条消息平滑落下一条_整会话删空安全返回`() {
        val settings = AppSettings(cacheSaverEnabled = true, shortTermMemoryLength = 5)
        val rounds = buildRounds(10)
        val anchorTs = rounds.first { it.messageUUID == "u6" }.timestamp
        val afterDelete = rounds.filterNot { it.messageUUID == "u6" }

        val (filtered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = afterDelete,
            appSettings = settings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = anchorTs,
        )
        assertEquals("删掉 u6 后平滑落到下一条 a6", "a6", filtered.first().messageUUID)

        assertNull(computeInitialPinnedWindowStartTs(emptyList(), settings, isCurrentlyInOfflineMode = false))
        val (emptyFiltered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = emptyList(),
            appSettings = settings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = anchorTs,
        )
        assertTrue(emptyFiltered.isEmpty())
    }

    @Test
    fun `关闭缓存开关或线下模式忽略锚点回退原截断`() {
        val rounds = buildRounds(30)
        val oldAnchor = rounds.first().timestamp

        // 关闭开关
        val offSettings = AppSettings(cacheSaverEnabled = false, shortTermMemoryLength = 5)
        val (offFiltered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = rounds,
            appSettings = offSettings,
            isCurrentlyInOfflineMode = false,
            currentOfflineSessionId = null,
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = oldAnchor,
        )
        assertEquals("关闭开关后只保留基准 5 轮（a25..a30）", "a25", offFiltered.first().messageUUID)

        // 线下模式
        val onSettings = AppSettings(cacheSaverEnabled = true, shortTermMemoryLength = 5)
        assertNull(computeInitialPinnedWindowStartTs(rounds, onSettings, isCurrentlyInOfflineMode = true))
        val (offlineFiltered, _, _) = prepareFilteredRecentMessages(
            sortedMessages = rounds,
            appSettings = onSettings,
            isCurrentlyInOfflineMode = true,
            currentOfflineSessionId = "s1",
            unsummarizedRoundsOutsideBaseWindow = 0,
            now = now,
            pinnedWindowStartTs = oldAnchor,
        )
        assertEquals("线下模式忽略在线锚点按基准 5 轮截断", "a25", offlineFiltered.first().messageUUID)
    }
}
