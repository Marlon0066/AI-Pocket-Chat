package com.situ.aichat.ui.contextlog.model

import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogSearchHitRow
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.diagnostics.LogToolInfo
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * T1-3（状态与日志重构·卷一 §7 · E1/E6/E7/E8/E14）：
 * 动态流空态、15s/40% 阈值边界、失败优先级、同轮重试与后台子项、5 筛选与角色筛选交集、搜索摘录代理对安全与老记录兜底。
 */
class LogFeedModelTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowMillis = ZonedDateTime.of(2026, 12, 2, 16, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val charA = CharacterEntity(uuid = "char-a", name = "林晚", creationDate = 0L)
    private val charB = CharacterEntity(uuid = "char-b", name = "沈砚", creationDate = 0L)
    private val chars = listOf(charA, charB)

    @Test
    fun emptyInput_returnsEmptyState() {
        val state = buildLogFeed(emptyList(), chars, nowMillis = nowMillis, zone = zone)
        assertTrue(state.empty)
        assertEquals(0, state.totalCount)
        assertTrue(state.groups.isEmpty())
    }

    @Test
    fun thresholdBoundaries_15sSlow_40PercentLowCache_andFailedDoesNotStackLowCache() {
        val rows = listOf(
            LogListRow(
                id = 1,
                timestampMillis = nowMillis - 10_000,
                characterUuid = "char-a",
                source = LogSource.CHAT,
                isSuccess = true,
                durationMillis = 14_999L,
                cacheHitTokens = 40,
                cacheMissTokens = 60,
            ),
            LogListRow(
                id = 2,
                timestampMillis = nowMillis - 5_000,
                characterUuid = "char-a",
                source = LogSource.CHAT,
                isSuccess = true,
                durationMillis = 15_000L,
                cacheHitTokens = 39,
                cacheMissTokens = 61,
            ),
            LogListRow(
                id = 3,
                timestampMillis = nowMillis - 1_000,
                characterUuid = "char-a",
                source = LogSource.CHAT,
                isSuccess = false,
                durationMillis = 20_000L,
                cacheHitTokens = 0,
                cacheMissTokens = 100,
                errorMessage = "HTTP 错误：429 rate_limit",
            ),
        )

        val state = buildLogFeed(rows, chars, nowMillis = nowMillis, zone = zone)
        val byId = state.groups.flatMap { it.items }.associateBy { it.primaryRow.id }

        val okRow = byId.getValue(1)
        assertTrue("14999ms 与 40% 均不标异常", okRow.attentionKinds.isEmpty())
        assertNull(okRow.primaryAttention)

        val slowLowRow = byId.getValue(2)
        assertEquals(setOf(LogAttentionKind.SLOW, LogAttentionKind.LOW_CACHE), slowLowRow.attentionKinds)
        assertEquals(LogAttentionKind.SLOW, slowLowRow.primaryAttention)

        val failRow = byId.getValue(3)
        assertEquals(setOf(LogAttentionKind.FAILED, LogAttentionKind.SLOW), failRow.attentionKinds)
        assertFalse("失败行绝不误叠加 LOW_CACHE", LogAttentionKind.LOW_CACHE in failRow.attentionKinds)
        assertEquals(LogAttentionKind.FAILED, failRow.primaryAttention)
        assertEquals("老记录 failureKind=null 应由 errorMessage 兜底分类", LlmFailureKind.RATE_LIMITED, failRow.failureKind)
    }

    @Test
    fun sameTurnId_mergesRetriesAndBackgroundKids_andExtractsToolsAndThinking() {
        val toolJson = LogToolInfo.toolTurn(
            sentToolNames = listOf("record_promise", "calendar_action"),
            calls = listOf("record_promise" to """{"title":"看电影"}"""),
        ).encode(Json)

        val rows = listOf(
            LogListRow(
                id = 10,
                timestampMillis = nowMillis - 5000,
                turnId = "t-1",
                characterUuid = "char-a",
                source = LogSource.CHAT,
                isSuccess = false,
                errorMessage = "timeout",
            ),
            LogListRow(
                id = 11,
                timestampMillis = nowMillis - 4000,
                turnId = "t-1",
                characterUuid = "char-a",
                source = LogSource.CHAT,
                isSuccess = true,
                reasoningTokens = 240,
                toolInfoJson = toolJson,
            ),
            LogListRow(
                id = 12,
                timestampMillis = nowMillis - 3000,
                turnId = "t-1",
                characterUuid = "char-a",
                source = LogSource.AFFINITY_SENSE,
                isSuccess = true,
            ),
            LogListRow(
                id = 13,
                timestampMillis = nowMillis - 2000,
                turnId = "t-1",
                characterUuid = "char-a",
                source = LogSource.MEMORY_SUMMARY,
                isSuccess = false,
                errorMessage = "network error",
            ),
        )

        val state = buildLogFeed(rows, chars, nowMillis = nowMillis, zone = zone)
        assertEquals(1, state.totalCount)
        val item = state.groups.single().items.single()
        assertEquals(11L, item.primaryRow.id)
        assertEquals(1, item.retryCount)
        assertEquals(listOf(12L, 13L), item.attachedBackgrounds.map { it.row.id })
        assertEquals(1, item.failedKidCount)
        assertTrue(item.hasDeepThinking)
        assertEquals(listOf("record_promise"), item.toolNames)
        assertFalse("主回复成功时不应把主卡标为 FAILED", LogAttentionKind.FAILED in item.attentionKinds)
        assertEquals("含失败子项的卡片计入需留意数", 1, state.attentionCount)
    }

    @Test
    fun filtersAndCharacterChipIntersection() {
        val rows = listOf(
            LogListRow(id = 1, timestampMillis = nowMillis - 1000, characterUuid = "char-a", source = LogSource.CHAT, cacheHitTokens = 10, cacheMissTokens = 90),
            LogListRow(id = 2, timestampMillis = nowMillis - 2000, characterUuid = "char-b", source = LogSource.CHAT, cacheHitTokens = 80, cacheMissTokens = 20),
            LogListRow(id = 3, timestampMillis = nowMillis - 3000, characterUuid = "char-b", source = LogSource.DIARY_GENERATION),
        )

        val lowCache = buildLogFeed(rows, chars, filter = LogFeedFilter.CACHE_LOW, nowMillis = nowMillis, zone = zone)
        assertEquals(listOf(1L), lowCache.groups.flatMap { it.items }.map { it.primaryRow.id })

        val bgForB = buildLogFeed(rows, chars, filter = LogFeedFilter.BACKGROUND, characterKey = "char-b", nowMillis = nowMillis, zone = zone)
        assertEquals(listOf(3L), bgForB.groups.flatMap { it.items }.map { it.primaryRow.id })

        val chatForB = buildLogFeed(rows, chars, filter = LogFeedFilter.CHAT, characterKey = "char-b", nowMillis = nowMillis, zone = zone)
        assertEquals(listOf(2L), chatForB.groups.flatMap { it.items }.map { it.primaryRow.id })
    }

    @Test
    fun buildSearchResultItem_prioritizesAreaAndPreservesEmojiSurrogatePairs() {
        val emojiPrefix = "😀".repeat(20) // 40 UTF-16 code units (> 28 radius)
        val emojiSuffix = "🌸".repeat(20)
        val reply = "${emojiPrefix}世界书关键句${emojiSuffix}"
        val row = LogSearchHitRow(
            id = 99,
            timestampMillis = nowMillis,
            characterName = "林晚",
            fullContext = "提示词里也有世界书关键句",
            responseContent = reply,
        )

        val result = buildSearchResultItem(row, "世界书关键句")
        assertEquals(LogSearchMatchArea.RESPONSE, result.matchArea)
        assertEquals("世界书关键句", result.snippet.substring(result.matchStart, result.matchEnd))
        assertTrue(result.snippet.startsWith("…"))
        assertTrue(result.snippet.endsWith("…"))
        // 核验摘录里不存在任何孤立高低代理字符
        for (i in result.snippet.indices) {
            val ch = result.snippet[i]
            if (Character.isHighSurrogate(ch)) {
                assertTrue("高代理后必须紧跟低代理", i + 1 < result.snippet.length && Character.isLowSurrogate(result.snippet[i + 1]))
            }
            if (Character.isLowSurrogate(ch)) {
                assertTrue("低代理前必须是高代理", i - 1 >= 0 && Character.isHighSurrogate(result.snippet[i - 1]))
            }
        }
    }

    @Test
    fun buildSearchResultItem_handlesUnicodeCaseExpansionSafely() {
        val row = LogSearchHitRow(
            id = 100,
            timestampMillis = nowMillis,
            characterName = "林晚",
            responseContent = "\u0130\u0130\u0130前导文本TargetWord尾随文本",
        )
        val result = buildSearchResultItem(row, "targetword")
        assertEquals(LogSearchMatchArea.RESPONSE, result.matchArea)
        assertEquals("TargetWord", result.snippet.substring(result.matchStart, result.matchEnd))
    }
}
