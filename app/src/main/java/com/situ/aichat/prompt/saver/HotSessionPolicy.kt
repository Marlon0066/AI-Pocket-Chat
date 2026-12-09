package com.situ.aichat.prompt.saver

import com.situ.aichat.chat.image.ImageTokenEstimator
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ProviderFamily
import com.situ.aichat.prompt.PromptBuilder

/**
 * 热聊缓存冻结与闲时无损收口的纯规则与数值单源（图纸 §3.2 / §9 锁定）。
 *
 * 严格保持纯逻辑：零 Android / DB / 协程依赖，严禁直调 `System.currentTimeMillis()`（时间一律经形参传入）。
 */
object HotSessionPolicy {

    const val DEFAULT_SOFT_TOKEN_LIMIT = 80_000
    const val MIN_ADAPTIVE_TOKEN_BUDGET = 8_000
    const val MAX_HOT_SESSION_MESSAGES = 1_200
    const val IDLE_THRESHOLD_SHORT_TTL_MS = 8L * 60 * 1000
    const val IDLE_THRESHOLD_STANDARD_MS = 20L * 60 * 1000
    const val MAP_REDUCE_TRIGGER_ROUNDS = 35
    const val MAP_CHUNK_ROUNDS = 30
    const val MAP_CHUNK_OVERLAP_ROUNDS = 2
    const val WINDOW_BRIDGE_ROUNDS = 4
    const val FINALIZING_YIELD_WAIT_MS = 1_500L
    const val HARD_CAP_WAIT_TIMEOUT_MS = 12_000L
    const val PERIODIC_SWEEP_HOURS = 6L
    const val CONTEXT_LENGTH_RATIO = 0.65

    /** 阶段 1 分块记笔记的结果块：`leadIn` 为只读前导重叠，`body` 为本块待消化原文，`untilTimestamp` 为本块最大时间戳。 */
    data class CompactionChunk(
        val leadIn: List<MessageEntity>,
        val body: List<MessageEntity>,
        val untilTimestamp: Long,
    )

    /** 仅当开启「智能缓存优化」、非线下见面模式且开启自动记忆总结（`autoSummarizeInterval > 0`）时启用热聊冻结。 */
    fun isEnabled(settings: AppSettings, isInOfflineMode: Boolean): Boolean =
        settings.cacheSaverEnabled && !isInOfflineMode && settings.autoSummarizeInterval > 0

    /** 按已知模型上下文长度自适应收敛 Token 软上限，下限锁定 [MIN_ADAPTIVE_TOKEN_BUDGET]。 */
    @Suppress("UNUSED_PARAMETER")
    fun effectiveTokenBudget(config: ApiConfigValues, knownContextLength: Int? = null): Int =
        if (knownContextLength != null && knownContextLength > 0) {
            minOf(DEFAULT_SOFT_TOKEN_LIMIT, (knownContextLength * CONTEXT_LENGTH_RATIO).toInt())
                .coerceAtLeast(MIN_ADAPTIVE_TOKEN_BUDGET)
        } else {
            DEFAULT_SOFT_TOKEN_LIMIT
        }

    /** 服务商缓存 TTL 分档闲置收口阈值：OpenRouter Claude 8 分钟，其余服务商 20 分钟。 */
    fun idleThresholdMillis(config: ApiConfigValues): Long =
        if (ProviderFamily.supportsOpenRouterCacheControl(config)) {
            IDLE_THRESHOLD_SHORT_TTL_MS
        } else {
            IDLE_THRESHOLD_STANDARD_MS
        }

    /** 复用单源 [ImageTokenEstimator] 估算历史消息 token：最近 3 张含图消息按视觉估值（1500），更早图按摘要文本估算。 */
    fun estimateHistoryTokens(messages: List<MessageEntity>): Int {
        val recentImageUuids = messages.asReversed()
            .asSequence()
            .filter { it.imageRelativePath != null }
            .take(RECENT_ATTACHED_IMAGE_ESTIMATE_COUNT)
            .mapTo(HashSet()) { it.messageUUID }
        return messages.sumOf {
            ImageTokenEstimator.estimateHistoryMessageTokens(
                message = it,
                countAsAttachedImage = it.messageUUID in recentImageUuids,
            )
        }
    }

    private const val RECENT_ATTACHED_IMAGE_ESTIMATE_COUNT = 3

    /** 双护栏判定：达到 1,200 条消息或（历史 + 非历史开销）达到有效 Token 上限任一即触发大跨步收口。 */
    fun isOverBudget(
        messages: List<MessageEntity>,
        config: ApiConfigValues,
        knownContextLength: Int? = null,
        overheadTokens: Int = 0,
    ): Boolean = messages.size >= MAX_HOT_SESSION_MESSAGES ||
        (estimateHistoryTokens(messages) + overheadTokens.coerceAtLeast(0)) >=
        effectiveTokenBudget(config, knownContextLength)

    /** 闲置资格判定：时钟回拨（`nowMillis < lastMessageDate`）或无消息时刻均返回 false。 */
    fun isIdleEligible(lastMessageDate: Long?, nowMillis: Long, idleThresholdMs: Long): Boolean =
        lastMessageDate != null && (nowMillis - lastMessageDate) >= idleThresholdMs

    /**
     * 将升序待消化消息按 [chunkRounds] 轮切分为 Map-Reduce 分块：
     * - 每遇到一个 `roleRaw == "user"` 开启新轮；首条 `user` 之前的孤立 `assistant` 归入第 0 轮防丢失；
     * - 相邻块附带前一块末尾 [overlapRounds] 轮作只读 `leadIn`；
     * - 同毫秒不撕裂：若当前块末尾与下一块首条时间戳相等，将同毫秒消息全部并入当前块，防止断点续传 `timestamp > untilMillis` 漏消息。
     */
    fun planMapReduceChunks(
        messages: List<MessageEntity>,
        chunkRounds: Int = MAP_CHUNK_ROUNDS,
        overlapRounds: Int = MAP_CHUNK_OVERLAP_ROUNDS,
    ): List<CompactionChunk> {
        if (messages.isEmpty()) return emptyList()
        val safeChunkRounds = chunkRounds.coerceAtLeast(1)
        val safeOverlap = overlapRounds.coerceAtLeast(0)

        val rounds = splitIntoRounds(messages)
        val rawBodies = mutableListOf<MutableList<MessageEntity>>()
        var idx = 0
        while (idx < rounds.size) {
            val end = minOf(idx + safeChunkRounds, rounds.size)
            rawBodies.add(rounds.subList(idx, end).flatten().toMutableList())
            idx = end
        }

        // 同毫秒不撕裂：把与前块尾同毫秒的后续消息并入前块，保证断点续传 `timestamp > untilMillis` 零漏消息。
        val mergedBodies = mutableListOf<List<MessageEntity>>()
        var g = 0
        while (g < rawBodies.size) {
            val body = rawBodies[g]
            if (body.isEmpty()) {
                g++
                continue
            }
            var next = g + 1
            while (next < rawBodies.size) {
                val tailTs = body.last().timestamp
                val nextBody = rawBodies[next]
                if (nextBody.isEmpty()) {
                    next++
                    continue
                }
                if (nextBody.first().timestamp != tailTs) break
                while (nextBody.isNotEmpty() && nextBody.first().timestamp == tailTs) {
                    body.add(nextBody.removeAt(0))
                }
                if (nextBody.isEmpty()) {
                    next++
                } else {
                    break
                }
            }
            mergedBodies.add(body)
            g++
        }

        val result = ArrayList<CompactionChunk>(mergedBodies.size)
        for (k in mergedBodies.indices) {
            val body = mergedBodies[k]
            val leadIn = if (k > 0 && safeOverlap > 0) {
                val prevRounds = splitIntoRounds(mergedBodies[k - 1])
                val takeCount = minOf(safeOverlap, prevRounds.size)
                prevRounds.takeLast(takeCount).flatten()
            } else {
                emptyList()
            }
            result.add(
                CompactionChunk(
                    leadIn = leadIn,
                    body = body,
                    untilTimestamp = body.maxOf { it.timestamp },
                ),
            )
        }
        return result
    }

    /** 从窗口开头升序在线消息中截取前 [bridgeRounds] 轮（遇到第 `bridgeRounds + 1` 条 `user` 即停），仅作只读衔接。 */
    fun extractWindowBridgeHead(
        windowHeadMessages: List<MessageEntity>,
        bridgeRounds: Int = WINDOW_BRIDGE_ROUNDS,
    ): List<MessageEntity> {
        if (bridgeRounds <= 0 || windowHeadMessages.isEmpty()) return emptyList()
        val picked = ArrayList<MessageEntity>(windowHeadMessages.size)
        var userRoundsSeen = 0
        for (msg in windowHeadMessages) {
            if (msg.roleRaw == PromptBuilder.ROLE_USER) {
                if (userRoundsSeen >= bridgeRounds) break
                userRoundsSeen++
            }
            picked.add(msg)
        }
        return picked
    }

    private fun splitIntoRounds(messages: List<MessageEntity>): List<List<MessageEntity>> {
        val rounds = mutableListOf<MutableList<MessageEntity>>()
        var current = mutableListOf<MessageEntity>()
        var currentHasUser = false
        for (msg in messages) {
            if (msg.roleRaw == PromptBuilder.ROLE_USER) {
                if (currentHasUser) {
                    rounds.add(current)
                    current = mutableListOf()
                }
                currentHasUser = true
                current.add(msg)
            } else {
                current.add(msg)
            }
        }
        if (current.isNotEmpty()) rounds.add(current)
        return rounds
    }
}
