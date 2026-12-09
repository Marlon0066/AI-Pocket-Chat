package com.situ.aichat.ui.liuli.glass

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * 玻璃加厚（卷三 §0.2-8）：true 时 Haze 一律用壁纸加厚配方（regular + [LiuliGlassSpec.hazeThickLight] / Dark），**影高仍按角色**；
 * 只着色兜底本就够厚，不受影响。由聊天屏有壁纸时的 `LiuliChromeTone` 与深色世界卡上的 `LiuliCompactTopBar` 打开。
 */
val LocalLiuliGlassThick = compositionLocalOf { false }

/**
 * 琉璃玻璃片的**唯一入口**（卷二极简统一 Haze）。页面只说「什么形状、深浅、什么角色」，安卓版本兜底、
 * 投影、光影都在这里处理：
 * - 在 [LiuliGlassHost] 的 overlay 里且 [blurEnabled] 且 API 33+ → Haze 实时液态玻璃；
 * - 否则（内容层、独立窗口弹层、宿主关门、显式关模糊、API ≤ 12）→ 只着色不透明兜底（[liuliTintFallbackGlass]）。
 *
 * [shape] 只收圆角矩形（Haze 只认它；直角用 `LiuliShapes.rect`）。
 */
fun Modifier.liuliGlass(
    shape: RoundedCornerShape,
    dark: Boolean,
    role: LiuliGlassRole = LiuliGlassRole.Bar,
    blurEnabled: Boolean = true,
    softFloatingShadow: Boolean = false,
): Modifier = composed {
    val host = if (blurEnabled) LocalLiuliGlassHost.current else null
    val engine = if (host == null) LiuliGlassEngine.TINT_ONLY else resolveGlassEngine(Build.VERSION.SDK_INT)
    val thick = LocalLiuliGlassThick.current
    if (host != null && engine == LiuliGlassEngine.HAZE) {
        liuliHazeGlass(shape, dark, role, host.haze, thick, softFloatingShadow)
    } else {
        liuliTintFallbackGlass(shape, dark, role, softFloatingShadow = softFloatingShadow)
    }
}
