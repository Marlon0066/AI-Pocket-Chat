package com.situ.aichat.ui.liuli.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import com.situ.aichat.ui.components.AppHaptics
import kotlin.math.abs

/** 越界橡皮筋阻尼与液滴形变锁定常数（双脸底栏重构 §3.2 / §9）。 */
internal const val RUBBER_BAND_FACTOR = 0.18f
internal const val RUBBER_BAND_MAX = 0.08f
internal const val LENS_SWELL_X = 0.055f
internal const val LENS_SWELL_Y = 0.075f
internal const val VEL_STRETCH_X = 0.09f
internal const val VEL_SQUASH_Y = 0.04f
internal const val VEL_NORM_CAP = 12f
internal const val SCALE_X_MAX = 1.12f
internal const val SCALE_Y_MIN = 0.94f
internal const val SCALE_Y_MAX = 1.09f

/** 横滑手指横坐标 [xPx] 映射到目标槽位索引（纯函数·T1）。 */
internal fun tabSlotIndexForX(xPx: Float, railWidthPx: Float, tabCount: Int): Int {
    if (railWidthPx <= 0f || tabCount <= 0) return 0
    val slotWidth = railWidthPx / tabCount
    return (xPx / slotWidth).toInt().coerceIn(0, tabCount - 1)
}

/** 横滑连续槽分数坐标与越界橡皮筋阻尼（纯函数·T1）：内囊中心对准手指 `raw = (xPx / slotWidth) - 0.5f`。 */
internal fun tabDragFractionForX(xPx: Float, railWidthPx: Float, tabCount: Int): Float {
    if (railWidthPx <= 0f || tabCount <= 1) return 0f
    val slotWidth = railWidthPx / tabCount
    val raw = (xPx / slotWidth) - 0.5f
    val max = (tabCount - 1).toFloat()
    return when {
        raw < 0f -> (raw * RUBBER_BAND_FACTOR).coerceAtLeast(-RUBBER_BAND_MAX)
        raw > max -> max + ((raw - max) * RUBBER_BAND_FACTOR).coerceAtMost(RUBBER_BAND_MAX)
        else -> raw
    }
}

/** 唤醒态透镜微胀与速度耦合液滴形变缩放（纯函数·T1；[reduceMotion] 恒 `1f to 1f`）。 */
internal fun tabPillScaleForMotion(
    lensProgress: Float,
    velocitySlotsPerSec: Float,
    reduceMotion: Boolean,
): Pair<Float, Float> {
    if (reduceMotion) return 1f to 1f
    val lp = lensProgress.coerceIn(0f, 1f)
    val speed = (abs(velocitySlotsPerSec).coerceAtMost(VEL_NORM_CAP)) / VEL_NORM_CAP
    val sx = (1f + LENS_SWELL_X * lp + VEL_STRETCH_X * speed).coerceAtMost(SCALE_X_MAX)
    val sy = (1f + LENS_SWELL_Y * lp - VEL_SQUASH_Y * speed).coerceIn(SCALE_Y_MIN, SCALE_Y_MAX)
    return sx to sy
}

/** 速度指数平滑权重（抑制高刷触控 1ms 采样抖动引起的液滴宽度毛刺）。 */
private const val VEL_EMA_ALPHA = 0.4f

/** 横滑瞬时速度低通平滑（纯函数·T1）：先钳位至 ±[VEL_NORM_CAP] 再做 EMA 滤波。 */
internal fun smoothTabDragVelocity(prevSmoothed: Float, rawVelocity: Float): Float =
    prevSmoothed * (1f - VEL_EMA_ALPHA) + rawVelocity.coerceIn(-VEL_NORM_CAP, VEL_NORM_CAP) * VEL_EMA_ALPHA

/**
 * 底栏按住横滑切换 Tab 手势修饰符（§3.3 / PITFALLS §1d）：
 * 挂在静止同心内轨（无缩放 `graphicsLayer` 内），`pointerInput` 仅按几何与槽数建 key（不含选中索引）；
 * 按下不消费 down，仅越 `touchSlop` 且横向主导后才消费接管，跨槽微震、松手单次提交，垂滑让出、Cancel 必复位。
 */
@Composable
internal fun Modifier.liuliTabBarDragGesture(
    railWidthPx: Float,
    tabCount: Int,
    haptics: AppHaptics,
    onDragStart: (fraction: Float, hoverSlot: Int) -> Unit,
    onDragMove: (fraction: Float, hoverSlot: Int, velocitySlotsPerSec: Float) -> Unit,
    onDragCommit: (finalSlot: Int) -> Unit,
    onDragCancel: () -> Unit,
): Modifier {
    val latestHaptics by rememberUpdatedState(haptics)
    val latestOnStart by rememberUpdatedState(onDragStart)
    val latestOnMove by rememberUpdatedState(onDragMove)
    val latestOnCommit by rememberUpdatedState(onDragCommit)
    val latestOnCancel by rememberUpdatedState(onDragCancel)
    if (railWidthPx <= 0f || tabCount <= 1) return this

    return pointerInput(railWidthPx, tabCount) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pointerId = down.id
            var dragging = false
            var lastSlot = tabSlotIndexForX(down.position.x, railWidthPx, tabCount)
            var lastFraction = tabDragFractionForX(down.position.x, railWidthPx, tabCount)
            var lastTimeMs = down.uptimeMillis
            var smoothedVelocity = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || !change.pressed) {
                        if (dragging) {
                            // ACTION_CANCEL 经 Compose onCancelPointerInput 合成时 isInitiallyConsumed = true，
                            // 故仅用 changedToUp()（要求未消费）才能准确区分正常抬起与系统取消。
                            val isRelease = change != null && change.changedToUp()
                            dragging = false
                            if (isRelease) {
                                change.consume()
                                val finalSlot = tabSlotIndexForX(change.position.x, railWidthPx, tabCount)
                                if (finalSlot != lastSlot) latestHaptics.selection()
                                latestOnCommit(finalSlot)
                            } else {
                                latestOnCancel()
                            }
                        }
                        break
                    }
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    if (!dragging) {
                        if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) break
                        if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                            dragging = true
                            change.consume()
                            val slot = tabSlotIndexForX(change.position.x, railWidthPx, tabCount)
                            val frac = tabDragFractionForX(change.position.x, railWidthPx, tabCount)
                            if (slot != lastSlot) latestHaptics.selection()
                            lastSlot = slot; lastFraction = frac; lastTimeMs = change.uptimeMillis; smoothedVelocity = 0f
                            latestOnStart(frac, slot)
                        }
                    } else {
                        change.consume()
                        val slot = tabSlotIndexForX(change.position.x, railWidthPx, tabCount)
                        val frac = tabDragFractionForX(change.position.x, railWidthPx, tabCount)
                        val dtSec = ((change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)) / 1000f
                        smoothedVelocity = smoothTabDragVelocity(smoothedVelocity, (frac - lastFraction) / dtSec)
                        if (slot != lastSlot) latestHaptics.selection()
                        lastSlot = slot; lastFraction = frac; lastTimeMs = change.uptimeMillis
                        latestOnMove(frac, slot, smoothedVelocity)
                    }
                }
            } finally {
                if (dragging) { dragging = false; latestOnCancel() }
            }
        }
    }
}
