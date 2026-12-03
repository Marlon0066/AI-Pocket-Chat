package com.situ.aichat.story

/** 章节生成错误（message 即面向用户的失败提示文案）。 */
sealed class StoryGenerationError(message: String) : Exception(message) {
    object NoApiConfig : StoryGenerationError("未配置故事创作 API，无法生成章节。请在「功能 API 分配」中设置。")
    object EmptyResponse : StoryGenerationError("小说生成返回为空。")
    object InvalidResponse : StoryGenerationError("小说生成返回格式无效。")
    object JsonRepairFailed : StoryGenerationError("小说生成结果无法修复为合法 JSON。")
    object Timeout : StoryGenerationError("章节生成超时，请检查网络或 API 状态后重试。")

    /** 服务商拒答（[StoryRefusalDetector] 判定）：本章不落库，走既有失败路由用户手动重试。 */
    object RefusalDetected : StoryGenerationError(
        "服务商拒绝了这次生成，本章内容未保存。可点「重试」按原定走向再试一次；" +
            "若反复被拒，试试换个说法描述本章走向，或在「功能 API 分配」里换一个服务商。",
    )
}

/**
 * `StoryGenerationService` 的纯决策/派生逻辑（无 LLM/DB，100% 可单测）。
 *
 * 承载章节状态机 [decideStatus]、旧故事圣经回滚兼容 [rollbackBible]、结局章字数放大 [effectiveChapterLength]
 * 与手动续写状态转换 [decideContinue]。
 */
internal object StoryGenerationPolicy {

    /** 落库一章后故事状态的决策结果。 */
    data class StatusDecision(
        val status: String,
        val clearRequestedEnding: Boolean,
    )

    /**
     * 落库一章后决定故事状态（纯函数）：
     * 1. 用户请求结局（requestedEndingType≠null）→ completed 且清空结局请求字段；
     * 2. 本章有选择 → waitingChoice（v2 纯正文路径恒传 false）；
     * 3. 否则 → serializing。
     */
    fun decideStatus(
        requestedEndingType: String?,
        hasChoice: Boolean,
    ): StatusDecision {
        if (requestedEndingType != null) {
            return StatusDecision(StoryStatus.COMPLETED, clearRequestedEnding = true)
        }
        val status = if (hasChoice) StoryStatus.WAITING_CHOICE else StoryStatus.SERIALIZING
        return StatusDecision(status, clearRequestedEnding = false)
    }

    /** 重写老书最新章时回滚旧版故事圣经里本章追加的行（兼容老库数据）。 */
    fun rollbackBible(bible: String?, chapterNumber: Int): String? {
        if (bible == null) return null
        val rolePrefix = "第${chapterNumber}章角色："
        val threadPrefix = "第${chapterNumber}章伏笔："
        val cleaned = bible.split("\n")
            .filter { !it.startsWith(rolePrefix) && !it.startsWith(threadPrefix) }
            .joinToString("\n")
            .trim()
        return cleaned.ifEmpty { null }
    }

    /** 结局章字数加大 1.5 倍：请求结局时 ×1.5（向零截断），否则原值。 */
    fun effectiveChapterLength(chapterLengthPreference: Int, requestedEndingType: String?): Int =
        if (requestedEndingType != null) (chapterLengthPreference * 1.5).toInt() else chapterLengthPreference

    /** 手动续写故事的新状态（completed / paused → serializing，其余不变）。 */
    fun decideContinue(status: String): String = when (status) {
        StoryStatus.COMPLETED -> StoryStatus.SERIALIZING
        StoryStatus.PAUSED -> StoryStatus.SERIALIZING
        else -> status
    }
}
