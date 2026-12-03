package com.situ.aichat.ui.liuli.story

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.glass.liuliGlass
import com.situ.aichat.ui.story.StoryLiveInkDot
import com.situ.aichat.ui.story.StoryReadyChapter
import com.situ.aichat.ui.story.StoryReaderLayout
import com.situ.aichat.ui.theme.LocalIsDarkTheme

// 琉璃阅读器浮层件（故事重构卷二 §4.4）：
// 移除已退役的追更锁层、骨架条与阻塞进度卡，统一为「↓ 新内容」胶囊、「查看直播 · 去聊天」玻璃胶囊与「写好了 · 翻开」钮。

/** 章末各项的同一条宽度链（= 暖陶章末各项）。 */
internal val READER_ITEM_MODIFIER = Modifier
    .widthIn(max = StoryReaderLayout.maxContentWidth)
    .fillMaxWidth()
    .padding(horizontal = StoryReaderLayout.horizontalPadding)

/** 右下角「↓ 新内容」胶囊（卷二 §4.4：Prominent 渐变实底白字，视觉 36dp / 触达 48dp）。 */
@Composable
internal fun LiuliStoryNewContentPill(
    visible: Boolean,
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
        LiuliButton(
            onClick = onClick,
            style = LiuliButtonStyle.Prominent,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.heightIn(min = 36.dp),
        ) {
            Text(
                text = stringResource(R.string.story_stream_new_content),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 翻旧章期间中下玻璃胶囊：`liuliGlass(pill)` 内含脉冲点 + 「正在写第 N 章 · 查看直播 ›」 + 「去聊天」（卷二 §4.4）。 */
@Composable
internal fun LiuliStoryLiveStatusPill(
    chapterNumber: Int,
    onWatchLive: () -> Unit,
    onGoToChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalIsDarkTheme.current
    val onGlass = LiuliTheme.onGlass
    val goChatA11y = stringResource(R.string.story_reader_go_chat_a11y)
    Row(
        modifier = modifier
            .padding(horizontal = READER_DOCK_INSET_H)
            .liuliGlass(LiuliShapes.pill, dark)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onWatchLive),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StoryLiveInkDot(color = AppTheme.colors.accent.primary)
            Text(
                text = stringResource(R.string.story_stream_watch_live, chapterNumber),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = onGlass.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .width(0.5.dp)
                .height(16.dp)
                .background(LiuliMaterials.divider(dark)),
        )
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onGoToChat)
                .semantics { contentDescription = goChatA11y }
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.story_reader_go_chat),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = AppTheme.colors.accent.text,
                maxLines = 1,
            )
        }
    }
}

/** 写完后的「第 N 章写好了 · 翻开 ›」（翻看旧章期间写完时亮起，点了才翻到新章）。 */
@Composable
internal fun LiuliStoryReadyButton(ready: StoryReadyChapter, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    LiuliButton(onClick = onOpen, modifier = modifier, style = LiuliButtonStyle.Glass) {
        Text(stringResource(R.string.story_reader_chapter_ready, ready.chapterNumber))
    }
}
