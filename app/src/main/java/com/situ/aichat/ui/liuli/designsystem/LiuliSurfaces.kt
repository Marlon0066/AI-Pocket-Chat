package com.situ.aichat.ui.liuli.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalReduceMotion
import com.situ.aichat.ui.components.readSystemReduceMotion
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 琉璃的两个面修饰符（契约 FABLE5_THEME_LIULI_PROPOSAL.md §3.4 / §4.1 · 图纸 §4.4）。
 *
 * 与暖陶的分工：琉璃里**只有导航层是玻璃**（[com.situ.aichat.ui.liuli.glass.liuliGlass]），内容层的卡是
 * 实心纸面——所以这里的卡面**无影、无颗粒**，只有一道发丝，跟暖陶的 `appCardSurface`（软影 + 颗粒）不是一回事。
 */

/** 琉璃卡面：实心纸面 + 0.5dp 发丝，无影无颗粒（内容层不抢导航层玻璃的层次）。 */
fun Modifier.liuliCardSurface(shape: Shape = LiuliShapes.medium): Modifier = composed {
    val colors = AppTheme.colors
    this
        .clip(shape)
        .background(colors.surface.raised)
        .border(0.5.dp, colors.surface.stroke, shape)
}

/**
 * 琉璃按压反馈（灵感板 12 · 卷二 §4.2 轻量化 `ModifierNodeElement`）：
 * 缩 0.96 + `AppMotion.calmSpring()`，仅在首次按下时懒分配 `Animatable`，静止列表卡片零 `Animatable` / 零动画重绘。
 * 提亮另走 [liuliPressBrighten]，挂在调用方裁好形状之后；`rememberReduceMotion()` 或 `!enabled` 时不缩。
 */
internal fun Modifier.liuliPressable(
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
): Modifier = this.then(LiuliPressableElement(interactionSource, enabled))

private data class LiuliPressableElement(
    val interactionSource: MutableInteractionSource,
    val enabled: Boolean,
) : ModifierNodeElement<LiuliPressableNode>() {
    override fun create(): LiuliPressableNode = LiuliPressableNode(interactionSource, enabled)

    override fun update(node: LiuliPressableNode) {
        node.updateParams(interactionSource, enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liuliPressable"
        properties["enabled"] = enabled
    }
}

private class LiuliPressableNode(
    private var interactionSource: MutableInteractionSource,
    private var enabled: Boolean,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {

    private var scaleAnim: Animatable<Float, AnimationVector1D>? = null
    private var collectJob: Job? = null
    private var animJob: Job? = null
    private var pressedCount: Int = 0
    private var cachedReduceMotion: Boolean? = null

    private fun isReduceMotion(): Boolean {
        currentValueOf(LocalReduceMotion)?.let { return it }
        return cachedReduceMotion ?: readSystemReduceMotion(currentValueOf(LocalContext)).also {
            cachedReduceMotion = it
        }
    }

    private fun resetScaleToIdle() {
        animJob?.cancel()
        animJob = null
        pressedCount = 0
        if (scaleAnim != null) {
            scaleAnim = null
            if (isAttached) invalidateMeasurement()
        }
    }

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
        pressedCount = 0
        scaleAnim = null
        cachedReduceMotion = null
    }

    fun updateParams(newSource: MutableInteractionSource, newEnabled: Boolean) {
        val sourceChanged = interactionSource !== newSource
        val enabledChanged = enabled != newEnabled
        interactionSource = newSource
        enabled = newEnabled
        if (sourceChanged) {
            resetScaleToIdle()
            if (isAttached) startCollecting()
        }
        if (enabledChanged && !enabled) {
            resetScaleToIdle()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        pressedCount = 0
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                if (!isAttached) return@collect
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressedCount++
                        if (enabled && !isReduceMotion()) animateTo(0.96f)
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        pressedCount = (pressedCount - 1).coerceAtLeast(0)
                        if (pressedCount == 0 && scaleAnim != null) {
                            animateTo(1f)
                        }
                    }
                }
            }
        }
    }

    private fun animateTo(target: Float) {
        val newlyAllocated = scaleAnim == null
        val anim = scaleAnim ?: Animatable(1f).also { scaleAnim = it }
        if (newlyAllocated && isAttached) invalidateMeasurement()
        animJob?.cancel()
        animJob = coroutineScope.launch {
            anim.animateTo(target, animationSpec = AppMotion.calmSpring())
            if (target == 1f && pressedCount == 0 && scaleAnim === anim) {
                scaleAnim = null
                if (isAttached) invalidateMeasurement()
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val anim = scaleAnim
            if (anim == null) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    val s = anim.value
                    scaleX = s
                    scaleY = s
                }
            }
        }
    }
}

/**
 * 按压提亮（契约 §4.1·叠白 昼 6% / 夜 8%）：玻璃整片的亮度反馈，叠在**内容之上**；只在 180ms 量级的按压态出现，白 6% 叠深字
 * 只会让字略浅（`#111318` + 白 6% ≈ `#1F2126`，对玻璃合成底仍 >7:1），不破对比红线。[rememberReduceMotion] 时不亮。
 *
 * **必须挂在形状裁切之后**（`liuliGlass` / `clip` / `liuliAccentFill` 之后）：卷四复核 R1 抓到提亮原本画满整个触达框，
 * 圆钮 / 胶囊按下时形状外亮出一块方角（深色下明显）。
 */
internal fun Modifier.liuliPressBrighten(
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
): Modifier = composed {
    val dark = LocalIsDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val active = pressed && enabled && !reduceMotion
    this.drawWithContent {
        drawContent()
        if (active) drawRect(Color.White, alpha = if (dark) 0.08f else 0.06f)
    }
}
