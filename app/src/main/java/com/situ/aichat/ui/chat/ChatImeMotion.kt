package com.situ.aichat.ui.chat

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** 列表在当前帧的输入法布局定高与 GPU 纵向位移（纯值类型）。 */
internal data class ChatImeFrame(
    /** 应加进 LazyColumn contentPadding.bottom 的定高（px，不含导航栏）。动画期冻结，仅首/尾帧变一次。 */
    val settledImePx: Int,
    /** 应施于 LazyColumn 的 graphicsLayer.translationY（px，≤ 0f）。定态恒 0f。 */
    val listTranslationYPx: Float,
)

/**
 * 纯函数（锁定·图纸 2026-11-29 §3.2）：由实时/起点/终点 IME 高度（均已减导航栏且 ≥ 0）与列表底空隙计算零跳变 GPU 位移。
 *
 * - 定态（sourcePx == targetPx，含 API 29 与 Robolectric）：settledImePx = currentImePx, translationY = 0f；
 * - 动画态（上升 / 下降 / 折返 / 换高键盘）：settledImePx = min(sourcePx, targetPx)，
 *   delta = (currentImePx - settledImePx).coerceAtLeast(0)，
 *   effectiveShift = (delta - blankBelowNewestPx.coerceAtLeast(0)).coerceAtLeast(0)，
 *   translationY = -effectiveShift.toFloat()。
 *
 * 数学零跳变证明：
 * - 满屏或已上翻（blankBelowNewestPx == 0）：上升期 settled=0, translationY=-cur，落定帧 settled=target, translationY=0，差值 0px；
 * - 短列表（blankBelowNewestPx = B > 0）：cur ≤ B 时 translationY = 0（贴顶不动），cur > B 时平滑上推 (cur - B)，落定帧与 Arrangement.Top 重排结果完全重合（差值 0px）；
 * - 下降期首帧 settled 立即归 min(source, target) = 0 铺满顶区（无顶部露空），随后纯 GPU 下滑至 0。
 */
internal fun resolveChatImeFrame(
    currentImePx: Int,
    sourcePx: Int,
    targetPx: Int,
    blankBelowNewestPx: Int,
): ChatImeFrame {
    val cur = currentImePx.coerceAtLeast(0)
    val src = sourcePx.coerceAtLeast(0)
    val dst = targetPx.coerceAtLeast(0)
    if (src == dst) {
        return ChatImeFrame(settledImePx = cur, listTranslationYPx = 0f)
    }
    val settled = minOf(src, dst)
    val delta = (cur - settled).coerceAtLeast(0)
    val blank = blankBelowNewestPx.coerceAtLeast(0)
    val shift = (delta - blank).coerceAtLeast(0)
    return ChatImeFrame(settledImePx = settled, listTranslationYPx = -shift.toFloat())
}

/**
 * 依据列表「最近一次已完成布局的定高」计算当前帧应施加的 GPU 纵向位移（纯函数·T1 钉值）。
 *
 * 解决 `WindowInsetsAnimationCallback.onEnd` 在真实设备上早于 `LazyColumn` 重排到达时的单帧跳回/闪现：
 * - 落定竞态帧（`onEnd` 已到、`LazyColumn` 尚未重排）：`appliedSettledImePx` 仍为旧值 `0`，
 *   `delta = cur - 0 = cur > 0`，继续保持 `-(cur - blank)`，绝不提前归零；
 * - 重排完成同帧：`.layout` 立即回写 `appliedSettledImePx = cur`，`delta = 0`，当帧原子切回 `0f`；
 * - 下降竞态帧（键盘已回落、`LazyColumn` 尚未缩回底留白）：`delta < 0`，满屏态平滑下移 `-delta`，短列表贴顶保持 `0f`。
 */
internal fun resolveChatImeTranslationForApplied(
    currentImePx: Int,
    appliedSettledImePx: Int,
    blankBelowNewestPx: Int,
): Float {
    val cur = currentImePx.coerceAtLeast(0)
    val applied = appliedSettledImePx.coerceAtLeast(0)
    val blank = blankBelowNewestPx.coerceAtLeast(0)
    val delta = cur - applied
    return when {
        delta > 0 -> -((delta - blank).coerceAtLeast(0)).toFloat()
        delta < 0 -> if (blank == 0) (-delta).toFloat() else 0f
        else -> 0f
    }
}

/**
 * 双脸共用的输入法零重排 GPU 动画状态（图纸 2026-11-29 §3.2）：
 * - [imeAboveNavPx]：零对象分配纯减法，供输入栏、悬浮小窗、回底钮、Snackbar、沉浸菜单在 Placement / 布局 lambda 中读取；
 * - [settledImePxState]：动画中段（`source != target`）不读取实时 `ime`，发射次数为 0，彻底消除 `LazyColumn` 逐帧重排；
 * - [listTranslationY]：仅在 `LazyColumn` 的 `.graphicsLayer` 绘制相位读取，把键盘升降压进 RenderThread 矩阵变换；
 * - [recordAppliedSettledImePx]：在 `LazyColumn` 测量完成后同步已落位定高，根治 `onEnd` 与重排跨帧竞态导致的单帧下闪。
 */
@Stable
internal class ChatImeMotionState internal constructor(
    private val listState: LazyListState,
    private val imeBottomPx: (Density) -> Int,
    private val imeSourceBottomPx: (Density) -> Int,
    private val imeTargetBottomPx: (Density) -> Int,
    private val navBarBottomPx: (Density) -> Int,
    private val settledDensity: Density,
) {
    private var appliedSettledImePx by mutableIntStateOf(0)
    private var hasAppliedLayout: Boolean = false

    /** 零对象分配纯减法（不含导航栏，≥ 0）；禁止在组合期直接调用。 */
    fun imeAboveNavPx(density: Density): Int =
        (imeBottomPx(density) - navBarBottomPx(density)).coerceAtLeast(0)

    /**
     * 动画期冻结的定态 IME 高度（px，不含导航栏）。
     * `src != dst` 分支不触碰 [imeBottomPx]，因此键盘升降 25–30 帧中段绝不触发重组或 `LazyColumn` 重排。
     */
    val settledImePxState: State<Int> = derivedStateOf {
        val nav = navBarBottomPx(settledDensity)
        val src = (imeSourceBottomPx(settledDensity) - nav).coerceAtLeast(0)
        val dst = (imeTargetBottomPx(settledDensity) - nav).coerceAtLeast(0)
        if (src == dst) {
            (imeBottomPx(settledDensity) - nav).coerceAtLeast(0)
        } else {
            minOf(src, dst)
        }
    }

    /**
     * 输入法是否处于升降动画中（`source != target`，均已减导航栏且 ≥ 0）。
     * 绝不读取 [imeBottomPx]：上升/下降中段 25–30 帧发射 0 次，仅起止各翻转 1 次。
     * API 29 或 Robolectric 离散态下 `src == dst` 恒返回 `false`。
     */
    val isAnimatingState: State<Boolean> = derivedStateOf {
        val nav = navBarBottomPx(settledDensity)
        val src = (imeSourceBottomPx(settledDensity) - nav).coerceAtLeast(0)
        val dst = (imeTargetBottomPx(settledDensity) - nav).coerceAtLeast(0)
        src != dst
    }

    /** 在 `LazyColumn` 测量完成、绘制开始前的同帧布局阶段记录实际生效的 `settledImePx`（动画中段值不变 = 0 写）。 */
    fun recordAppliedSettledImePx(px: Int) {
        val clamped = px.coerceAtLeast(0)
        if (!hasAppliedLayout) hasAppliedLayout = true
        if (appliedSettledImePx != clamped) appliedSettledImePx = clamped
    }

    /** 仅在 `LazyColumn` 的 `.graphicsLayer { translationY = imeMotion.listTranslationY(this) }` 绘制相位调用。 */
    fun listTranslationY(density: Density): Float {
        val nav = navBarBottomPx(density)
        val cur = (imeBottomPx(density) - nav).coerceAtLeast(0)
        val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull()
        val blankBelowNewestPx = when {
            firstVisible == null -> Int.MAX_VALUE
            firstVisible.index > 0 -> 0
            else -> firstVisible.offset.coerceAtLeast(0)
        }
        if (hasAppliedLayout) {
            return resolveChatImeTranslationForApplied(
                currentImePx = cur,
                appliedSettledImePx = appliedSettledImePx,
                blankBelowNewestPx = blankBelowNewestPx,
            )
        }
        val src = (imeSourceBottomPx(density) - nav).coerceAtLeast(0)
        val dst = (imeTargetBottomPx(density) - nav).coerceAtLeast(0)
        return resolveChatImeFrame(
            currentImePx = cur,
            sourcePx = src,
            targetPx = dst,
            blankBelowNewestPx = blankBelowNewestPx,
        ).listTranslationYPx
    }
}

/**
 * 列表端输入法零重排 + 落定零闪跳修饰符（双脸共用）：
 * 外层 `.graphicsLayer` 在 Placement/Draw 期按实时 IME 与已生效定高之差施加 GPU 偏移，
 * 内层 `.layout` 在 `LazyColumn` 测量后同帧同步 [ChatImeMotionState.recordAppliedSettledImePx]。
 */
internal fun Modifier.chatImeListMotion(
    imeMotion: ChatImeMotionState?,
    settledImePx: Int,
): Modifier = if (imeMotion == null) {
    this
} else {
    this
        .graphicsLayer { translationY = imeMotion.listTranslationY(this) }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            imeMotion.recordAppliedSettledImePx(settledImePx)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberChatImeMotionState(listState: LazyListState): ChatImeMotionState {
    val ime = WindowInsets.ime
    val imeSource = WindowInsets.imeAnimationSource
    val imeTarget = WindowInsets.imeAnimationTarget
    val navBar = WindowInsets.navigationBars
    val density = LocalDensity.current
    return remember(listState, ime, imeSource, imeTarget, navBar, density) {
        ChatImeMotionState(
            listState = listState,
            imeBottomPx = { ime.getBottom(it) },
            imeSourceBottomPx = { imeSource.getBottom(it) },
            imeTargetBottomPx = { imeTarget.getBottom(it) },
            navBarBottomPx = { navBar.getBottom(it) },
            settledDensity = density,
        )
    }
}
