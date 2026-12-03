package com.situ.aichat.ui.story

import com.situ.aichat.story.StoryStatus

/** 书架卡片快捷操作种类（故事重构卷三 §4.4：仅 4 态，无待选择）。 */
internal enum class StoryQuickAction { REGENERATE, GENERATING, CONTINUE_READING, READ_LATEST }

/** 书架卡长按菜单动作（故事重构卷三 §4.4：仅 3 态，无暂停/恢复）。 */
internal enum class StoryCardMenuAction { ARCHIVE, SETTINGS, DELETE }

/**
 * 书架卡片快捷操作与长按菜单的纯决策：
 * - 快捷操作优先级：生成失败 > 生成中 > 上次阅读 > 阅读最新 > 无；
 * - 长按菜单：生成中 / 已完结 / 未知 raw 只留「剧组手账 + 删除」，其余在读态含「完结归档」。
 */
internal object StoryCardLogic {

    fun quickAction(
        status: String,
        latestChapterNumber: Int?,
        lastReadChapterNumber: Int?,
    ): StoryQuickAction? = when {
        status == StoryStatus.GENERATION_FAILED -> StoryQuickAction.REGENERATE
        status == StoryStatus.GENERATING -> StoryQuickAction.GENERATING
        lastReadChapterNumber != null -> StoryQuickAction.CONTINUE_READING
        latestChapterNumber != null -> StoryQuickAction.READ_LATEST
        else -> null
    }

    fun menuActions(status: String): List<StoryCardMenuAction> = buildList {
        when (status) {
            StoryStatus.SERIALIZING,
            StoryStatus.PAUSED,
            StoryStatus.WAITING_CHOICE,
            StoryStatus.GENERATION_FAILED,
            -> add(StoryCardMenuAction.ARCHIVE)
            else -> Unit // GENERATING / COMPLETED / 未知 raw：只留查看手账与删除
        }
        add(StoryCardMenuAction.SETTINGS)
        add(StoryCardMenuAction.DELETE)
    }
}
