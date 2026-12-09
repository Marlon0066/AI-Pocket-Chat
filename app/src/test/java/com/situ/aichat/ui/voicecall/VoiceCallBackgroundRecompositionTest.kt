package com.situ.aichat.ui.voicecall

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3（覆盖 E9）：验证语音通话背景 `DriftingBlob` 改用延迟 `.graphicsLayer` 后，
 * 推进多帧动画组合计数恒为 1（0 额外重组），且轨迹计算与 `reduceMotion = true` 静止首帧完全等价。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class VoiceCallBackgroundRecompositionTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun driftingBlobOffsetPx_exactStartMidEndValues() {
        assertEquals(-20f, driftingBlobOffsetPx(-20f, 40f, 0f), 0.0001f)
        assertEquals(10f, driftingBlobOffsetPx(-20f, 40f, 0.5f), 0.0001f)
        assertEquals(40f, driftingBlobOffsetPx(-20f, 40f, 1f), 0.0001f)

        assertEquals(-150f, driftingBlobOffsetPx(-150f, -200f, 0f), 0.0001f)
        assertEquals(-175f, driftingBlobOffsetPx(-150f, -200f, 0.5f), 0.0001f)
        assertEquals(-200f, driftingBlobOffsetPx(-150f, -200f, 1f), 0.0001f)
    }

    @Test
    fun driftingBlob_animatingAcrossFrames_recomposesZeroExtraTimes() {
        compose.mainClock.autoAdvance = false
        var compositions = 0

        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                DriftingBlob(
                    color = Color(0xFFD97757).copy(alpha = 0.22f),
                    diameter = 280.dp,
                    blurRadius = 90.dp,
                    fromX = (-20).dp,
                    fromY = (-150).dp,
                    toX = 40.dp,
                    toY = (-200).dp,
                    durationMillis = 9_000,
                    label = "clayOrb",
                    onRecomposeForTest = { compositions++ },
                )
            }
        }

        compose.mainClock.advanceTimeByFrame()
        assertEquals(1, compositions)

        compose.mainClock.advanceTimeBy(3_000L)
        compose.mainClock.advanceTimeByFrame()
        assertEquals("推进 3000ms 后 DriftingBlob 重组计数仍必须为 1", 1, compositions)

        compose.mainClock.advanceTimeBy(3_000L)
        compose.mainClock.advanceTimeByFrame()
        assertEquals("推进 6000ms 后 DriftingBlob 重组计数仍必须为 1", 1, compositions)
    }

    @Test
    fun driftingBlob_reduceMotionTrue_staysStaticWithSingleComposition() {
        compose.mainClock.autoAdvance = false
        var compositions = 0

        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                DriftingBlob(
                    color = Color(0xFFD97757).copy(alpha = 0.22f),
                    diameter = 280.dp,
                    blurRadius = 90.dp,
                    fromX = (-20).dp,
                    fromY = (-150).dp,
                    toX = 40.dp,
                    toY = (-200).dp,
                    durationMillis = 9_000,
                    label = "clayOrb",
                    onRecomposeForTest = { compositions++ },
                )
            }
        }

        compose.mainClock.advanceTimeBy(4_500L)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1, compositions)
    }
}
