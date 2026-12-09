package com.situ.aichat.ui.liuli.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.LocalReduceMotion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 卷二复核 R1 🔴-2 回归锁：通过 [LayoutCoordinates.boundsInRoot]（含 `GraphicsLayer` 缩放矩阵）
 * 验证轻量化 `ModifierNodeElement` 版 [liuliPressable]：
 * 1) 静止 1.0f → 按下缩至 0.96f → 松手回弹 1.0f；
 * 2) 按住中途切换 `interactionSource`（模拟列表槽位复用）或置 `enabled = false` 立即复位 1.0f，绝不卡死缩态；
 * 3) `LocalReduceMotion provides true` 时按下恒 1.0f 不缩。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliPressableTest {

    @get:Rule
    val compose = createComposeRule()

    private fun advanceSpring() {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    @Test
    fun pressRelease_switchSource_disable_andReduceMotion_followExactScaleContract() {
        var source by mutableStateOf(MutableInteractionSource())
        var enabled by mutableStateOf(true)
        var reduceMotion by mutableStateOf(false)
        var refCoords: LayoutCoordinates? = null
        var pressCoords: LayoutCoordinates? = null

        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                // 正向对照：确认 boundsInRoot 能真实反映 graphicsLayer 0.96f 缩放矩阵
                Box(Modifier.size(100.dp).graphicsLayer { scaleX = 0.96f; scaleY = 0.96f }) {
                    Box(Modifier.size(100.dp).onGloballyPositioned { refCoords = it })
                }
                Box(
                    Modifier
                        .size(100.dp)
                        .liuliPressable(interactionSource = source, enabled = enabled),
                ) {
                    Box(Modifier.size(100.dp).onGloballyPositioned { pressCoords = it }) {
                        Text("琉璃卡片")
                    }
                }
            }
        }
        compose.waitForIdle()

        val fullPx = with(compose.density) { 100.dp.toPx() }
        val expectedScaledPx = refCoords!!.boundsInRoot().width
        val coords = { requireNotNull(pressCoords) }
        assertEquals("对照组 0.96f 宽度须精确缩至 96%", fullPx * 0.96f, expectedScaledPx, 1f)
        assertEquals("静止态应为原宽 100%", fullPx, coords().boundsInRoot().width, 1f)

        // 1) 正常按下 -> 缩至 0.96f -> 松手回弹 1.0f
        val firstPress = PressInteraction.Press(Offset.Zero)
        runBlocking { source.emit(firstPress) }
        advanceSpring()
        assertEquals("按下态应缩至 0.96f", expectedScaledPx, coords().boundsInRoot().width, 1.5f)

        runBlocking { source.emit(PressInteraction.Release(firstPress)) }
        advanceSpring()
        assertEquals("松手后应回弹至 1.0f", fullPx, coords().boundsInRoot().width, 1f)

        // 2) 按住中途切换 interactionSource（模拟列表槽位复用）→ 立即复位 1.0f，绝不卡死缩态
        val stalePress = PressInteraction.Press(Offset.Zero)
        runBlocking { source.emit(stalePress) }
        advanceSpring()
        assertEquals(expectedScaledPx, coords().boundsInRoot().width, 1.5f)

        val nextSource = MutableInteractionSource()
        compose.runOnIdle { source = nextSource }
        compose.waitForIdle()
        assertEquals("更换 interactionSource 后必须立即复位 1.0f，不可卡死缩态", fullPx, coords().boundsInRoot().width, 1f)

        // 3) 按住中途禁用 enabled = false → 立即复位 1.0f
        val disablePress = PressInteraction.Press(Offset.Zero)
        runBlocking { nextSource.emit(disablePress) }
        advanceSpring()
        assertEquals(expectedScaledPx, coords().boundsInRoot().width, 1.5f)

        compose.runOnIdle { enabled = false }
        compose.waitForIdle()
        assertEquals("禁用 enabled=false 后必须立即复位 1.0f", fullPx, coords().boundsInRoot().width, 1f)

        // 4) 开启 reduceMotion 再按下 → 恒 1.0f 不缩
        compose.runOnIdle {
            enabled = true
            reduceMotion = true
        }
        compose.waitForIdle()
        val reducedPress = PressInteraction.Press(Offset.Zero)
        runBlocking { nextSource.emit(reducedPress) }
        advanceSpring()
        assertEquals("减弱动效开启时按下必须保持 1.0f 不缩", fullPx, coords().boundsInRoot().width, 1f)
        runBlocking { nextSource.emit(PressInteraction.Cancel(reducedPress)) }
        compose.waitForIdle()
    }
}
