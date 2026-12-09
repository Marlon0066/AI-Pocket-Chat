package com.situ.aichat.ui.contextlog.model

import androidx.annotation.StringRes
import com.situ.aichat.R
import com.situ.aichat.diagnostics.LlmFailureKind
import com.situ.aichat.diagnostics.LogSource

/**
 * 39 个 [LogSource] 的互斥 4 场景分组（6 + 14 + 9 + 10 = 39）。
 * 未知历史/未来来源归入 [WORLD_AND_SYSTEM] 兜底，保证趋势占比之和精确且不重不漏。
 */
enum class LogSceneGroup(
    @param:StringRes val labelRes: Int,
    val sources: Set<String>,
) {
    CHAT_AND_VOICE(
        labelRes = R.string.slog_trend_scene_chat,
        sources = setOf(
            LogSource.CHAT,
            LogSource.VOICE_CALL,
            LogSource.BUSY_REPLY,
            LogSource.RECOVERY_REPLY,
            LogSource.OFFLINE_AFTERGLOW,
            LogSource.IMAGE_UNDERSTANDING,
        ),
    ),
    MEMORY_AND_ANALYSIS(
        labelRes = R.string.slog_trend_scene_memory,
        sources = setOf(
            LogSource.MEMORY_SUMMARY,
            LogSource.STRUCTURED_MEMORY,
            LogSource.IN_SCENE_RECAP,
            LogSource.OFFLINE_MEETING_MEMORY,
            LogSource.OUR_DAYS,
            LogSource.GROWTH_ANALYSIS,
            LogSource.RELATIONSHIP_ANALYSIS,
            LogSource.MEETING_DETECTION,
            LogSource.OPEN_LOOP_SCAN,
            LogSource.OPEN_LOOP_MESSAGE,
            LogSource.PROMISE_RECONCILE,
            LogSource.PERSONA_COMPILE,
            LogSource.PERSONA_REVIEW,
            LogSource.AFFINITY_SENSE,
        ),
    ),
    CREATION_AND_LIFE(
        labelRes = R.string.slog_trend_scene_creation,
        sources = setOf(
            LogSource.MOMENT_POST,
            LogSource.MOMENT_COMMENT,
            LogSource.DIARY_GENERATION,
            LogSource.DIARY_COMMENT,
            LogSource.PET_DIARY,
            LogSource.STORY_GENERATION,
            LogSource.STORY_ARCHIVE,
            LogSource.PROACTIVE_GIFT,
            LogSource.GIFT_REACTION,
        ),
    ),
    WORLD_AND_SYSTEM(
        labelRes = R.string.slog_trend_scene_world,
        sources = setOf(
            LogSource.WORLD_BULLETIN,
            LogSource.WORLD_EAVESDROP,
            LogSource.WORLD_LORE,
            LogSource.WORLD_FIRST_MEET,
            LogSource.SCHEDULE_GENERATION,
            LogSource.SCHEDULE_WEATHER_ADJUST,
            LogSource.NOTIFICATION_TEMPLATE,
            LogSource.DYNAMIC_NOTIFICATION,
            LogSource.SALARY_INFERENCE,
            LogSource.RED_PACKET_DECISION,
        ),
    );

    companion object {
        fun ofSource(source: String): LogSceneGroup =
            entries.firstOrNull { source in it.sources } ?: WORLD_AND_SYSTEM
    }
}

/** 38 来源 / 6 工具 / 8 失败类型的生活化双语文案单源映射。 */
object LogFriendlyCopy {

    private val SOURCE_LABELS: Map<String, Int> = mapOf(
        LogSource.CHAT to R.string.slog_src_chat,
        LogSource.VOICE_CALL to R.string.slog_src_voice_call,
        LogSource.BUSY_REPLY to R.string.slog_src_busy_reply,
        LogSource.RECOVERY_REPLY to R.string.slog_src_recovery_reply,
        LogSource.OFFLINE_AFTERGLOW to R.string.slog_src_offline_afterglow,
        LogSource.IMAGE_UNDERSTANDING to R.string.slog_src_image_understanding,
        LogSource.MEMORY_SUMMARY to R.string.slog_src_memory_summary,
        LogSource.STRUCTURED_MEMORY to R.string.slog_src_structured_memory,
        LogSource.IN_SCENE_RECAP to R.string.slog_src_in_scene_recap,
        LogSource.OFFLINE_MEETING_MEMORY to R.string.slog_src_offline_meeting_memory,
        LogSource.OUR_DAYS to R.string.slog_src_our_days,
        LogSource.GROWTH_ANALYSIS to R.string.slog_src_growth_analysis,
        LogSource.RELATIONSHIP_ANALYSIS to R.string.slog_src_relationship_analysis,
        LogSource.MEETING_DETECTION to R.string.slog_src_meeting_detection,
        LogSource.OPEN_LOOP_SCAN to R.string.slog_src_open_loop_scan,
        LogSource.OPEN_LOOP_MESSAGE to R.string.slog_src_open_loop_message,
        LogSource.PROMISE_RECONCILE to R.string.slog_src_promise_reconcile,
        LogSource.PERSONA_COMPILE to R.string.slog_src_persona_compile,
        LogSource.PERSONA_REVIEW to R.string.slog_src_persona_review,
        LogSource.AFFINITY_SENSE to R.string.slog_src_affinity_sense,
        LogSource.MOMENT_POST to R.string.slog_src_moment_post,
        LogSource.MOMENT_COMMENT to R.string.slog_src_moment_comment,
        LogSource.DIARY_GENERATION to R.string.slog_src_diary_generation,
        LogSource.DIARY_COMMENT to R.string.slog_src_diary_comment,
        LogSource.PET_DIARY to R.string.slog_src_pet_diary,
        LogSource.STORY_GENERATION to R.string.slog_src_story_generation,
        LogSource.STORY_ARCHIVE to R.string.slog_src_story_archive,
        LogSource.PROACTIVE_GIFT to R.string.slog_src_proactive_gift,
        LogSource.GIFT_REACTION to R.string.slog_src_gift_reaction,
        LogSource.WORLD_BULLETIN to R.string.slog_src_world_bulletin,
        LogSource.WORLD_EAVESDROP to R.string.slog_src_world_eavesdrop,
        LogSource.WORLD_LORE to R.string.slog_src_world_lore,
        LogSource.WORLD_FIRST_MEET to R.string.slog_src_world_first_meet,
        LogSource.SCHEDULE_GENERATION to R.string.slog_src_schedule_generation,
        LogSource.SCHEDULE_WEATHER_ADJUST to R.string.slog_src_schedule_weather_adjust,
        LogSource.NOTIFICATION_TEMPLATE to R.string.slog_src_notification_template,
        LogSource.DYNAMIC_NOTIFICATION to R.string.slog_src_dynamic_notification,
        LogSource.SALARY_INFERENCE to R.string.slog_src_salary_inference,
        LogSource.RED_PACKET_DECISION to R.string.slog_src_red_packet_decision,
    )

    private val TOOL_LABELS: Map<String, Int> = mapOf(
        "record_promise" to R.string.slog_tool_record_promise,
        "resolve_promise" to R.string.slog_tool_resolve_promise,
        "propose_future_meeting" to R.string.slog_tool_propose_meeting,
        "calendar_action" to R.string.slog_tool_calendar_action,
        "suggest_offline_meeting" to R.string.slog_tool_suggest_offline,
        "end_offline_meeting" to R.string.slog_tool_end_offline,
        "search_past_chat" to R.string.slog_tool_search_past_chat,
        "view_image" to R.string.slog_tool_view_image,
        "get_life_context" to R.string.slog_tool_get_life_context,
    )

    /** 38 个来源生活化名称；未知来源返回 `null`，由调用方回退原串。 */
    @StringRes
    fun sourceLabelRes(source: String): Int? = SOURCE_LABELS[source]

    /** 9 个聊天管线真实工具友好名；未知工具返回 `null`，由调用方原样展示。 */
    @StringRes
    fun toolLabelRes(toolName: String): Int? = TOOL_LABELS[toolName]

    /** 8 类失败温润标题（穷举 [LlmFailureKind]）。 */
    @StringRes
    fun failureHeadRes(kind: LlmFailureKind): Int = when (kind) {
        LlmFailureKind.TIMEOUT -> R.string.slog_fail_head_timeout
        LlmFailureKind.BAD_FORMAT -> R.string.slog_fail_head_bad_format
        LlmFailureKind.RATE_LIMITED -> R.string.slog_fail_head_rate_limited
        LlmFailureKind.CONTENT_BLOCKED -> R.string.slog_fail_head_content_blocked
        LlmFailureKind.INVALID_KEY -> R.string.slog_fail_head_invalid_key
        LlmFailureKind.INSUFFICIENT_BALANCE -> R.string.slog_fail_head_insufficient_balance
        LlmFailureKind.NETWORK -> R.string.slog_fail_head_network
        LlmFailureKind.OTHER -> R.string.slog_fail_head_other
    }

    /** 8 类失败温润恢复建议（穷举 [LlmFailureKind]）。 */
    @StringRes
    fun failureActionRes(kind: LlmFailureKind): Int = when (kind) {
        LlmFailureKind.TIMEOUT -> R.string.slog_fail_act_timeout
        LlmFailureKind.BAD_FORMAT -> R.string.slog_fail_act_bad_format
        LlmFailureKind.RATE_LIMITED -> R.string.slog_fail_act_rate_limited
        LlmFailureKind.CONTENT_BLOCKED -> R.string.slog_fail_act_content_blocked
        LlmFailureKind.INVALID_KEY -> R.string.slog_fail_act_invalid_key
        LlmFailureKind.INSUFFICIENT_BALANCE -> R.string.slog_fail_act_insufficient_balance
        LlmFailureKind.NETWORK -> R.string.slog_fail_act_network
        LlmFailureKind.OTHER -> R.string.slog_fail_act_other
    }
}
