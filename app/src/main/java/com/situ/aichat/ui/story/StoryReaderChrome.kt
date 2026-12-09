package com.situ.aichat.ui.story

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.story.storyCleanTitle
import com.situ.aichat.story.storyNumberToChinese
import com.situ.aichat.ui.components.rememberReduceMotion

// 故事阅读器的紧凑纸本章头、暖陶底部翻页胶囊与流式悬浮胶囊（故事重构卷二 §4.2 / §4.4）。

/** 紧凑纸本章头（暖陶与琉璃双脸共用·支持落库章与流式直播态，卷二 §4.2 锁定）。 */
@Composable
internal fun ChapterCover(
    chapter: StoryChapterEntity?,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    isLiveStreaming: Boolean = false,
    liveChapterNumber: Int? = null,
    liveTitle: String? = null,
    liveAccentColor: Color = StoryReaderLayout.menuAccentColor(isDark),
    onGoToChat: (() -> Unit)? = null,
) {
    val titleColor = StoryReaderLayout.textColor(isDark)
    val secondary = StoryReaderLayout.secondaryTextColor(isDark)
    val ornament = StoryReaderLayout.ornamentColor(isDark)
    val resolvedLiveNum = liveChapterNumber ?: chapter?.chapterNumber ?: 1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isLiveStreaming) {
            // Polite liveRegion 仅挂在稳定的直播章号徽标上，不挂高频流式正文与 phaseLabel。
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StoryLiveInkDot(color = liveAccentColor)
                Text(
                    text = stringResource(R.string.story_stream_writing_live, resolvedLiveNum),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = liveAccentColor,
                )
            }
        } else {
            chapter?.let {
                Text(
                    text = stringResource(R.string.story_reader_cover_chapter, storyNumberToChinese(it.chapterNumber)),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Normal,
                    letterSpacing = 3.5.sp,
                    color = secondary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val displayTitle = if (isLiveStreaming) {
            liveTitle?.takeIf { it.isNotBlank() }?.let(::storyCleanTitle)
                ?: stringResource(R.string.story_reader_generating, resolvedLiveNum)
        } else if (chapter == null) {
            ""
        } else {
            storyCleanTitle(chapter.title.ifBlank { stringResource(R.string.story_reader_untitled) })
        }
        Text(
            text = displayTitle,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Normal,
            lineHeight = 33.sp,
            color = titleColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .width(36.dp)
                .height(1.dp)
                .background(ornament)
                .clearAndSetSemantics {},
        )
        if (isLiveStreaming && onGoToChat != null) {
            Spacer(Modifier.height(10.dp))
            val goChatA11y = stringResource(R.string.story_reader_go_chat_a11y)
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onGoToChat)
                    .semantics { contentDescription = goChatA11y }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.story_reader_go_chat),
                    fontSize = 12.sp,
                    color = StoryReaderLayout.cardSecondaryTextColor(isDark),
                )
            }
        }
    }
}

// ── 暖陶底部翻页胶囊 ──

@Composable
internal fun BottomCapsule(
    hasPrev: Boolean,
    hasNext: Boolean,
    showContinueArc: Boolean,
    progressPercent: Int,
    remainingMinutes: Int,
    visible: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onContinueArc: () -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduceMotion) fadeIn(tween(250)) else fadeIn(tween(250)) + slideInVertically(tween(300, easing = EaseOut)) { it / 3 },
        exit = fadeOut(tween(250)),
    ) {
        val capsuleContent = StoryReaderLayout.textColor(isDark)
        val capsuleScrim = StoryReaderLayout.islandScrimColor(isDark)
        val capsuleBorder = StoryReaderLayout.chromeBorderColor(isDark)
        val fillColor = StoryReaderLayout.menuAccentColor(isDark).copy(alpha = if (isDark) 0.20f else 0.15f)
        val fillFraction by animateFloatAsState(
            progressPercent.coerceIn(0, 100) / 100f,
            tween(400, easing = EaseOut),
            label = "capsuleFillFraction",
        )
        Surface(
            modifier = Modifier.padding(bottom = 16.dp),
            shape = RoundedCornerShape(50),
            color = capsuleScrim,
            border = BorderStroke(0.75.dp, capsuleBorder),
        ) {
            Row(
                modifier = Modifier
                    .drawBehind { drawRect(fillColor, size = Size(size.width * fillFraction, size.height)) }
                    .height(StoryReaderLayout.islandHeight)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                com.situ.aichat.ui.designsystem.AppIconButton(
                    icon = com.situ.aichat.ui.designsystem.AppActionIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.story_reader_prev),
                    onClick = onPrev,
                    enabled = hasPrev,
                    tint = capsuleContent,
                    iconSize = 20.dp,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    storyReaderProgressLabel(progressPercent, remainingMinutes),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = capsuleContent.copy(alpha = 0.78f),
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                if (showContinueArc) {
                    TextButton(
                        onClick = onContinueArc,
                        colors = ButtonDefaults.textButtonColors(contentColor = capsuleContent),
                    ) { Text(stringResource(R.string.story_reader_continue_arc), fontWeight = FontWeight.Bold) }
                } else {
                    com.situ.aichat.ui.designsystem.AppIconButton(
                        icon = com.situ.aichat.ui.designsystem.AppActionIcons.ChevronRight,
                        contentDescription = stringResource(R.string.story_reader_next),
                        onClick = onNext,
                        enabled = hasNext,
                        tint = capsuleContent,
                        iconSize = 20.dp,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        }
    }
}

/** 进度胶囊文案：仍有剩余分钟 → 「62% · 还剩 3 分钟」；读到末尾 → 只「100%」。 */
@Composable
internal fun storyReaderProgressLabel(percent: Int, remainingMinutes: Int): String =
    if (remainingMinutes > 0) stringResource(R.string.story_reader_progress_time, percent, remainingMinutes)
    else stringResource(R.string.story_reader_progress_pct, percent)

// ── 暖陶流式直出与翻旧章悬浮胶囊（卷二 §4.4）──

/** 右下角「↓ 新内容」胶囊（视觉 36dp / 触达 48dp，底 menuAccentColor + 字 onAccentTextColor）。 */
@Composable
internal fun StoryNewContentPill(
    visible: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(if (reduceMotion) 0 else 180)),
        exit = fadeOut(tween(if (reduceMotion) 0 else 150)),
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, interactionSource = null, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = StoryReaderLayout.menuAccentColor(isDark),
                shadowElevation = 4.dp,
                modifier = Modifier.height(36.dp),
            ) {
                Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.story_stream_new_content),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = StoryReaderLayout.onAccentTextColor(isDark),
                    )
                }
            }
        }
    }
}

/** 翻旧章期间中下浮出的「● 正在写第 N 章 · 查看直播 ›」胶囊（视觉 40dp / 触达 48dp）。 */
@Composable
internal fun StoryLiveStatusPill(
    chapterNumber: Int,
    isDark: Boolean,
    onWatchLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, interactionSource = null, indication = null, onClick = onWatchLive),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = StoryReaderLayout.islandScrimColor(isDark),
            border = BorderStroke(0.75.dp, StoryReaderLayout.chromeBorderColor(isDark)),
            shadowElevation = 4.dp,
            modifier = Modifier.height(40.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StoryLiveInkDot(color = StoryReaderLayout.menuAccentColor(isDark))
                Text(
                    text = stringResource(R.string.story_stream_watch_live, chapterNumber),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StoryReaderLayout.textColor(isDark),
                )
            }
        }
    }
}

/** 翻旧章期间写完浮出的「第 N 章写好了 · 翻开 ›」胶囊（视觉 40dp / 触达 48dp）。 */
@Composable
internal fun StoryReadyPill(
    ready: StoryReadyChapter,
    isDark: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, interactionSource = null, indication = null, onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = StoryReaderLayout.islandScrimColor(isDark),
            border = BorderStroke(0.75.dp, StoryReaderLayout.chromeBorderColor(isDark)),
            shadowElevation = 4.dp,
            modifier = Modifier.height(40.dp),
        ) {
            Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.story_reader_chapter_ready, ready.chapterNumber),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StoryReaderLayout.menuAccentColor(isDark),
                )
            }
        }
    }
}
