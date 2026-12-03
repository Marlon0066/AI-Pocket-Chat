package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageCircleAction
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.story.StoryChapterBookHead
import com.situ.aichat.ui.story.StoryChapterListEffects
import com.situ.aichat.ui.story.StoryChapterListEmptyState
import com.situ.aichat.ui.story.StoryChapterListViewModel
import com.situ.aichat.ui.story.StoryChapterNodeKind
import com.situ.aichat.ui.story.StoryChapterRowText
import com.situ.aichat.ui.story.TimelineNode
import com.situ.aichat.ui.story.storyChapterListSummary
import com.situ.aichat.ui.story.storyChapterNodeKind
import com.situ.aichat.ui.theme.LocalIsDarkTheme

private val CHAPTER_CARD_PAD_H = LiuliPageGeometry.groupPadH
private val CHAPTER_CARD_PAD_V = 12.dp
private val CHAPTER_CARD_GAP = 12.dp
private val CHAPTER_NODE_TOP = 2.dp + CHAPTER_CARD_PAD_V
private val CHAPTER_AXIS = 23.dp
private val CHAPTER_AXIS_GAP = 12.dp
private val CHAPTER_LINE = 1.5.dp
private val CHAPTER_DOT = 11.dp
private val CHAPTER_HALO = 17.dp
private const val CHAPTER_HALO_ALPHA = 0.15f
private const val CHAPTER_LINE_TOP_ALPHA = 0.35f
private const val CHAPTER_LINE_BOTTOM_ALPHA = 0.08f
private val QUICK_BOTTOM = 24.dp

/** 已读紫光点的测试标记（生产期零影响）。 */
internal const val LIULI_CHAPTER_DOT_TAG = "liuliChapterDot"

/**
 * 琉璃章节列表（卷三精简：去弧小节头、待选钮、解锁时钟与锁态，所有章节恒可点击进入阅读器）。
 */
@Composable
internal fun LiuliStoryChapterListScreen(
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
    LiuliStoryChapterListPage(
        story, chapters, generatingPhase, lastReadChapterId, advancedFromChapterNumber,
        onBack, onOpenChapter, onOpenSettings, onRetry = viewModel::retryGeneration,
    )
}

/** 无 VM 的章节页（测试直接驱动它）。 */
@Composable
internal fun LiuliStoryChapterListPage(
    story: StoryEntity?,
    chapters: List<StoryChapterEntity>,
    generatingPhase: String?,
    lastReadChapterId: String?,
    advancedFromChapterNumber: Int?,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
) {
    LiuliPage(
        title = stringResource(R.string.story_chapter_nav_title),
        onBack = onBack,
        collapsed = true,
        actions = {
            LiuliPageCircleAction(onClick = onOpenSettings, contentDescription = stringResource(R.string.story_menu_settings), icon = Icons.Filled.Tune)
        },
    ) {
        if (chapters.isEmpty()) {
            StoryChapterListEmptyState(generatingPhase, story?.status, Modifier.padding(top = LiuliPageGeometry.navRow + LiuliPageGeometry.titleGap)) {
                LiuliButton(onClick = onRetry, style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.story_quick_regenerate)) }
            }
        } else {
            val summary = storyChapterListSummary(chapters, lastReadChapterId, advancedFromChapterNumber)
            val dark = LocalIsDarkTheme.current
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val gutter = LiuliPageGeometry.gutter
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize().contentMaxWidth(),
                contentPadding = PaddingValues(gutter, LiuliPageGeometry.navRow + LiuliPageGeometry.titleGap, gutter, navBarBottom + LiuliPageGeometry.pageBottom),
            ) {
                item(key = "header") { story?.let { StoryChapterBookHead(it, summary.lastReadNumber, surface = Modifier.liuliStoryCard(dark)) } }
                item(key = "quick") { LiuliChapterQuickActions(summary.resume, onOpenChapter) }
                itemsIndexed(summary.newestFirst, key = { _, c -> c.id }) { index, chapter ->
                    LiuliChapterTimelineRow(
                        chapter = chapter,
                        isLatest = chapter.id == summary.latestId,
                        isLast = index == summary.newestFirst.lastIndex,
                        lastReadNumber = summary.lastReadNumber,
                        dark = dark,
                        onClick = { onOpenChapter(chapter.id) },
                    )
                }
            }
        }
    }
}

/** 快捷操作：单主钮「继续阅读第 N 章」。 */
@Composable
private fun LiuliChapterQuickActions(resume: StoryChapterEntity?, onOpenChapter: (String) -> Unit) {
    if (resume == null) return
    Column(Modifier.padding(bottom = QUICK_BOTTOM)) {
        LiuliButton(
            onClick = { onOpenChapter(resume.id) },
            style = LiuliButtonStyle.Prominent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.story_quick_continue, resume.chapterNumber))
        }
    }
}

/** 时间线一行：左轴节点 + 竖渐变线 + 右侧半透明章卡。 */
@Composable
private fun LiuliChapterTimelineRow(
    chapter: StoryChapterEntity,
    isLatest: Boolean,
    isLast: Boolean,
    lastReadNumber: Int,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val accent = AppTheme.colors.accent.primary
    val kind = storyChapterNodeKind(chapter, lastReadNumber)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CHAPTER_AXIS_GAP)) {
        Column(Modifier.width(CHAPTER_AXIS), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = CHAPTER_NODE_TOP)) { LiuliChapterNode(kind) }
            if (!isLast) {
                val line = Brush.verticalGradient(listOf(accent.copy(alpha = CHAPTER_LINE_TOP_ALPHA), accent.copy(alpha = CHAPTER_LINE_BOTTOM_ALPHA)))
                Box(Modifier.padding(top = 2.dp).width(CHAPTER_LINE).weight(1f).background(line))
            }
        }
        val card = Modifier.fillMaxWidth().padding(bottom = CHAPTER_CARD_GAP).liuliStoryCard(dark)
            .clickable(onClick = onClick)
            .padding(horizontal = CHAPTER_CARD_PAD_H, vertical = CHAPTER_CARD_PAD_V)
        StoryChapterRowText(chapter, isLatest, card)
    }
}

/** 节点：已读 = 紫光点（主色渐变实心 11 + 17 直径 15% 光晕）；未读复用暖陶 [TimelineNode]。 */
@Composable
private fun LiuliChapterNode(kind: StoryChapterNodeKind) {
    if (kind != StoryChapterNodeKind.DOT) {
        TimelineNode(kind)
        return
    }
    val accent = AppTheme.colors.accent.primary
    Box(Modifier.size(CHAPTER_AXIS), contentAlignment = Alignment.Center) {
        Box(Modifier.size(CHAPTER_HALO).clip(CircleShape).background(accent.copy(alpha = CHAPTER_HALO_ALPHA)))
        Box(Modifier.size(CHAPTER_DOT).clip(CircleShape).background(LiuliMaterials.accentBrush).testTag(LIULI_CHAPTER_DOT_TAG))
    }
}
