package com.situ.aichat.ui.liuli.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputSharing
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** 琉璃玻璃宿主状态：仅持 Haze 取景状态（自研 `FROSTED_BLUR` 与 `BackdropState` 已退役）。 */
@Stable
class LiuliGlassHostState internal constructor(
    internal val haze: HazeState,
)

/** overlay 里的玻璃片从这里拿宿主；null = 不在宿主 overlay 里（或宿主关门）→ 玻璃退成只着色兜底。 */
val LocalLiuliGlassHost = compositionLocalOf<LiuliGlassHostState?> { null }

@Composable
fun rememberLiuliGlassHostState(): LiuliGlassHostState {
    val haze = rememberHazeState()
    return remember(haze) { LiuliGlassHostState(haze) }
}

/**
 * 琉璃统一玻璃宿主（卷二极简统一 Haze）：
 *
 * - [content]：被透过去看的内容（**必须自画不透明底**，否则玻璃影从片内透出·PITFALLS §1d）；
 * - [overlay]：玻璃片住这里（放进 content 会取到自己）。
 * - [active] = true 且系统 ≥ API 33 → content 挂 `hazeSource`；否则不取景、玻璃片走轻量不透明兜底。
 * - [active] = false（门控宿主在非 Tab 路由、扫码页）：不取景，overlay 拿到 null 宿主。
 * - `active` 时另向 content 与 overlay 提供 [LocalLiuliWindowGlassSource]（跨窗口弹层取景）。
 */
@Composable
fun LiuliGlassHost(
    modifier: Modifier = Modifier,
    active: Boolean = true,
    state: LiuliGlassHostState = rememberLiuliGlassHostState(),
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val engine = if (active) {
        resolveGlassEngine(Build.VERSION.SDK_INT)
    } else {
        LiuliGlassEngine.TINT_ONLY
    }
    Box(modifier) {
        @OptIn(ExperimentalHazeApi::class)
        val capture = when (engine) {
            LiuliGlassEngine.HAZE -> Modifier.hazeSource(
                state = state.haze,
                inputSharing = HazeInputSharing.Auto,
            )
            LiuliGlassEngine.TINT_ONLY -> Modifier
        }
        CompositionLocalProvider(LocalLiuliWindowGlassSource provides (if (active) state else null)) {
            Box(Modifier.matchParentSize().then(capture)) {
                content()
            }
            CompositionLocalProvider(LocalLiuliGlassHost provides (if (active) state else null)) {
                overlay()
            }
        }
    }
}
