package com.situ.aichat.ui.liuli.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1：琉璃底栏横滑纯函数金标（双脸底栏同心琉璃与液态透镜重构 §7 T1-1 · E1 / E6 / E9）。
 * 全部期望值按 §3.2 锁定公式独立反推，绝不回读实现常数相加。
 */
class LiuliTabBarGestureTest {

    @Test fun tabSlotIndexForX_mapsBoundsAndInvalidInputsSafely() {
        // 400px 轨分 4 槽，每槽 100px
        assertEquals(0, tabSlotIndexForX(-50f, 400f, 4))
        assertEquals(0, tabSlotIndexForX(0f, 400f, 4))
        assertEquals(0, tabSlotIndexForX(99.9f, 400f, 4))
        assertEquals(1, tabSlotIndexForX(100f, 400f, 4))
        assertEquals(2, tabSlotIndexForX(250f, 400f, 4))
        assertEquals(3, tabSlotIndexForX(399.9f, 400f, 4))
        assertEquals(3, tabSlotIndexForX(520f, 400f, 4))

        // E1：宽度 0 或空列表安全返回 0，零除零异常
        assertEquals(0, tabSlotIndexForX(120f, 0f, 4))
        assertEquals(0, tabSlotIndexForX(120f, -10f, 4))
        assertEquals(0, tabSlotIndexForX(120f, 400f, 0))
    }

    @Test fun tabDragFractionForX_centersOnFingerAndAppliesRubberBandClamp() {
        // 400px 轨分 4 槽（slotWidth = 100px），槽中心分别在 50 / 150 / 250 / 350
        assertEquals(0f, tabDragFractionForX(50f, 400f, 4), 1e-4f)
        assertEquals(0.5f, tabDragFractionForX(100f, 400f, 4), 1e-4f)
        assertEquals(1f, tabDragFractionForX(150f, 400f, 4), 1e-4f)
        assertEquals(2f, tabDragFractionForX(250f, 400f, 4), 1e-4f)
        assertEquals(3f, tabDragFractionForX(350f, 400f, 4), 1e-4f)

        // 左越界软阻尼：x = 30 -> raw = -0.2 -> -0.2 * 0.18 = -0.036（未达 -0.08 钳位）
        assertEquals(-0.036f, tabDragFractionForX(30f, 400f, 4), 1e-4f)
        // 左深越界钳位：x = -200 -> raw = -2.5 -> 钳位到 -0.08
        assertEquals(-0.08f, tabDragFractionForX(-200f, 400f, 4), 1e-4f)

        // 右越界软阻尼：x = 370 -> raw = 3.2 -> 3 + 0.2 * 0.18 = 3.036
        assertEquals(3.036f, tabDragFractionForX(370f, 400f, 4), 1e-4f)
        // 右深越界钳位：x = 800 -> raw = 7.5 -> 钳位到 3.08
        assertEquals(3.08f, tabDragFractionForX(800f, 400f, 4), 1e-4f)

        // E1：无效宽度或槽数 <= 1 恒返 0f
        assertEquals(0f, tabDragFractionForX(150f, 0f, 4), 1e-4f)
        assertEquals(0f, tabDragFractionForX(150f, 400f, 1), 1e-4f)
        assertEquals(0f, tabDragFractionForX(150f, 400f, 0), 1e-4f)
    }

    @Test fun tabPillScaleForMotion_swellsStretchesClampsAndHonorsReduceMotion() {
        // 静止态
        val (restX, restY) = tabPillScaleForMotion(0f, 0f, reduceMotion = false)
        assertEquals(1f, restX, 1e-4f)
        assertEquals(1f, restY, 1e-4f)

        // 纯唤醒态（lensProgress = 1, velocity = 0）：sx = 1 + 0.055, sy = 1 + 0.075
        val (swellX, swellY) = tabPillScaleForMotion(1f, 0f, reduceMotion = false)
        assertEquals(1.055f, swellX, 1e-4f)
        assertEquals(1.075f, swellY, 1e-4f)

        // 半速移动（velocity = 6 = 0.5 * 12）：sx = 1 + 0.055 + 0.045 = 1.10；sy = 1 + 0.075 - 0.02 = 1.055
        val (midX, midY) = tabPillScaleForMotion(1f, 6f, reduceMotion = false)
        assertEquals(1.10f, midX, 1e-4f)
        assertEquals(1.055f, midY, 1e-4f)
        // 正负速度对称
        val (negMidX, negMidY) = tabPillScaleForMotion(1f, -6f, reduceMotion = false)
        assertEquals(midX, negMidX, 1e-4f)
        assertEquals(midY, negMidY, 1e-4f)

        // 满速钳位：sx 顶至 1.12（防过度拉伸），sy 落在 [0.94, 1.09] 内（52 * 1.09 < 60 安全裁切）
        val (maxX, maxY) = tabPillScaleForMotion(1f, 30f, reduceMotion = false)
        assertEquals(1.12f, maxX, 1e-4f)
        assertEquals(1.035f, maxY, 1e-4f)
        assertTrue(maxY in 0.94f..1.09f)

        // 零透镜高速：sy = 1 - 0.04 = 0.96 仍在 [0.94, 1.09]
        val (fastZeroX, fastZeroY) = tabPillScaleForMotion(0f, 100f, reduceMotion = false)
        assertEquals(1.09f, fastZeroX, 1e-4f)
        assertEquals(0.96f, fastZeroY, 1e-4f)

        // E9：减弱动效恒 1f to 1f
        val (rmX, rmY) = tabPillScaleForMotion(1f, 20f, reduceMotion = true)
        assertEquals(1f, rmX, 1e-4f)
        assertEquals(1f, rmY, 1e-4f)
    }

    @Test fun smoothTabDragVelocity_clampsSpikesAndSmoothsProgressively() {
        // 首帧 1ms 毛刺（原始速度 +80）先钳到 +12 再按 α=0.4 滤波 → 0 * 0.6 + 12 * 0.4 = 4.8
        val v1 = smoothTabDragVelocity(0f, 80f)
        assertEquals(4.8f, v1, 1e-4f)
        // 反向负毛刺（-50 钳到 -12）→ 4.8 * 0.6 + (-12) * 0.4 = 2.88 - 4.8 = -1.92
        val v2 = smoothTabDragVelocity(v1, -50f)
        assertEquals(-1.92f, v2, 1e-4f)
        // 零速平稳衰减 → -1.92 * 0.6 = -1.152
        assertEquals(-1.152f, smoothTabDragVelocity(v2, 0f), 1e-4f)
    }
}
