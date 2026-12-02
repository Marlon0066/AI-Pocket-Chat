package com.situ.aichat.ui.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-2 输入法零重排 GPU 位移纯函数测试（图纸 2026-11-29 §3.2 / §5 E8 / §7）。
 * 覆盖全部 8 类场景并数值证明落定前后视觉 Y 坐标差 == 0f。
 */
class ChatImeMotionTest {

    /**
     * 独立视觉底坐标模型（反转列表 + Arrangement.Top，视口高 H，固定底距 B，内容总高 C）：
     * - settled 决定 LazyColumn 的 contentPadding.bottom = B + settled；
     * - 剩余空白 blank = max(0, (H - B - settled) - C)；
     * - 最新气泡的布局底缘 = H - (B + settled) - blank；
     * - 叠加 GPU translationY 后视觉底缘 = 布局底缘 + translationY。
     */
    private fun visualBottomY(
        viewportH: Int,
        baseBottom: Int,
        contentH: Int,
        frame: ChatImeFrame,
    ): Float {
        val blank = (viewportH - baseBottom - frame.settledImePx - contentH).coerceAtLeast(0)
        val layoutBottom = viewportH - baseBottom - frame.settledImePx - blank
        return layoutBottom + frame.listTranslationYPx
    }

    @Test
    fun scenario1_fullScreen_riseAndSettle_zeroJump() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 3000 // 满屏：blank 恒 0

        var prevVisual = visualBottomY(viewportH, baseBottom, contentH, resolveChatImeFrame(0, 0, 0, 0))
        listOf(150, 400, 720, 900).forEach { cur ->
            val f = resolveChatImeFrame(currentImePx = cur, sourcePx = 0, targetPx = 900, blankBelowNewestPx = 0)
            assertEquals("上升期 settled 必须冻结为 0", 0, f.settledImePx)
            assertEquals(-cur.toFloat(), f.listTranslationYPx, 0f)
            val vis = visualBottomY(viewportH, baseBottom, contentH, f)
            assertEquals((viewportH - baseBottom - cur).toFloat(), vis, 0f)
            prevVisual = vis
        }
        val settledFrame = resolveChatImeFrame(currentImePx = 900, sourcePx = 900, targetPx = 900, blankBelowNewestPx = 0)
        assertEquals(900, settledFrame.settledImePx)
        assertEquals(0f, settledFrame.listTranslationYPx, 0f)
        val settledVisual = visualBottomY(viewportH, baseBottom, contentH, settledFrame)
        assertEquals("落定前后视觉坐标差必须为 0f", 0f, settledVisual - prevVisual, 0f)
    }

    @Test
    fun scenario2_shortList_riseBelowAndAboveBlank_zeroJumpAtSettle() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 1440 // settled=0 时 blank = 2000 - 160 - 1440 = 400
        val blankAtZero = 400

        // cur <= blank：贴顶不动
        listOf(0, 200, 400).forEach { cur ->
            val f = resolveChatImeFrame(currentImePx = cur, sourcePx = 0, targetPx = 900, blankBelowNewestPx = blankAtZero)
            assertEquals(0, f.settledImePx)
            assertEquals(0f, f.listTranslationYPx, 0f)
            assertEquals(1440f, visualBottomY(viewportH, baseBottom, contentH, f), 0f)
        }

        // cur > blank：平滑上推 (cur - blank)
        val mid = resolveChatImeFrame(currentImePx = 650, sourcePx = 0, targetPx = 900, blankBelowNewestPx = blankAtZero)
        assertEquals(0, mid.settledImePx)
        assertEquals(-250f, mid.listTranslationYPx, 0f)

        val lastAnim = resolveChatImeFrame(currentImePx = 900, sourcePx = 0, targetPx = 900, blankBelowNewestPx = blankAtZero)
        assertEquals(0, lastAnim.settledImePx)
        assertEquals(-500f, lastAnim.listTranslationYPx, 0f)
        val lastAnimVisual = visualBottomY(viewportH, baseBottom, contentH, lastAnim)

        val settled = resolveChatImeFrame(currentImePx = 900, sourcePx = 900, targetPx = 900, blankBelowNewestPx = 0)
        assertEquals(900, settled.settledImePx)
        assertEquals(0f, settled.listTranslationYPx, 0f)
        val settledVisual = visualBottomY(viewportH, baseBottom, contentH, settled)
        assertEquals("短列表落定前后视觉坐标差必须为 0f", 0f, settledVisual - lastAnimVisual, 0f)
    }

    @Test
    fun scenario3_veryShortList_riseNeverTranslates_zeroJumpAtSettle() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 640 // settled=0 时 blank = 1200 > target 900
        val blankAtZero = 1200

        val lastAnim = resolveChatImeFrame(currentImePx = 900, sourcePx = 0, targetPx = 900, blankBelowNewestPx = blankAtZero)
        assertEquals(0, lastAnim.settledImePx)
        assertEquals(0f, lastAnim.listTranslationYPx, 0f)
        val animVisual = visualBottomY(viewportH, baseBottom, contentH, lastAnim)

        val settled = resolveChatImeFrame(currentImePx = 900, sourcePx = 900, targetPx = 900, blankBelowNewestPx = 300)
        assertEquals(900, settled.settledImePx)
        assertEquals(0f, settled.listTranslationYPx, 0f)
        val settledVisual = visualBottomY(viewportH, baseBottom, contentH, settled)
        assertEquals("极短列表落定前后视觉坐标差必须为 0f", 0f, settledVisual - animVisual, 0f)
        assertEquals(640f, settledVisual, 0f)
    }

    @Test
    fun scenario4_fullScreen_dropFirstFrameAndMid_zeroJump() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 3000

        val beforeDrop = resolveChatImeFrame(900, 900, 900, 0)
        val beforeVisual = visualBottomY(viewportH, baseBottom, contentH, beforeDrop)

        // 下降首帧：settled 立即归 0 铺满顶区，translationY = -900 保持视觉零跳变
        val firstDrop = resolveChatImeFrame(900, 900, 0, 0)
        assertEquals(0, firstDrop.settledImePx)
        assertEquals(-900f, firstDrop.listTranslationYPx, 0f)
        assertEquals(0f, visualBottomY(viewportH, baseBottom, contentH, firstDrop) - beforeVisual, 0f)

        val midDrop = resolveChatImeFrame(450, 900, 0, 0)
        assertEquals(0, midDrop.settledImePx)
        assertEquals(-450f, midDrop.listTranslationYPx, 0f)

        val endDrop = resolveChatImeFrame(0, 0, 0, 0)
        assertEquals(0, endDrop.settledImePx)
        assertEquals(0f, endDrop.listTranslationYPx, 0f)
    }

    @Test
    fun scenario5_shortList_drop_zeroJumpAtStartAndPinAtBlank() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 1440 // settled=900 时 blank=0；settled=0 时 blank=400

        val beforeDrop = resolveChatImeFrame(900, 900, 900, 0)
        val beforeVisual = visualBottomY(viewportH, baseBottom, contentH, beforeDrop)

        // 下降首帧 settled 归 0，布局底空隙恢复 400 → translationY = -(900 - 400) = -500
        val firstDrop = resolveChatImeFrame(900, 900, 0, 400)
        assertEquals(0, firstDrop.settledImePx)
        assertEquals(-500f, firstDrop.listTranslationYPx, 0f)
        assertEquals(0f, visualBottomY(viewportH, baseBottom, contentH, firstDrop) - beforeVisual, 0f)

        // 降到 cur <= 400 后回归贴顶不动
        val atBlank = resolveChatImeFrame(400, 900, 0, 400)
        assertEquals(0f, atBlank.listTranslationYPx, 0f)
        val belowBlank = resolveChatImeFrame(120, 900, 0, 400)
        assertEquals(0f, belowBlank.listTranslationYPx, 0f)
    }

    @Test
    fun scenario6_midFlightReversal_continuousVisualY() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 3000

        val risingAt500 = resolveChatImeFrame(500, sourcePx = 0, targetPx = 900, blankBelowNewestPx = 0)
        val reversedAt500 = resolveChatImeFrame(500, sourcePx = 900, targetPx = 0, blankBelowNewestPx = 0)
        assertEquals(risingAt500.settledImePx, reversedAt500.settledImePx)
        assertEquals(
            0f,
            visualBottomY(viewportH, baseBottom, contentH, reversedAt500) -
                visualBottomY(viewportH, baseBottom, contentH, risingAt500),
            0f,
        )
    }

    @Test
    fun scenario7_keyboardHeightChange_growAndShrink_zeroJumpAtBothEnds() {
        val viewportH = 2000
        val baseBottom = 160
        val contentH = 3000

        // 700 -> 950（键盘切高，例如展开表情/工具栏）
        val startSteady = resolveChatImeFrame(700, 700, 700, 0)
        val growFirst = resolveChatImeFrame(700, sourcePx = 700, targetPx = 950, blankBelowNewestPx = 0)
        assertEquals(700, growFirst.settledImePx)
        assertEquals(0f, growFirst.listTranslationYPx, 0f)
        assertEquals(
            0f,
            visualBottomY(viewportH, baseBottom, contentH, growFirst) -
                visualBottomY(viewportH, baseBottom, contentH, startSteady),
            0f,
        )

        val growLast = resolveChatImeFrame(950, sourcePx = 700, targetPx = 950, blankBelowNewestPx = 0)
        assertEquals(700, growLast.settledImePx)
        assertEquals(-250f, growLast.listTranslationYPx, 0f)

        val endSteady = resolveChatImeFrame(950, 950, 950, 0)
        assertEquals(
            0f,
            visualBottomY(viewportH, baseBottom, contentH, endSteady) -
                visualBottomY(viewportH, baseBottom, contentH, growLast),
            0f,
        )

        // 950 -> 700（键盘变矮）
        val shrinkFirst = resolveChatImeFrame(950, sourcePx = 950, targetPx = 700, blankBelowNewestPx = 0)
        assertEquals(700, shrinkFirst.settledImePx)
        assertEquals(-250f, shrinkFirst.listTranslationYPx, 0f)
        assertEquals(
            0f,
            visualBottomY(viewportH, baseBottom, contentH, shrinkFirst) -
                visualBottomY(viewportH, baseBottom, contentH, endSteady),
            0f,
        )
    }

    @Test
    fun scenario8_steadyOrApi29_andNegativeInputs_clampedSafely() {
        val api29 = resolveChatImeFrame(currentImePx = 820, sourcePx = 0, targetPx = 0, blankBelowNewestPx = 0)
        assertEquals(820, api29.settledImePx)
        assertEquals(0f, api29.listTranslationYPx, 0f)

        val negative = resolveChatImeFrame(currentImePx = -50, sourcePx = -10, targetPx = -10, blankBelowNewestPx = -20)
        assertEquals(0, negative.settledImePx)
        assertEquals(0f, negative.listTranslationYPx, 0f)

        val negAnim = resolveChatImeFrame(currentImePx = -10, sourcePx = 0, targetPx = 400, blankBelowNewestPx = -30)
        assertEquals(0, negAnim.settledImePx)
        assertEquals(0f, negAnim.listTranslationYPx, 0f)
    }

    @Test
    fun appliedTranslation_onEndRaceFrameBeforeRelayout_holdsShiftWithoutZeroFlash() {
        // 复核 R1 🔴-1：onEnd 已到（cur=900）但 LazyColumn 尚未重排（applied=0）时，绝不提前归零下闪
        assertEquals(-900f, resolveChatImeTranslationForApplied(900, appliedSettledImePx = 0, blankBelowNewestPx = 0), 0f)
        // 短列表（blank=400）竞态帧同样守住 -500f
        assertEquals(-500f, resolveChatImeTranslationForApplied(900, appliedSettledImePx = 0, blankBelowNewestPx = 400), 0f)
        // 重排完成当帧（applied=900）同步归 0f
        assertEquals(0f, resolveChatImeTranslationForApplied(900, appliedSettledImePx = 900, blankBelowNewestPx = 0), 0f)
        // 下降竞态帧（cur=850, applied=900）：满屏态平滑下移 +50f，极短列表贴顶保持 0f
        assertEquals(50f, resolveChatImeTranslationForApplied(850, appliedSettledImePx = 900, blankBelowNewestPx = 0), 0f)
        assertEquals(0f, resolveChatImeTranslationForApplied(850, appliedSettledImePx = 900, blankBelowNewestPx = 300), 0f)
    }

    @Test
    fun isAnimatingState_reflectsSourceTargetDifference_acrossAllPhases() {
        val ime = mutableIntStateOf(0)
        val src = mutableIntStateOf(0)
        val dst = mutableIntStateOf(0)
        val nav = mutableIntStateOf(48)
        var imeReads = 0
        val state = ChatImeMotionState(
            listState = LazyListState(),
            imeBottomPx = { imeReads++; ime.intValue },
            imeSourceBottomPx = { src.intValue },
            imeTargetBottomPx = { dst.intValue },
            navBarBottomPx = { nav.intValue },
            settledDensity = Density(1f),
        )

        // 定态 0 -> 0
        assertFalse(state.isAnimatingState.value)

        // 上升：src=0 (减 nav 钳 0), dst=900
        src.intValue = 0; dst.intValue = 900; ime.intValue = 300
        Snapshot.sendApplyNotifications()
        assertTrue("上升期 src != dst 必须为 true", state.isAnimatingState.value)

        // 折返：src=900, dst=0
        src.intValue = 900; dst.intValue = 0; ime.intValue = 450
        Snapshot.sendApplyNotifications()
        assertTrue("折返/下降期 src != dst 必须为 true", state.isAnimatingState.value)

        // 切高键盘：src=700, dst=950
        src.intValue = 700; dst.intValue = 950; ime.intValue = 820
        Snapshot.sendApplyNotifications()
        assertTrue("切高键盘期 src != dst 必须为 true", state.isAnimatingState.value)

        // 落定与 API 29 离散态（src == dst）
        src.intValue = 950; dst.intValue = 950; ime.intValue = 950
        Snapshot.sendApplyNotifications()
        assertFalse("落定态 src == dst 必须为 false", state.isAnimatingState.value)

        // API 29 离散跳变：source 与 target 均为 0，仅 ime 跳至 820
        src.intValue = 0; dst.intValue = 0; ime.intValue = 820
        Snapshot.sendApplyNotifications()
        assertFalse("API 29 离散态 src == dst 恒为 false", state.isAnimatingState.value)

        // 负值/小于 navBar 钳位后均归 0 → 相等为 false
        src.intValue = 10; dst.intValue = 40; ime.intValue = 20
        Snapshot.sendApplyNotifications()
        assertFalse("减去 navBar 后均钳为 0 时必须为 false", state.isAnimatingState.value)

        assertEquals("isAnimatingState 严禁读取 imeBottomPx", 0, imeReads)
    }
}
