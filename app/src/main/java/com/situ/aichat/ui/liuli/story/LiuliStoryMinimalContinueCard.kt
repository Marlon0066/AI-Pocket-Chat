package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliField
import com.situ.aichat.ui.liuli.designsystem.liuliPaintedLens
import com.situ.aichat.ui.story.StoryEndCardDivider
import com.situ.aichat.ui.story.StoryEndCardHeader
import com.situ.aichat.ui.story.StoryEndSecondaryAction
import com.situ.aichat.ui.story.StoryEndSecondaryRow
import com.situ.aichat.ui.story.StoryMinimalContinueLogic
import com.situ.aichat.ui.story.StoryReaderLayout

private val LIULI_CARD_SHAPE = RoundedCornerShape(20.dp)

/**
 * 琉璃极简章末推进卡（故事重构卷二 §4.6）：
 * 内容层严守材质铁律只用 [liuliPaintedLens]（绝不用 `liuliGlass`）；内联 [LiuliField] + Prominent 主钮 + 3 枚副动作。
 */
@Composable
internal fun LiuliStoryMinimalContinueCard(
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
    var directionText by rememberSaveable(chapterId) { mutableStateOf("") }
    val nextNum = StoryMinimalContinueLogic.nextChapterNumber(chapterNumber)
    val secondaryColor = StoryReaderLayout.cardSecondaryTextColor(isDark)
    val borderColor = StoryReaderLayout.chromeBorderColor(isDark)
    val accent = AppTheme.colors.accent

    Column(
        modifier = modifier
            .liuliPaintedLens(LIULI_CARD_SHAPE, isDark)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        StoryEndCardHeader(chapterNumber, secondaryColor)
        Spacer(Modifier.height(10.dp))
        LiuliField(
            value = directionText,
            onValueChange = { directionText = it },
            placeholder = stringResource(R.string.story_end_card_placeholder),
            singleLine = false,
            minHeight = 68.dp,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        LiuliButton(
            onClick = { val toSend = directionText; directionText = ""; onContinue(toSend) },
            style = LiuliButtonStyle.Prominent,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(
                text = stringResource(StoryMinimalContinueLogic.primaryActionLabelRes(directionText), nextNum),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        StoryEndCardDivider(borderColor)
        StoryEndSecondaryRow(
            canRewrite = canRewrite,
            canViewPreviousDraft = canViewPreviousDraft,
            secondaryColor = secondaryColor,
            prevDraftColor = accent.text,
            prevDraftBorder = accent.primary.copy(alpha = 0.45f),
            onRewrite = onRewrite,
            onViewPreviousDraft = onViewPreviousDraft,
            onWriteEnding = onWriteEnding,
        )
    }
}

/** 琉璃完结末章续篇卡（卷二 §4.6）。 */
@Composable
internal fun LiuliStoryCompletedContinueCard(
    isDark: Boolean,
    canViewPreviousDraft: Boolean,
    onContinueArc: () -> Unit,
    onViewPreviousDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val secondaryColor = StoryReaderLayout.cardSecondaryTextColor(isDark)
    val borderColor = StoryReaderLayout.chromeBorderColor(isDark)
    val accent = AppTheme.colors.accent

    Column(
        modifier = modifier
            .liuliPaintedLens(LIULI_CARD_SHAPE, isDark)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.story_end_completed_title),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = StoryReaderLayout.textColor(isDark),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.story_end_completed_sub),
            fontSize = 12.5.sp,
            color = secondaryColor,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        LiuliButton(
            onClick = onContinueArc,
            style = LiuliButtonStyle.Prominent,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(
                text = stringResource(R.string.story_reader_continue_arc),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        if (canViewPreviousDraft) {
            StoryEndCardDivider(borderColor)
            StoryEndSecondaryAction(
                label = stringResource(R.string.story_prev_draft_title),
                color = accent.text,
                icon = Icons.Filled.History,
                borderColor = accent.primary.copy(alpha = 0.45f),
                onClick = onViewPreviousDraft,
            )
        }
    }
}
