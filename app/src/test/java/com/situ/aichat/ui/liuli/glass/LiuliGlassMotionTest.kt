package com.situ.aichat.ui.liuli.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.LocalHazePerformanceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T1-1 + T2-3：琉璃玻璃运动降载作用域（图纸 2026-12-02 §3.1 / §5 E6 / §7）。
 *
 * 锁定：
 * 1. `resolveLiuliHazePerformanceMode`：运动态 → `Performance`，静止态 → `Default`；
 * 2. 嵌套 `ProvideLiuliGlassMotion` 严格执行 OR 合并：外层 `true` + 内层 `false` 仍保持 `true` 与 `Performance`，
 *    两者皆 `false` 时无缝恢复 `Default`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LiuliGlassMotionTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun resolveLiuliHazePerformanceMode_mapsMotionAndIdleExactly() {
        assertEquals(HazePerformanceMode.Default, resolveLiuliHazePerformanceMode(inMotion = false))
        assertEquals(HazePerformanceMode.Performance, resolveLiuliHazePerformanceMode(inMotion = true))
    }

    @Test
    fun nestedProvideLiuliGlassMotion_usesLogicalOr_andRestoresDefaultWhenBothIdle() {
        var outerMotion by mutableStateOf(true)
        var innerMotion by mutableStateOf(false)
        var observedInMotion = false
        var observedMode: HazePerformanceMode = HazePerformanceMode.Default

        compose.setContent {
            ProvideLiuliGlassMotion(inMotion = outerMotion) {
                ProvideLiuliGlassMotion(inMotion = innerMotion) {
                    observedInMotion = LocalLiuliGlassInMotion.current
                    observedMode = LocalHazePerformanceMode.current
                }
            }
        }
        compose.waitForIdle()
        assertTrue("外层运动 + 内层静止必须维持降载（OR 合并）", observedInMotion)
        assertEquals(HazePerformanceMode.Performance, observedMode)

        // 外层落定 + 内层仍运动 → 仍维持 Performance
        compose.runOnIdle {
            outerMotion = false
            innerMotion = true
        }
        compose.waitForIdle()
        assertTrue(observedInMotion)
        assertEquals(HazePerformanceMode.Performance, observedMode)

        // 双双落定 → 无损恢复 Default (Balanced)
        compose.runOnIdle {
            outerMotion = false
            innerMotion = false
        }
        compose.waitForIdle()
        assertFalse(observedInMotion)
        assertEquals(HazePerformanceMode.Default, observedMode)
    }
}
