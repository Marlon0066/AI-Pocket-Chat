package com.situ.aichat.ui.liuli.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.LocalHazePerformanceMode

/** 纯函数（锁定·T1）：运动期切 Haze 2.1.0 `Performance`（25% 采样面积 + 简圆角），静止恢复 `Default`（Balanced）。 */
internal fun resolveLiuliHazePerformanceMode(inMotion: Boolean): HazePerformanceMode =
    if (inMotion) HazePerformanceMode.Performance else HazePerformanceMode.Default

/**
 * 琉璃玻璃运动降载作用域（唯一出口·守 `HazeConfinementTest`）：
 * 采用 OR 合并（`LocalHazePerformanceMode.current == HazePerformanceMode.Performance || inMotion`），
 * 确保内层静止态绝不冲掉外层导航转场的降载态。
 */
@Composable
fun ProvideLiuliGlassMotion(
    inMotion: Boolean,
    content: @Composable () -> Unit,
) {
    val effective = LocalHazePerformanceMode.current == HazePerformanceMode.Performance || inMotion
    CompositionLocalProvider(
        LocalHazePerformanceMode provides resolveLiuliHazePerformanceMode(effective),
        content = content,
    )
}
