package com.situ.aichat.ui.story

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.story.StoryReadingProgressLogic
import com.situ.aichat.story.StoryStatus
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.appCardSurface

/** 章节页进页事（两张脸共用）：刷新阅读进度 + 已删书体面退回。 */
@Composable
internal fun StoryChapterListEffects(viewModel: StoryChapterListViewModel, onStoryGone: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.refreshReadingProgress() }
    val storyMissing by viewModel.storyMissing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(storyMissing) {
        if (storyMissing) {
            Toast.makeText(context, R.string.story_missing_toast, Toast.LENGTH_SHORT).show()
            onStoryGone()
        }
    }
}

/** 章节页派生量（卷三精简：去待选章与选择计数）。 */
internal data class StoryChapterListSummary(
    val resume: StoryChapterEntity?,
    val newestFirst: List<StoryChapterEntity>,
    val latestId: String?,
    val lastReadNumber: Int,
)

internal fun storyChapterListSummary(
    chapters: List<StoryChapterEntity>,
    lastReadChapterId: String?,
    advancedFromChapterNumber: Int?,
): StoryChapterListSummary = StoryChapterListSummary(
    resume = StoryReadingProgressLogic.preferredResumeChapter(chapters, lastReadChapterId, advancedFromChapterNumber),
    newestFirst = chapters.asReversed(),
    latestId = chapters.lastOrNull()?.id,
    lastReadNumber = chapters.firstOrNull { it.id == lastReadChapterId }?.chapterNumber ?: 0,
)

/** 时间线节点两态（卷三精简：已读实心 / 未读描边）。 */
internal enum class StoryChapterNodeKind { DOT, RING }

/** 节点判据：已读（章号 ≤ lastReadNumber）→ DOT，否则 → RING。 */
internal fun storyChapterNodeKind(chapter: StoryChapterEntity, lastReadNumber: Int): StoryChapterNodeKind =
    if (chapter.chapterNumber <= lastReadNumber) StoryChapterNodeKind.DOT else StoryChapterNodeKind.RING

/** 书头卡：小封面 + 书名 + 「连载状态 · 已读 N 话」。 */
@Composable
internal fun StoryChapterBookHead(
    story: StoryEntity,
    lastReadNumber: Int,
    modifier: Modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
    surface: Modifier = Modifier.appCardSurface(),
) {
    val c = AppTheme.colors
    Row(
        modifier = modifier
            .then(surface)
            .padding(13.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StoryCover(
            coverColorScheme = story.coverColorScheme,
            title = story.title,
            storyId = story.id,
            titleSizeSp = 8.5f,
            modifier = Modifier.size(width = 56.dp, height = 74.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(story.title, style = AppTheme.typography.titleSmall, color = c.text.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(
                    R.string.story_chapter_head_meta_v2,
                    stringResource(storyStatusDisplayNameRes(story.status)),
                    lastReadNumber,
                ),
                style = AppTheme.typography.secondary,
                color = c.text.secondary,
            )
        }
    }
}

/** 时间线一行的右侧章节文字（卷三精简：无锁态、无选择回显、无解锁倒计时）。 */
@Composable
internal fun StoryChapterRowText(chapter: StoryChapterEntity, isLatest: Boolean, modifier: Modifier) {
    val c = AppTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.story_chapter_ep, chapter.chapterNumber),
            style = AppTheme.typography.caption,
            color = c.text.tertiary,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(
                chapter.title,
                style = AppTheme.typography.label,
                color = c.text.primary,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isLatest) NewBadge()
        }
        chapter.teaser?.takeIf { it.isNotEmpty() }?.let { teaser ->
            Text(teaser, style = AppTheme.typography.secondary, color = c.text.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun TimelineNode(kind: StoryChapterNodeKind) {
    val c = AppTheme.colors
    Box(Modifier.size(23.dp), contentAlignment = Alignment.Center) {
        when (kind) {
            StoryChapterNodeKind.DOT -> Box(Modifier.size(11.dp).clip(CircleShape).background(c.accent.primary))
            StoryChapterNodeKind.RING -> Box(Modifier.size(11.dp).clip(CircleShape).background(c.surface.base).border(2.dp, c.text.tertiary, CircleShape))
        }
    }
}

@Composable
private fun NewBadge() {
    val c = AppTheme.colors
    Text(
        stringResource(R.string.story_chapter_new_badge),
        style = AppTheme.typography.caption,
        color = c.accent.text,
        modifier = Modifier
            .clip(AppTheme.shapes.full)
            .background(c.accent.container)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
internal fun StoryChapterListEmptyState(
    generatingPhase: String?,
    status: String?,
    modifier: Modifier = Modifier,
    retryAction: @Composable () -> Unit,
) {
    val c = AppTheme.colors
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            tint = c.text.tertiary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.story_empty_chapter_title), style = AppTheme.typography.titleSmall, color = c.text.primary)
        Spacer(Modifier.height(6.dp))
        val subtitle = generatingPhase ?: stringResource(
            if (status == StoryStatus.GENERATION_FAILED) R.string.story_empty_failed else R.string.story_empty_waiting,
        )
        Text(
            subtitle,
            style = AppTheme.typography.secondary,
            color = c.text.secondary,
            textAlign = TextAlign.Center,
        )
        if (status == StoryStatus.GENERATION_FAILED) {
            Spacer(Modifier.height(16.dp))
            retryAction()
        }
    }
}
