package com.situ.aichat.ui.story

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.ui.components.rememberReduceMotion

private const val LIVE_CURSOR_ID = "live_cursor"

/** 脉冲墨点单程时长（ms）：全周期 1100ms（单程 550ms Reverse，卷二 §4.3 锁定）。 */
internal const val LIVE_INK_DOT_HALF_CYCLE_MS = 550

/**
 * 极简纯纸本正文段落（故事重构卷二 §4.3 · 暖陶与琉璃双脸共用）。
 *
 * 严格零特效、零斜体（`FontStyle.Normal`）、零逐段浮现动画与 18fps 时钟；
 * 首段保留衬线粗体首字下沉，流式末段经 [InlineTextContent] 让脉冲墨点贴紧末字自然换行。
 */
@Composable
internal fun StoryProseParagraph(
    text: String,
    isFirstParagraph: Boolean,
    isDark: Boolean,
    typography: StoryReaderTypography,
    modifier: Modifier = Modifier,
    showLiveCursor: Boolean = false,
    cursorColor: Color = StoryReaderLayout.menuAccentColor(isDark),
) {
    val textColor = StoryReaderLayout.textColor(isDark)
    val fontSize = typography.bodySp.sp
    val lineHeight = StoryReaderLayout.lineHeight(fontSize)
    val paragraphModifier = modifier
        .fillMaxWidth()
        .padding(bottom = StoryReaderLayout.paragraphSpacing(typography))

    val inlineContent = if (showLiveCursor) {
        mapOf(
            LIVE_CURSOR_ID to InlineTextContent(
                placeholder = Placeholder(
                    width = 12.sp,
                    height = 12.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                ),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StoryLiveInkDot(color = cursorColor)
                }
            },
        )
    } else {
        emptyMap()
    }

    val annotated = buildAnnotatedString {
        if (isFirstParagraph && text.length > 1) {
            withStyle(
                SpanStyle(
                    fontSize = typography.dropCapSp.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Normal,
                ),
            ) {
                append(text.take(1))
            }
            append(text.drop(1))
        } else {
            append(text)
        }
        if (showLiveCursor) {
            appendInlineContent(LIVE_CURSOR_ID, "\u200B")
        }
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        color = textColor,
        fontSize = fontSize,
        fontFamily = FontFamily.Serif,
        fontStyle = FontStyle.Normal,
        lineHeight = lineHeight,
        textAlign = TextAlign.Start,
        modifier = paragraphModifier,
    )
}

/** 极简居中分隔线：42dp × 1dp + • (9sp) + 42dp × 1dp（卷二 §4.3 锁定）。 */
@Composable
internal fun StoryProseDivider(
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val ornament = StoryReaderLayout.ornamentColor(isDark)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 26.dp)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(42.dp).height(1.dp).background(ornament))
        Text("•", color = ornament, fontSize = 9.sp)
        Box(Modifier.width(42.dp).height(1.dp).background(ornament))
    }
}

/**
 * 脉冲墨点（卷二 §4.3 锁定）：6dp 实心圆；全周期 1100ms（单程 550ms FastOutSlowInEasing Reverse）
 * 在 alpha 1.0f ↔ 0.35f 间轻柔呼吸，开启「减弱动效」时恒定 0.85f。
 */
@Composable
internal fun StoryLiveInkDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    val animatedAlphaState = if (reduceMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "storyLiveInkDot")
        transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = LIVE_INK_DOT_HALF_CYCLE_MS, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "storyLiveInkAlpha",
        )
    }
    Box(
        modifier = modifier
            .size(6.dp)
            .graphicsLayer { this.alpha = animatedAlphaState?.value ?: 0.85f }
            .clip(CircleShape)
            .background(color),
    )
}

/** 直播准备态轻提示（仅 `isViewingLiveStream && liveBlocks.isEmpty()` 时显示在紧凑章头下方）。 */
@Composable
internal fun StoryLivePreparingHint(
    phaseLabel: String,
    isDark: Boolean,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StoryLiveInkDot(color = dotColor)
        Text(
            text = phaseLabel,
            fontSize = 14.sp,
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Normal,
            color = StoryReaderLayout.cardSecondaryTextColor(isDark),
        )
    }
}
