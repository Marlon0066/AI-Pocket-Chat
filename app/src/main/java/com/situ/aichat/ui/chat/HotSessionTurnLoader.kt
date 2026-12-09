package com.situ.aichat.ui.chat

import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.prompt.computeInitialPinnedWindowStartTs
import com.situ.aichat.prompt.memory.CompactionOutcome
import com.situ.aichat.prompt.memory.CompactionPhase
import com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator
import com.situ.aichat.prompt.saver.HotSessionPolicy
import com.situ.aichat.prompt.saver.ModelContextWindowResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 聊天回合前的热聊历史加载器（图纸 §2.1 / §3.6）：
 * 封装首次起锚、撞车让路（`MAP_CHUNKING` 0 阻塞 / `COMMITTING` 最多等 1.5s）、触顶 80K/1200 条强制收口与断网降级，
 * 避免往 `AssistantTurnEngine` 三大户塞逻辑体。
 */
@Singleton
class HotSessionTurnLoader @Inject constructor(
    private val messageRepo: MessageRepository,
    private val conversationRepo: ConversationRepository,
    private val coordinator: HotSessionCompactionCoordinator,
) {
    data class LoadedTurnHistory(
        val history: List<MessageEntity>,
        val pinnedWindowStartTs: Long?,
        val hotSessionActive: Boolean,
        /** 本次加载期间刚完成收口（COMMITTING 等待落盘 / 硬护栏收口 / 并发锚点清空），提示调用方重读最新角色记忆防窗口收缩+旧记忆失忆。 */
        val stateRefreshed: Boolean = false,
        val refreshedConversation: ConversationEntity? = null,
    )

    suspend fun loadForTurn(
        conversation: ConversationEntity,
        settings: AppSettings,
        chatConfig: ApiConfigValues,
        historyFetchLimit: Int = DEFAULT_HISTORY_FETCH_LIMIT,
        knownContextLength: Int? = null,
        overheadTokens: Int = 0,
    ): LoadedTurnHistory {
        if (!HotSessionPolicy.isEnabled(settings, conversation.isInOfflineMode)) {
            // 关闭缓存优化或自动总结（非线下）时清理历史残留僵尸锚点与草稿，避免日后重新开启时拉出陈年旧锚。
            if (!conversation.isInOfflineMode && (conversation.pinnedWindowStartTs != null || conversation.compactionDraftNotes.isNotBlank())) {
                conversationRepo.clearWindowAnchorAndDraft(conversation.uuid)
            }
            val history = messageRepo.recentChronological(conversation.uuid, historyFetchLimit)
            return LoadedTurnHistory(history, pinnedWindowStartTs = null, hotSessionActive = false)
        }

        // 撞车协议（E10/E11）：仅阶段 2 最后落盘态最多等 1.5s；其余态立即递增代次 0 阻塞放行。
        val waitedOutcome = if (coordinator.currentPhase(conversation.uuid) == CompactionPhase.COMMITTING) {
            coordinator.awaitCommittingIfNeeded(conversation.uuid, HotSessionPolicy.FINALIZING_YIELD_WAIT_MS)
        } else {
            null
        }
        coordinator.notifyUserTurnStarting(conversation.uuid)

        val freshConvo = conversationRepo.get(conversation.uuid) ?: conversation
        val existingAnchor = freshConvo.pinnedWindowStartTs
        val refreshedByCommit = waitedOutcome == CompactionOutcome.COMPLETED ||
            freshConvo.lastSummarizedMessageDate != conversation.lastSummarizedMessageDate ||
            (conversation.pinnedWindowStartTs != null && existingAnchor == null)

        val (history, anchor) = if (existingAnchor == null) {
            val initial = messageRepo.recentChronological(conversation.uuid, historyFetchLimit)
            val computed = withContext(Dispatchers.Default) {
                val unsummarizedOutside = countUnsummarizedOutsideBase(
                    initial,
                    settings.shortTermMemoryLength,
                    freshConvo.lastSummarizedMessageDate,
                )
                computeInitialPinnedWindowStartTs(
                    initial,
                    settings,
                    isCurrentlyInOfflineMode = false,
                    unsummarizedRoundsOutsideBaseWindow = unsummarizedOutside,
                )
            }
            if (computed != null) {
                conversationRepo.pinWindowStartIfNull(conversation.uuid, computed)
            }
            initial to computed
        } else {
            val hotHistory = messageRepo.recentSinceChronological(
                conversation.uuid,
                existingAnchor,
                HotSessionPolicy.MAX_HOT_SESSION_MESSAGES,
            )
            // 自愈：用户若批量删光锚点之后的近期消息导致锚点悬空在未来，交叉比对全量历史并自动重锚，防早先消息瞬间隐身。
            if (hotHistory.count { !it.isOfflineMode && it.roleRaw == "user" } <= 1) {
                val fallback = messageRepo.recentChronological(conversation.uuid, historyFetchLimit)
                if (fallback.size > hotHistory.size) {
                    val healed = withContext(Dispatchers.Default) {
                        val unsummarized = countUnsummarizedOutsideBase(fallback, settings.shortTermMemoryLength, freshConvo.lastSummarizedMessageDate)
                        computeInitialPinnedWindowStartTs(fallback, settings, isCurrentlyInOfflineMode = false, unsummarizedRoundsOutsideBaseWindow = unsummarized)
                    }
                    if (healed != null && healed < existingAnchor) {
                        conversationRepo.updatePinnedWindowStart(conversation.uuid, healed)
                        fallback to healed
                    } else {
                        hotHistory to existingAnchor
                    }
                } else {
                    hotHistory to existingAnchor
                }
            } else {
                hotHistory to existingAnchor
            }
        }

        val overBudget = withContext(Dispatchers.Default) {
            val audioOverhead = ModelContextWindowResolver.estimateAudioAttachmentOverheadTokens(history, chatConfig)
            HotSessionPolicy.isOverBudget(history, chatConfig, knownContextLength, overheadTokens + audioOverhead)
        }
        if (!overBudget) {
            return LoadedTurnHistory(
                history = history,
                pinnedWindowStartTs = anchor,
                hotSessionActive = true,
                stateRefreshed = refreshedByCommit,
                refreshedConversation = freshConvo,
            )
        }

        // 硬护栏触顶（≥80K tokens 或 ≥1200 条）：有界 12s 大跨步收口；成功重置锚点，失败/断网降级回安全基准窗绝不卡死。
        val outcome = coordinator.forceCompactNowForHardCap(conversation.uuid, HotSessionPolicy.HARD_CAP_WAIT_TIMEOUT_MS)
        return if (outcome == CompactionOutcome.COMPLETED) {
            val afterConvo = conversationRepo.get(conversation.uuid) ?: freshConvo
            val refreshed = messageRepo.recentChronological(conversation.uuid, historyFetchLimit)
            val newAnchor = withContext(Dispatchers.Default) {
                val unsummarizedOutside = countUnsummarizedOutsideBase(
                    refreshed,
                    settings.shortTermMemoryLength,
                    afterConvo.lastSummarizedMessageDate,
                )
                computeInitialPinnedWindowStartTs(
                    refreshed,
                    settings,
                    isCurrentlyInOfflineMode = false,
                    unsummarizedRoundsOutsideBaseWindow = unsummarizedOutside,
                )
            }
            if (newAnchor != null) {
                conversationRepo.updatePinnedWindowStart(conversation.uuid, newAnchor)
            }
            LoadedTurnHistory(
                history = refreshed,
                pinnedWindowStartTs = newAnchor,
                hotSessionActive = true,
                stateRefreshed = true,
                refreshedConversation = afterConvo.copy(pinnedWindowStartTs = newAnchor),
            )
        } else {
            // 降级兜底：pinnedWindowStartTs = null 让 PromptBuilderWindow 当轮按安全基准窗截断，库内锚点保留待网络恢复。
            LoadedTurnHistory(
                history = history,
                pinnedWindowStartTs = null,
                hotSessionActive = true,
                stateRefreshed = refreshedByCommit,
                refreshedConversation = freshConvo,
            )
        }
    }

    /** 与 `MemoryService.countUnsummarizedRoundsOutsideBaseWindow` 同口径，从已拉取列表直接算窗外未总结轮数（0 额外查库）。 */
    private fun countUnsummarizedOutsideBase(
        sortedMessages: List<MessageEntity>,
        baseShortTermLength: Int,
        lastSummarizedMessageDate: Long?,
    ): Int {
        if (baseShortTermLength <= 0) return 0
        val onlineUserTimestamps = sortedMessages
            .asSequence()
            .filter { !it.isOfflineMode && it.roleRaw == "user" && it.content.isNotEmpty() && !it.isHeldForDelivery }
            .map { it.timestamp }
            .toList()
        if (onlineUserTimestamps.size <= baseShortTermLength) return 0
        val windowCutoff = onlineUserTimestamps[onlineUserTimestamps.size - baseShortTermLength]
        return onlineUserTimestamps.count { ts ->
            ts < windowCutoff && (lastSummarizedMessageDate == null || ts > lastSummarizedMessageDate)
        }
    }

    private companion object {
        const val DEFAULT_HISTORY_FETCH_LIMIT = 500
    }
}
