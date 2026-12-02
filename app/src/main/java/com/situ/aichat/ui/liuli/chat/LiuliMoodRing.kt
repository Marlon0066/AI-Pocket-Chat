package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.prompt.growth.AffectMoodTone
import com.situ.aichat.tts.EmotionType
import com.situ.aichat.ui.designsystem.AppColors
import com.situ.aichat.ui.designsystem.AppTheme

/**
 * 静态心情细环（2026-12-02 拍板去呼吸扩散动画，实现聊天页静止态 0 帧空转）：
 * 仅绘制围绕头像的 `2.dp` 闭合描边圆环（[ringColor]@0.9），顶栏（40dp / 头像 34dp）与
 * 空会话引导 [LiuliEmptyHint]（96dp / 头像 86dp）共用同一枚件与同源取色函数。
 */
@Composable
internal fun LiuliMoodRing(
    ringColor: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                val stroke = RING_WIDTH.toPx()
                val staticRadius = (this.size.minDimension - stroke) / 2f
                drawCircle(
                    color = ringColor,
                    radius = staticRadius,
                    alpha = RING_STATIC_ALPHA,
                    style = Stroke(stroke),
                )
            },
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}

/** 情绪场五色族 → 琉璃色族（1:1 穷举，零 else 兜底）。 */
internal fun liuliMoodFamilyOf(tone: AffectMoodTone): LiuliMoodFamily = when (tone) {
    AffectMoodTone.JOY -> LiuliMoodFamily.JOY
    AffectMoodTone.SHY -> LiuliMoodFamily.SHY
    AffectMoodTone.SAD -> LiuliMoodFamily.SAD
    AffectMoodTone.ANGER -> LiuliMoodFamily.ANGER
    AffectMoodTone.CALM -> LiuliMoodFamily.CALM
}

/** 心情圈取色纯函数：优先情绪场色族，null 时兼容老 fallbackEmoji，皆空回退 `accent.primary`。 */
internal fun liuliMoodRingColorFor(
    affectTone: AffectMoodTone?,
    fallbackEmoji: String,
    colors: AppColors,
): Color {
    val family = when {
        affectTone != null -> liuliMoodFamilyOf(affectTone)
        fallbackEmoji.isNotEmpty() -> liuliMoodFamily(EmotionType.from(fallbackEmoji))
        else -> return colors.accent.primary
    }
    return when (family) {
        LiuliMoodFamily.JOY -> colors.emotion.joy
        LiuliMoodFamily.SHY -> colors.emotion.shy
        LiuliMoodFamily.SAD -> colors.emotion.sad
        LiuliMoodFamily.ANGER -> colors.emotion.anger
        LiuliMoodFamily.CALM -> colors.emotion.calm
    }
}

/**
 * 心情圈取色（卷一升级）：优先由角色实时情绪场 [affectTone] 驱动，无场信号或成长关时兼容老 [fallbackEmoji]，
 * 皆空退 `accent.primary`。顶栏与空会话引导共用这一处，两处永不漂移。
 */
@Composable
internal fun liuliMoodRingColor(affectTone: AffectMoodTone?, fallbackEmoji: String): Color =
    liuliMoodRingColorFor(affectTone, fallbackEmoji, AppTheme.colors)

/** 兼容既有单参调用点（等价 `affectTone = null`）。 */
@Composable
internal fun liuliMoodRingColor(moodEmoji: String): Color =
    liuliMoodRingColor(affectTone = null, fallbackEmoji = moodEmoji)

/** 静态心情细环锁定落值（图纸 2026-12-02 §9 ① 锁：`RING_WIDTH = 2.dp`、`RING_STATIC_ALPHA = 0.9f`）。 */
private const val RING_STATIC_ALPHA = 0.9f
private val RING_WIDTH = 2.dp
