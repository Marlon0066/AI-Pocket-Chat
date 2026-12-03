package com.situ.aichat.ui.story

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTopBarAction

/**
 * 章节列表 = 时间线（卷三精简：去弧小节头、待选钮、解锁时钟与锁态，所有章节恒可点击进入阅读器）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryChapterListScreen(
    onBack: () -> Unit,
    onStoryGone: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: StoryChapterListViewModel = hiltViewModel(),
) {
    val story by viewModel.story.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val generatingPhase by viewModel.generatingPhase.collectAsStateWithLifecycle()
    val lastReadChapterId by viewModel.lastReadChapterId.collectAsStateWithLifecycle()
    val advancedFromChapterNumber by viewModel.advancedFromChapterNumber.collectAsStateWithLifecycle()

    StoryChapterListEffects(viewModel, onStoryGone)

    val listState = rememberLazyListState()
    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.story_chapter_nav_title),
                onBack = onBack,
                lifted = listState.canScrollBackward,
                actions = {
                    AppTopBarAction(
                        icon = Icons.Filled.Tune,
                        contentDescription = stringResource(R.string.story_menu_settings),
                        onClick = onOpenSettings,
                    )
                },
            )
        },
    ) { padding ->
        if (chapters.isEmpty()) {
            StoryChapterListEmptyState(generatingPhase, story?.status, Modifier.padding(padding)) {
                AppButton(onClick = viewModel::retryGeneration, style = AppButtonStyle.Primary) {
                    Text(stringResource(R.string.story_quick_regenerate))
                }
            }
        } else {
            val summary = storyChapterListSummary(chapters, lastReadChapterId, advancedFromChapterNumber)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = AppSpacing.screenGutter, vertical = 16.dp),
            ) {
                item(key = "header") { story?.let { StoryChapterBookHead(it, summary.lastReadNumber) } }
                item(key = "quick") { QuickActions(summary.resume, onOpenChapter) }
                itemsIndexed(summary.newestFirst, key = { _, c -> c.id }) { index, chapter ->
                    ChapterTimelineRow(
                        chapter = chapter,
                        isLatest = chapter.id == summary.latestId,
                        isLast = index == summary.newestFirst.lastIndex,
                        lastReadNumber = summary.lastReadNumber,
                        onClick = { onOpenChapter(chapter.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActions(
    resume: StoryChapterEntity?,
    onOpenChapter: (String) -> Unit,
) {
    if (resume == null) return
    Column(modifier = Modifier.padding(bottom = 24.dp)) {
        AppButton(
            onClick = { onOpenChapter(resume.id) },
            style = AppButtonStyle.Primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.story_quick_continue, resume.chapterNumber))
        }
    }
}

@Composable
private fun ChapterTimelineRow(
    chapter: StoryChapterEntity,
    isLatest: Boolean,
    isLast: Boolean,
    lastReadNumber: Int,
    onClick: () -> Unit,
) {
    val c = AppTheme.colors
    val kind = storyChapterNodeKind(chapter, lastReadNumber)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.width(23.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 2.dp)) { TimelineNode(kind) }
            if (!isLast) {
                Box(Modifier.padding(top = 2.dp).width(1.5.dp).weight(1f).background(c.surface.stroke))
            }
        }
        StoryChapterRowText(chapter, isLatest, Modifier.fillMaxWidth().padding(bottom = 22.dp))
    }
}
