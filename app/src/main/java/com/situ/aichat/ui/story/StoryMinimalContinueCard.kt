package com.situ.aichat.ui.story

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTextArea

private val CARD_OUTER_MODIFIER = Modifier
    .widthIn(max = StoryReaderLayout.maxContentWidth)
    .fillMaxWidth()
    .padding(horizontal = StoryReaderLayout.horizontalPadding)
    .padding(top = 32.dp, bottom = 12.dp)
private val CARD_SHAPE = RoundedCornerShape(20.dp)
private val PRIMARY_BUTTON_SHAPE = RoundedCornerShape(13.dp)

/** 暖陶极简章末推进区列表项（故事重构卷二 §4.6）：非完结末章显推进卡，完结末章显续篇卡。 */
internal fun LazyListScope.storyMinimalContinueItem(
    chapter: StoryChapterEntity?,
    isLatestChapter: Boolean,
    isGenerating: Boolean,
    storyStatus: String?,
    isDark: Boolean,
    canRewrite: Boolean,
    canViewPreviousDraft: Boolean,
    onContinue: (String) -> Unit,
    onRewrite: () -> Unit,
    onViewPreviousDraft: () -> Unit,
    onWriteEnding: () -> Unit,
    onContinueArc: () -> Unit,
) {
    val ch = chapter ?: return
    if (StoryMinimalContinueLogic.showContinueCard(true, isLatestChapter, isGenerating, storyStatus)) {
        item(key = "minimalContinue#${ch.id}") {
            StoryMinimalContinueCard(
                ch.id, ch.chapterNumber, isDark, canRewrite, canViewPreviousDraft,
                onContinue, onRewrite, onViewPreviousDraft, onWriteEnding, CARD_OUTER_MODIFIER,
            )
        }
    } else if (StoryMinimalContinueLogic.showCompletedCard(true, isLatestChapter, isGenerating, storyStatus)) {
        item(key = "minimalCompleted#${ch.id}") {
            StoryCompletedContinueCard(isDark, canViewPreviousDraft, onContinueArc, onViewPreviousDraft, CARD_OUTER_MODIFIER)
        }
    }
}

/** 暖陶极简章末推进卡：内联输入 + 1 步写下一章 + 3 枚副动作（重写本章 / 换回上一版 / 写大结局）。 */
@Composable
internal fun StoryMinimalContinueCard(
    chapterId: String,
    chapterNumber: Int,
    isDark: Boolean,
    canRewrite: Boolean,
    canViewPreviousDraft: Boolean,
    onContinue: (String) -> Unit,
    onRewrite: () -> Unit,
    onViewPreviousDraft: () -> Unit,
    onWriteEnding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAppHaptics.current
    var directionText by rememberSaveable(chapterId) { mutableStateOf("") }
    val nextNum = StoryMinimalContinueLogic.nextChapterNumber(chapterNumber)
    val secondaryColor = StoryReaderLayout.cardSecondaryTextColor(isDark)
    val accentColor = StoryReaderLayout.menuAccentColor(isDark)
    val borderColor = StoryReaderLayout.chromeBorderColor(isDark)

    Surface(
        shape = CARD_SHAPE,
        color = StoryReaderLayout.cardSurfaceColor(isDark),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp)) {
            StoryEndCardHeader(chapterNumber, secondaryColor)
            Spacer(Modifier.height(10.dp))
            AppTextArea(
                value = directionText,
                onValueChange = { directionText = it },
                placeholder = stringResource(R.string.story_end_card_placeholder),
                minHeight = 68.dp,
                maxLines = 5,
                containerColor = StoryReaderLayout.cardInputSurfaceColor(isDark),
                contentColor = StoryReaderLayout.textColor(isDark),
                placeholderColor = secondaryColor,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            WarmPrimaryButton(
                label = stringResource(StoryMinimalContinueLogic.primaryActionLabelRes(directionText), nextNum),
                isDark = isDark,
                onClick = { haptics.light(); val toSend = directionText; directionText = ""; onContinue(toSend) },
            )
            StoryEndCardDivider(borderColor)
            StoryEndSecondaryRow(
                canRewrite = canRewrite,
                canViewPreviousDraft = canViewPreviousDraft,
                secondaryColor = secondaryColor,
                prevDraftColor = accentColor,
                prevDraftBorder = accentColor.copy(alpha = 0.45f),
                onRewrite = onRewrite,
                onViewPreviousDraft = onViewPreviousDraft,
                onWriteEnding = onWriteEnding,
            )
        }
    }
}

/** 暖陶完结末章续篇卡（卷二 §4.6）。 */
@Composable
internal fun StoryCompletedContinueCard(
    isDark: Boolean,
    canViewPreviousDraft: Boolean,
    onContinueArc: () -> Unit,
    onViewPreviousDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAppHaptics.current
    val secondaryColor = StoryReaderLayout.cardSecondaryTextColor(isDark)
    val accentColor = StoryReaderLayout.menuAccentColor(isDark)
    val borderColor = StoryReaderLayout.chromeBorderColor(isDark)

    Surface(
        shape = CARD_SHAPE,
        color = StoryReaderLayout.cardSurfaceColor(isDark),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.story_end_completed_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = StoryReaderLayout.textColor(isDark), textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.story_end_completed_sub), fontSize = 12.5.sp, color = secondaryColor, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            WarmPrimaryButton(stringResource(R.string.story_reader_continue_arc), isDark) { haptics.light(); onContinueArc() }
            if (canViewPreviousDraft) {
                StoryEndCardDivider(borderColor)
                StoryEndSecondaryAction(stringResource(R.string.story_prev_draft_title), accentColor, Icons.Filled.History, borderColor = accentColor.copy(alpha = 0.45f), onClick = onViewPreviousDraft)
            }
        }
    }
}

@Composable
private fun WarmPrimaryButton(label: String, isDark: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = PRIMARY_BUTTON_SHAPE,
        color = StoryReaderLayout.menuAccentColor(isDark),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = StoryReaderLayout.onAccentTextColor(isDark), textAlign = TextAlign.Center)
        }
    }
}

/** 暖陶与琉璃共用的极简章末卡顶行、分隔线与副动作行。 */
@Composable
internal fun StoryEndCardHeader(chapterNumber: Int, secondaryColor: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.story_end_card_title), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = secondaryColor)
        Text(stringResource(R.string.story_end_card_finished, chapterNumber), fontSize = 12.sp, color = secondaryColor)
    }
}

@Composable
internal fun StoryEndCardDivider(borderColor: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp).height(0.5.dp).background(borderColor))
}

@Composable
internal fun StoryEndSecondaryRow(
    canRewrite: Boolean,
    canViewPreviousDraft: Boolean,
    secondaryColor: Color,
    prevDraftColor: Color,
    prevDraftBorder: Color,
    onRewrite: () -> Unit,
    onViewPreviousDraft: () -> Unit,
    onWriteEnding: () -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (canRewrite) StoryEndSecondaryAction(stringResource(R.string.story_rewrite_title), secondaryColor, AppActionIcons.Refresh, onClick = onRewrite)
        if (canViewPreviousDraft) StoryEndSecondaryAction(stringResource(R.string.story_prev_draft_title), prevDraftColor, Icons.Filled.History, borderColor = prevDraftBorder, onClick = onViewPreviousDraft)
        StoryEndSecondaryAction(stringResource(R.string.story_end_action_ending), secondaryColor, leadingGlyph = "✦", onClick = onWriteEnding)
    }
}

@Composable
internal fun StoryEndSecondaryAction(
    label: String,
    color: Color,
    icon: ImageVector? = null,
    leadingGlyph: String? = null,
    borderColor: Color? = null,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(50)
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            modifier = if (borderColor != null) {
                Modifier.clip(pillShape).border(1.dp, borderColor, pillShape).padding(horizontal = 10.dp, vertical = 6.dp)
            } else {
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
            else if (leadingGlyph != null) Text(leadingGlyph, fontSize = 12.sp, color = color, modifier = Modifier.clearAndSetSemantics {})
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = color)
        }
    }
}
