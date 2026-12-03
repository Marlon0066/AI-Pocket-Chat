package com.situ.aichat.ui.story

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CustomStoryPrompts
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryGlobalCraftValues
import com.situ.aichat.story.StoryStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 剧组手账进页事（两张脸共用）：Toast / 归档删除成功弹回 / 进过屏后书没了安全退出。 */
@Composable
internal fun StoryBookHubEffects(viewModel: StorySettingsViewModel, story: StoryEntity?, onStoryGone: () -> Unit) {
    StoryToastEvents(viewModel.toastEvents)
    LaunchedEffect(Unit) { viewModel.exitEvents.collect { onStoryGone() } }
    var loadedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(story) {
        if (story != null) loadedOnce = true else if (loadedOnce) onStoryGone()
    }
}

/** 关闭：落库草稿后返回（屏幕协程 await）；保存失败不返回。 */
@Composable
internal fun rememberStoryHubClose(viewModel: StorySettingsViewModel, scope: CoroutineScope, onBack: () -> Unit): () -> Unit {
    val close: () -> Unit = { scope.launch { if (viewModel.persist()) onBack() } }
    BackHandler { close() }
    return close
}

/** 头部副行：状态 → + 第 N 章（卷三精简：去弧序号）。 */
@Composable
internal fun storyHubStatusLine(story: StoryEntity): String {
    val progress = storyHubProgress(story)
    var line = stringResource(storyStatusDisplayNameRes(story.status))
    progress.chapterNumber?.let { line = stringResource(R.string.story_hub_progress_chapter, line, it) }
    return line
}

/** 双 Tab 文案（纯·T1）。 */
@StringRes
internal fun storyHubTabLabelRes(index: Int): Int = if (index == 0) R.string.story_hub_tab_archive else R.string.story_hub_tab_settings

/** 全局三值。 */
internal fun storyHubGlobals(settings: AppSettings): StoryGlobalCraftValues = StoryGlobalCraftValues(
    sceneBeats = settings.storySceneBeats,
    tasteProfile = settings.storyTasteProfile,
    bannedExpressions = settings.storyBannedExpressions,
)

/** 设定 Tab 回调表接线（两张脸共用）。 */
internal fun storyHubSettingsCallbacks(
    viewModel: StorySettingsViewModel,
    scope: CoroutineScope,
    hasCreationConfig: Boolean,
    onOpenField: (String) -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onBack: () -> Unit,
): StoryHubSettingsCallbacks = StoryHubSettingsCallbacks(
    onOpenField = { field -> onOpenField(field.key) },
    onOpenGlobalSettings = onOpenGlobalSettings,
    onUpdateDraft = viewModel::updateDraft,
    onSaveRole = viewModel::saveRole,
    onDeleteRole = viewModel::deleteRole,
    onDraftPersona = if (hasCreationConfig) viewModel::draftPersona else null,
    onWorldInfoChange = viewModel::setWorldInfoEnabled,
    onSaveTemplate = viewModel::saveAsTemplate,
    onArchive = viewModel::archiveStory,
    onDelete = viewModel::deleteStory,
    onContinue = { scope.launch { viewModel.persist(); viewModel.continueCompletedStory(); onBack() } },
    onRestart = { scope.launch { viewModel.persist(); viewModel.restartStory(); onBack() } },
)

/** 80/20 双层渐进披露 — 高频明面 4 项（§4.2 / §9① 锁定顺序）。 */
internal val storyHubPrimaryCraftFields: List<StoryEditableField> = listOf(
    StoryEditableField.PACING,
    StoryEditableField.BANNED_OVERRIDE,
    StoryEditableField.SCENE_BEATS,
    StoryEditableField.TASTE_PROFILE,
)

/** 80/20 双层渐进披露 — 低频折叠 3 项（§4.2 / §9① 锁定顺序）。 */
internal val storyHubAdvancedCraftFields: List<StoryEditableField> = listOf(
    StoryEditableField.WRITER_IDENTITY,
    StoryEditableField.GENRE_TECHNIQUES,
    StoryEditableField.WRITING_RULES,
)

/** 低频 3 项底层写作指令的已自定义计数（0..3）。 */
internal fun storyHubCustomizedAdvancedCount(story: StoryEntity, prompts: CustomStoryPrompts?): Int =
    storyHubAdvancedCraftFields.count { !it.currentValue(story, prompts).isNullOrBlank() }

/** 本书 prompts 解码缓存（多行共用同一份解码结果）。 */
@Composable
internal fun rememberStoryPrompts(story: StoryEntity): CustomStoryPrompts? =
    remember(story.customPromptsJson) { CustomStoryPrompts.decode(story.customPromptsJson) }

/** 仅完结书在卡外渲染「继续写 / 重新开始」两钮（卷三去除已暂停恢复钮）。 */
internal fun storyHubShowCompletedOps(story: StoryEntity): Boolean = story.status == StoryStatus.COMPLETED
