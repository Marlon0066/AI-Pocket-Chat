package com.situ.aichat.ui.liuli.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.prompt.growth.AffectMoodTone
import com.situ.aichat.tts.EmotionType
import com.situ.aichat.ui.designsystem.AppColors
import com.situ.aichat.ui.designsystem.AppTheme

/**
 * 呼吸心情圈（契约 §5.1 灵感板 9 活头像第一层）：静环 2dp [ringColor]@0.9；动环 2dp 同色，2800ms 线性
 * scale 1→1.5 / alpha 0.6→0。[breathing] = false 时只画静环（减弱动画 / 调用方另有理由）。
 *
 * 2026-09-05 卷二C C6c **自 `LiuliChatTopBar` 只搬不改**抽出（原名 `LiuliBreathingRing`·private）：
 * 空会话引导 [LiuliEmptyHint] 要用同一枚圈，且必须与顶栏同源取色。像素零差由 `LiuliChatTopBarTest`
 * 全绿担保。唯一签名变化：减弱动画从件内自读改为调用方传 [breathing]（顶栏传
 * `!rememberReduceMotion()` = 原行为）。
 */
@Composable
internal fun LiuliMoodRing(
    ringColor: Color,
    size: Dp,
    breathing: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val progress: State<Float> = if (!breathing) {
        remember { mutableStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "liuliBreathRing").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(RING_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "liuliBreathRingPhase",
        )
    }
    Box(
        modifier = modifier
            .size(size)
            // 图纸 2026-11-29 §4.5 #4：独立 RenderNode 隔离 120Hz 呼吸环绘制，不连带失效顶栏玻璃容器。
            .graphicsLayer { clip = false }
            .drawBehind {
                val stroke = RING_WIDTH.toPx()
                val staticRadius = (this.size.minDimension - stroke) / 2f
                drawCircle(color = ringColor, radius = staticRadius, alpha = RING_STATIC_ALPHA, style = Stroke(stroke))
                if (breathing) {
                    val t = progress.value
                    val scale = 1f + (RING_MAX_SCALE - 1f) * t
                    drawCircle(
                        color = ringColor,
                        radius = staticRadius * scale,
                        alpha = RING_PULSE_ALPHA * (1f - t),
                        style = Stroke(stroke),
                    )
                }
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

/** 呼吸环落值（图纸 §9 ② 锁：2800ms · scale 1→1.5 · alpha .6→0）。 */
private const val RING_CYCLE_MS = 2800
private const val RING_MAX_SCALE = 1.5f
private const val RING_STATIC_ALPHA = 0.9f
private const val RING_PULSE_ALPHA = 0.6f
private val RING_WIDTH = 2.dp
