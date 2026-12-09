package com.situ.aichat.ui.chat

import android.util.Log
import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.offline.OfflineMeetingActionType
import com.situ.aichat.offline.OfflineMeetingService

/** 本轮结构化动作派发后的真实执行计数（被场景/硬闸守卫拦截的幻觉动作绝不计入）。 */
internal data class ActionDispatchOutcome(
    val executedCalendarCount: Int = 0,
    val executedSuggestCount: Int = 0,
    val executedEndCount: Int = 0,
) {
    val anyExecuted: Boolean
        get() = executedCalendarCount > 0 || executedSuggestCount > 0 || executedEndCount > 0
}

/**
 * 聊天回合结构化动作派发器（从 `ChatReplyDeliverer` 抽出）：
 * 按当前在线/线下场景与散场硬闸二次校验并分发日历动作、线下邀约卡与线下结束卡（带 `minEndCardTs` 保卡落于告别戏之下）。
 */
internal class ChatTurnActionDispatcher(
    private val conversationUuid: String,
    private val conversationRepo: ConversationRepository,
    private val calendarHandler: ChatCalendarActionHandler,
    private val offlineMeetingService: OfflineMeetingService,
) {
    suspend fun dispatch(
        calendarActions: List<CalendarAction>,
        offlineActions: List<OfflineMeetingAction>,
        settings: AppSettings,
        isOffline: Boolean,
        minEndCardTs: Long = 0L,
    ): ActionDispatchOutcome {
        var executedCalendar = 0
        var executedSuggest = 0
        var executedEnd = 0

        if (!isOffline && settings.calendarIntegrationEnabled && calendarActions.isNotEmpty()) {
            calendarHandler.applyParsedCalendarActions(calendarActions, settings)
            executedCalendar = calendarActions.count { it.isEventAction }
        }

        if (offlineActions.isNotEmpty()) {
            val freshConvo = conversationRepo.get(conversationUuid)
            val currentlyOffline = isOffline || freshConvo?.isInOfflineMode == true
            val holdTurns = freshConvo?.offlineEndHoldTurns ?: 0
            for (action in offlineActions) {
                when (action.action) {
                    OfflineMeetingActionType.SUGGEST_MEETING -> {
                        if (currentlyOffline) {
                            Log.w(TAG, "线下会话收到幻觉 suggest_offline_meeting，已丢弃 conv=$conversationUuid")
                            continue
                        }
                        offlineMeetingService.handleSuggestMeeting(conversationUuid, action, emotionTag = null)
                        executedSuggest++
                    }
                    OfflineMeetingActionType.END_MEETING -> {
                        if (!currentlyOffline) {
                            Log.w(TAG, "非线下会话收到幻觉 offline_end，已丢弃 conv=$conversationUuid")
                            continue
                        }
                        if (holdTurns > 0) {
                            Log.i(TAG, "散场硬闸期（剩余 $holdTurns 轮）拦截 offline_end conv=$conversationUuid")
                            continue
                        }
                        offlineMeetingService.handleEndMeeting(
                            conversationUuid = conversationUuid,
                            action = action,
                            emotionTag = null,
                            minTimestampMillis = minEndCardTs,
                        )
                        executedEnd++
                    }
                }
            }
        }

        return ActionDispatchOutcome(
            executedCalendarCount = executedCalendar,
            executedSuggestCount = executedSuggest,
            executedEndCount = executedEnd,
        )
    }

    private companion object {
        const val TAG = "ChatTurnActionDispatcher"
    }
}
