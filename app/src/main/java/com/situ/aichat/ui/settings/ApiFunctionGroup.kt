package com.situ.aichat.ui.settings

import com.situ.aichat.data.model.ApiFunction

/**
 * AI 功能 3 大类快速分工分区（卷二 §3.3 锁定）。
 *
 * 三大类扁平化并集严格等于全部 15 项 [ApiFunction.entries]（无重无漏）。
 */
enum class ApiFunctionGroup(val functions: List<ApiFunction>) {
    CONVERSATION_AND_STORY(
        listOf(
            ApiFunction.CHAT,
            ApiFunction.VOICE_CALL,
            ApiFunction.STORY_CREATION,
            ApiFunction.PERSONA_COMPILE,
        ),
    ),
    BACKGROUND_AND_DAILY(
        listOf(
            ApiFunction.MEMORY_SUMMARY,
            ApiFunction.GROWTH_ANALYSIS,
            ApiFunction.RELATIONSHIP_ANALYSIS,
            ApiFunction.OUR_DAYS,
            ApiFunction.DIARY_GENERATION,
            ApiFunction.MOMENT_GENERATION,
            ApiFunction.SCHEDULE_GENERATION,
            ApiFunction.STORY_STRUCTURING,
            ApiFunction.NOTIFICATION_TEMPLATE,
            ApiFunction.WORLD,
        ),
    ),
    VISION(listOf(ApiFunction.IMAGE_UNDERSTANDING));
}

/** 某一大类当前的聚合指派状态。 */
sealed interface GroupAssignmentState {
    /** 组内全部子功能指向同一个配置；[configUuid] == null 表示全部跟随当前主力配置。 */
    data class Uniform(val configUuid: String?) : GroupAssignmentState

    /** 组内单项被分别指定了不同配置。 */
    data object Mixed : GroupAssignmentState
}

/**
 * 计算 [group] 当前的聚合指派态（纯函数）：
 * 指向已删除配置的悬空 uuid 自动按 null（跟随主力）归一；组内有效目标唯一则返回 [GroupAssignmentState.Uniform]，否则 [GroupAssignmentState.Mixed]。
 */
fun resolveGroupSelection(
    group: ApiFunctionGroup,
    assignments: Map<ApiFunction, String>,
    validConfigUuids: Set<String>,
): GroupAssignmentState {
    val distinctTargets = group.functions.map { fn ->
        val raw = assignments[fn]
        if (raw != null && raw in validConfigUuids) raw else null
    }.distinct()
    return if (distinctTargets.size == 1) {
        GroupAssignmentState.Uniform(distinctTargets.first())
    } else {
        GroupAssignmentState.Mixed
    }
}
