package com.situ.aichat.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4 真实反转 `LazyColumn` 输入法零重排行为测试（图纸 2026-11-29 §3.2 / §5 E8 / §7）：
 * 验证模拟键盘上升 5 帧期间 `LazyColumn` 测量次数不递增（0 次重排），
 * 落定帧 `contentPadding.bottom` 更新且最新气泡视觉 Y 坐标连续零跳变（含满屏与短列表两种形态）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ChatImeListZeroRelayoutTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun fullScreenList_fiveRisingFrames_zeroRelayout_andZeroJumpOnSettle() {
        var imePx by mutableIntStateOf(0)
        var sourcePx by mutableIntStateOf(0)
        var targetPx by mutableIntStateOf(0)
        val navPx = 0
        var measureCount = 0
        var settledValue = -1

        val items = List(30) { "m$it" } // m0 = 最新，30 × 50dp = 1500dp > 891dp 满屏

        compose.setContent {
            val density = LocalDensity.current
            val listState = rememberLazyListState()
            val imeMotion = remember(listState, density) {
                ChatImeMotionState(
                    listState = listState,
                    imeBottomPx = { imePx },
                    imeSourceBottomPx = { sourcePx },
                    imeTargetBottomPx = { targetPx },
                    navBarBottomPx = { navPx },
                    settledDensity = density,
                )
            }
            val settledPx = imeMotion.settledImePxState.value
            settledValue = settledPx
            val settledDp = with(density) { settledPx.toDp() }

            LazyColumn(
                state = listState,
                reverseLayout = true,
                verticalArrangement = Arrangement.Top,
                contentPadding = PaddingValues(bottom = 16.dp + settledDp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = imeMotion.listTranslationY(this) }
                    .layout { measurable, constraints ->
                        measureCount++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
            ) {
                items(items.size, key = { items[it] }) { index ->
                    Box(Modifier.fillMaxWidth().height(50.dp).testTag(items[index]))
                }
            }
        }

        compose.waitForIdle()
        val baselineMeasures = measureCount
        val initialBottom = compose.onNodeWithTag("m0").getUnclippedBoundsInRoot().bottom.value
        assertEquals(0, settledValue)

        // 模拟键盘从 0 → 300px 上升 5 帧（Robolectric mdpi 下 1dp == 1px）
        val risingFrames = listOf(60, 120, 180, 240, 300)
        var lastRisingBottom = initialBottom
        risingFrames.forEach { frameIme ->
            compose.runOnUiThread {
                sourcePx = 0
                targetPx = 300
                imePx = frameIme
            }
            compose.waitForIdle()
            assertEquals("上升帧 ime=$frameIme 期间 LazyColumn 不得重排", baselineMeasures, measureCount)
            assertEquals("上升期 settledImePx 必须保持冻结 0", 0, settledValue)
            val currentBottom = compose.onNodeWithTag("m0").getUnclippedBoundsInRoot().bottom.value
            assertEquals(initialBottom - frameIme.toFloat(), currentBottom, 0.5f)
            lastRisingBottom = currentBottom
        }

        // 落定帧：source == target == 300 → contentPadding.bottom 更新一次，视觉 Y 零跳变
        compose.runOnUiThread {
            sourcePx = 300
            targetPx = 300
            imePx = 300
        }
        compose.waitForIdle()
        assertEquals(300, settledValue)
        assertTrue("落定帧应触发布局更新", measureCount > baselineMeasures)
        val settledBottom = compose.onNodeWithTag("m0").getUnclippedBoundsInRoot().bottom.value
        assertEquals("落定前后最新气泡视觉 Y 坐标必须连续无跳变", lastRisingBottom, settledBottom, 0.5f)
    }

    @Test
    fun shortList_fiveRisingFrames_zeroRelayout_pinsUntilBlankExhausted_andZeroJumpOnSettle() {
        var imePx by mutableIntStateOf(0)
        var sourcePx by mutableIntStateOf(0)
        var targetPx by mutableIntStateOf(0)
        var measureCount = 0

        // 3 条 × 50dp = 150dp，放进 500dp 视口（bottomPadding=16dp → blank = 500 - 16 - 150 = 334dp）
        val items = List(3) { "s$it" } // s0 = 最新

        compose.setContent {
            val density = LocalDensity.current
            val listState = rememberLazyListState()
            val imeMotion = remember(listState, density) {
                ChatImeMotionState(
                    listState = listState,
                    imeBottomPx = { imePx },
                    imeSourceBottomPx = { sourcePx },
                    imeTargetBottomPx = { targetPx },
                    navBarBottomPx = { 0 },
                    settledDensity = density,
                )
            }
            val settledDp = with(density) { imeMotion.settledImePxState.value.toDp() }

            Box(Modifier.fillMaxWidth().height(500.dp)) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    verticalArrangement = Arrangement.Top,
                    contentPadding = PaddingValues(bottom = 16.dp + settledDp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationY = imeMotion.listTranslationY(this) }
                        .layout { measurable, constraints ->
                            measureCount++
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        },
                ) {
                    items(items.size, key = { items[it] }) { index ->
                        Box(Modifier.fillMaxWidth().height(50.dp).testTag(items[index]))
                    }
                }
            }
        }

        compose.waitForIdle()
        val baselineMeasures = measureCount
        val initialBottom = compose.onNodeWithTag("s0").getUnclippedBoundsInRoot().bottom.value
        assertEquals(150f, initialBottom, 0.5f) // 短列表贴顶：3 × 50 = 150dp

        // 上升 5 帧到 400px（前 3 帧 ≤ 334dp 保持贴顶，后 2 帧 > 334dp 平滑上推），全程 0 重排
        val frames = listOf(100, 200, 334, 367, 400)
        var lastRisingBottom = initialBottom
        frames.forEach { frameIme ->
            compose.runOnUiThread {
                sourcePx = 0
                targetPx = 400
                imePx = frameIme
            }
            compose.waitForIdle()
            assertEquals("短列表上升帧 ime=$frameIme 不得重排", baselineMeasures, measureCount)
            val expectedShift = (frameIme - 334).coerceAtLeast(0).toFloat()
            val curBottom = compose.onNodeWithTag("s0").getUnclippedBoundsInRoot().bottom.value
            assertEquals(initialBottom - expectedShift, curBottom, 0.5f)
            lastRisingBottom = curBottom
        }

        // 落定帧：400px，视觉位置 0px 跳变（84dp）
        compose.runOnUiThread {
            sourcePx = 400
            targetPx = 400
            imePx = 400
        }
        compose.waitForIdle()
        val settledBottom = compose.onNodeWithTag("s0").getUnclippedBoundsInRoot().bottom.value
        assertEquals("短列表落定前后视觉坐标必须连续无跳变", lastRisingBottom, settledBottom, 0.5f)
    }

    @Test
    fun chatImeListMotion_onEndRaceFrameBeforeRelayout_neverFlashesBackToZero() {
        var imePx by mutableIntStateOf(0)
        var sourcePx by mutableIntStateOf(0)
        var targetPx by mutableIntStateOf(0)
        var measureCount = 0
        lateinit var motionRef: ChatImeMotionState
        lateinit var densityRef: androidx.compose.ui.unit.Density

        val items = List(30) { "r$it" }

        compose.setContent {
            val density = LocalDensity.current
            densityRef = density
            val listState = rememberLazyListState()
            val imeMotion = remember(listState, density) {
                ChatImeMotionState(
                    listState = listState,
                    imeBottomPx = { imePx },
                    imeSourceBottomPx = { sourcePx },
                    imeTargetBottomPx = { targetPx },
                    navBarBottomPx = { 0 },
                    settledDensity = density,
                )
            }
            motionRef = imeMotion
            val settledPx = imeMotion.settledImePxState.value
            val settledDp = with(density) { settledPx.toDp() }

            LazyColumn(
                state = listState,
                reverseLayout = true,
                verticalArrangement = Arrangement.Top,
                contentPadding = PaddingValues(bottom = 16.dp + settledDp),
                modifier = Modifier
                    .fillMaxSize()
                    .chatImeListMotion(imeMotion, settledPx)
                    .layout { measurable, constraints ->
                        measureCount++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
            ) {
                items(items.size, key = { items[it] }) { index ->
                    Box(Modifier.fillMaxWidth().height(50.dp).testTag(items[index]))
                }
            }
        }

        compose.waitForIdle()
        val baselineMeasures = measureCount
        val initialBottom = compose.onNodeWithTag("r0").getUnclippedBoundsInRoot().bottom.value

        // 上升 3 帧全程 0 重排
        listOf(100, 200, 300).forEach { frameIme ->
            compose.runOnUiThread {
                sourcePx = 0
                targetPx = 300
                imePx = frameIme
            }
            compose.waitForIdle()
            assertEquals("上升帧 ime=$frameIme 不得重排", baselineMeasures, measureCount)
        }
        val lastRisingBottom = compose.onNodeWithTag("r0").getUnclippedBoundsInRoot().bottom.value
        assertEquals(initialBottom - 300f, lastRisingBottom, 0.5f)

        // 模拟真实设备 onEnd 竞态窗口：source==target==300 已写入但 LazyColumn 尚未重排，
        // 同帧 draw 相位调用 listTranslationY 仍须死守 -300f（绝不闪回 0f）！
        var raceFrameTranslation = 0f
        compose.runOnUiThread {
            sourcePx = 300
            targetPx = 300
            imePx = 300
            raceFrameTranslation = motionRef.listTranslationY(densityRef)
        }
        assertEquals("onEnd 早于重排到达时，listTranslationY 不得提前归零", -300f, raceFrameTranslation, 0.5f)

        // 重排完成落定后：translationY 原子切回 0f 且视觉 Y 坐标连续 0px 跳变
        compose.waitForIdle()
        assertEquals("落定重排完成后 translationY 须归零", 0f, motionRef.listTranslationY(densityRef), 0.5f)
        val settledBottom = compose.onNodeWithTag("r0").getUnclippedBoundsInRoot().bottom.value
        assertEquals("落定前后视觉 Y 坐标必须连续无跳变", lastRisingBottom, settledBottom, 0.5f)
    }

    @Test
    fun isAnimatingState_emitsOnceOnStartAndEnd_zeroRecomposeDuringFiveRisingFrames() {
        var imePx by mutableIntStateOf(0)
        var sourcePx by mutableIntStateOf(0)
        var targetPx by mutableIntStateOf(0)
        var observerRecomposeCount = 0
        var latestAnimating = false

        compose.setContent {
            val density = LocalDensity.current
            val listState = rememberLazyListState()
            val imeMotion = remember(listState, density) {
                ChatImeMotionState(
                    listState = listState,
                    imeBottomPx = { imePx },
                    imeSourceBottomPx = { sourcePx },
                    imeTargetBottomPx = { targetPx },
                    navBarBottomPx = { 0 },
                    settledDensity = density,
                )
            }
            // 仅观察 isAnimatingState，验证上升中段不随 imePx 逐帧触发重组
            latestAnimating = imeMotion.isAnimatingState.value
            observerRecomposeCount++
        }

        compose.waitForIdle()
        assertFalse("初始定态 isAnimatingState 必须为 false", latestAnimating)
        val baselineRecomposes = observerRecomposeCount

        // 上升首帧：false -> true 触发 1 次重组
        compose.runOnUiThread {
            sourcePx = 0
            targetPx = 300
            imePx = 60
        }
        compose.waitForIdle()
        assertTrue("上升首帧 isAnimatingState 翻 true", latestAnimating)
        val afterStartRecomposes = observerRecomposeCount
        assertEquals("启动仅增量 1 次重组", baselineRecomposes + 1, afterStartRecomposes)

        // 中段其余 4 帧仅改变 imePx：重组计数严格 0 递增
        listOf(120, 180, 240, 300).forEach { frameIme ->
            compose.runOnUiThread { imePx = frameIme }
            compose.waitForIdle()
            assertTrue("上升帧 ime=$frameIme 期间 isAnimatingState 恒 true", latestAnimating)
            assertEquals("上升帧 ime=$frameIme 不得触发 isAnimatingState 重组", afterStartRecomposes, observerRecomposeCount)
        }

        // 落定帧：true -> false 仅再触发 1 次重组
        compose.runOnUiThread {
            sourcePx = 300
            targetPx = 300
            imePx = 300
        }
        compose.waitForIdle()
        assertFalse("落定帧 isAnimatingState 翻 false", latestAnimating)
        assertEquals("落定仅再增量 1 次重组", afterStartRecomposes + 1, observerRecomposeCount)
    }
}
