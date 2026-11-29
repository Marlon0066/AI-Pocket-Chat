package com.situ.aichat.ui.liuli.glass

import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.liuli.designsystem.LocalGlassTier
import dev.chrisbanes.haze.glass.GlassReducedMotionPolicy
import dev.chrisbanes.haze.glass.hazeGlassContainer

/**
 * 液态玻璃容器门控（纯函数·T1）：仅在「宿主在场 + 生效引擎为 Haze + 融合距离 > 0」时启用
 * Haze 2.1 `hazeGlassContainer`；毛玻璃档 / 只着色兜底 / 安卓 12 及以下 / 无宿主 / 融合距离为 0 一律返回 false。
 */
internal fun liuliContainerUsesHaze(
    hasHost: Boolean,
    engine: LiuliGlassEngine,
    mergeDistance: Dp,
    reduceMotion: Boolean = false,
): Boolean = !reduceMotion && hasHost && engine == LiuliGlassEngine.HAZE && mergeDistance > 0.dp

/**
 * 琉璃液态玻璃融合容器的**唯一入口**（Haze 2.1 卷一图纸 §3-2）：
 * - 满足 [liuliContainerUsesHaze] 时挂载 `hazeGlassContainer(mergeDistance, memberReducedMotionPolicy)`，
 *   让相距小于 [mergeDistance] 的成员在切换态（如闲置输入槽 ↔ 录音声波条、通话圆钮 ↔ 结束见面胶囊）呈现
 *   `MatchedGeometry` 液态过渡；静止片间距大于 [mergeDistance] 时保持清晰分体零粘连；
 * - 否则（含 App 内 [reduceMotion] 开启时）原样返回 `this`，不触发容器融合过渡。
 *
 * [reduceMotion] 与系统动画缩放双重兜底：容器层遵循 [GlassReducedMotionPolicy.System]，App 内「减弱动效」开关
 * 同时跳过容器融合并在子片 [liuliHazeGlass] 处切换为 `GlassMemberTransition.None`。
 */
fun Modifier.liuliGlassContainer(
    mergeDistance: Dp,
    reduceMotion: Boolean = false,
): Modifier = composed {
    val host = LocalLiuliGlassHost.current
    val engine = if (host == null) LiuliGlassEngine.TINT_ONLY else resolveGlassEngine(LocalGlassTier.current, Build.VERSION.SDK_INT)
    if (liuliContainerUsesHaze(hasHost = host != null, engine = engine, mergeDistance = mergeDistance, reduceMotion = reduceMotion)) {
        hazeGlassContainer(
            mergeDistance = mergeDistance,
            memberReducedMotionPolicy = GlassReducedMotionPolicy.System,
        )
    } else {
        this
    }
}
