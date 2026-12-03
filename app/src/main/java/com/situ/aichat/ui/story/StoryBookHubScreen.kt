@file:OptIn(ExperimentalMaterial3Api::class)

package com.situ.aichat.ui.story

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import kotlinx.coroutines.launch

/** 头部副行进度（卷三精简：仅最新章号，无弧序号）。 */
internal data class StoryHubProgress(val chapterNumber: Int?)

internal fun storyHubProgress(story: StoryEntity): StoryHubProgress =
    StoryHubProgress(story.cachedLatestChapterNumber?.takeIf { story.cachedChapterCount > 0 })

/** 「继续阅读」显隐：一章都没有的书没得读（E1）。 */
internal fun storyHubShowContinue(story: StoryEntity): Boolean = story.cachedChapterCount > 0

/**
 * 随身剧组手账 / 书页（故事重构卷三 §4.1）：头部 + 双 Tab（故事总档 / 人物与设定）。
 */
@Composable
fun StoryBookHubScreen(
    onBack: () -> Unit,
    onStoryGone: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenField: (String) -> Unit,
    onOpenGlobalSettings: () -> Unit,
    viewModel: StorySettingsViewModel = hiltViewModel(),
) {
    val story by viewModel.story.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val roles by viewModel.roles.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val hasWorldBooks by viewModel.hasWorldBooks.collectAsStateWithLifecycle()
    val hasCreationConfig by viewModel.hasCreationConfig.collectAsStateWithLifecycle()
    val templateCount by viewModel.userTemplateCount.collectAsStateWithLifecycle()
    val embeddedChapterCount by viewModel.embeddedChapterCount.collectAsStateWithLifecycle()
    val consolidating by viewModel.consolidating.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    StoryBookHubEffects(viewModel, story, onStoryGone)

    val close = rememberStoryHubClose(viewModel, scope, onBack)
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }

    val listState = rememberLazyListState()
    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.story_hub_title),
                onBack = { close() },
                lifted = listState.canScrollBackward,
            )
        },
    ) { padding ->
        val s = story ?: return@Scaffold
        val d = draft
        Column(Modifier.fillMaxSize().padding(padding)) {
            StoryHubBookHeader(s) {
                AppButton(onClick = { scope.launch { viewModel.latestChapterId()?.let(onOpenChapter) } }, style = AppButtonStyle.Primary) {
                    Text(stringResource(R.string.story_hub_continue))
                }
            }
            AppSegmentedControl(
                options = listOf(0, 1),
                selected = tabIndex,
                onSelect = { tabIndex = it },
                modifier = Modifier.padding(horizontal = AppSpacing.screenGutter),
                label = { stringResource(storyHubTabLabelRes(it)) },
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = AppSpacing.screenGutter, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tabIndex == 0) {
                    storyHubArchiveItems(
                        story = s,
                        globalArchiveInterval = settings.sanitizedStoryArchiveInterval,
                        claudeCacheTtl = settings.storyClaudeCacheTtl,
                        embeddedChapterCount = embeddedChapterCount,
                        consolidating = consolidating,
                        isGenerating = isGenerating,
                        onOpenField = { field -> onOpenField(field.key) },
                        onConsolidate = { scope.launch { viewModel.consolidateMasterArchive() } },
                        onSetIntervalOverride = viewModel::setArchiveIntervalOverride,
                    )
                } else if (d != null) {
                    storyHubSettingsItems(
                        story = s,
                        draft = d,
                        roles = roles,
                        globals = storyHubGlobals(settings),
                        hasWorldBooks = hasWorldBooks,
                        templateCount = templateCount,
                        callbacks = storyHubSettingsCallbacks(viewModel, scope, hasCreationConfig, onOpenField, onOpenGlobalSettings, onBack),
                    )
                }
            }
        }
    }

    error?.let { msg ->
        AppDialog(
            onDismissRequest = viewModel::dismissError,
            title = stringResource(R.string.story_settings_save_failed),
            body = msg,
            confirmText = stringResource(R.string.action_confirm),
            onConfirm = viewModel::dismissError,
        )
    }
}

/** 头部：封面缩略 + 书名 + 状态/进度副行 + 「继续阅读」（空书不给这个钮）。 */
@Composable
internal fun StoryHubBookHeader(
    story: StoryEntity,
    modifier: Modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, top = 4.dp, bottom = 12.dp),
    continueButton: @Composable () -> Unit,
) {
    val c = AppTheme.colors
    val line = storyHubStatusLine(story)
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        StoryCover(
            coverColorScheme = story.coverColorScheme,
            title = story.title,
            storyId = story.id,
            modifier = Modifier.size(width = 56.dp, height = 76.dp),
            shape = RoundedCornerShape(10.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(story.title, style = AppTheme.typography.titleMedium, color = c.text.primary)
            Text(line, style = AppTheme.typography.secondary, color = c.text.secondary)
        }
        if (storyHubShowContinue(story)) continueButton()
    }
}
