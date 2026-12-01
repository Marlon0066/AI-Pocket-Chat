package com.situ.aichat.ui.pet.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * T2-5：验证重力视差低通滤波精度、[-1, 1] 钳位、NaN 安全与零重力输入稳态归零。
 */
class PetTiltSensorMathTest {

    @Test fun `normalizeAxis clamps extreme values and guards non-finite input`() {
        assertEquals(0f, PetTiltMath.normalizeAxis(0f), 1e-5f)
        assertEquals(1f, PetTiltMath.normalizeAxis(9.81f), 1e-5f)
        assertEquals(1f, PetTiltMath.normalizeAxis(25f), 1e-5f)
        assertEquals(-1f, PetTiltMath.normalizeAxis(-25f), 1e-5f)
        assertEquals(0f, PetTiltMath.normalizeAxis(Float.NaN), 1e-5f)
        assertEquals(0f, PetTiltMath.normalizeAxis(Float.POSITIVE_INFINITY), 1e-5f)
    }

    @Test fun `lowPass matches exact first-order IIR formula`() {
        val next = PetTiltMath.lowPass(previous = 0.2f, target = 0.8f, alpha = 0.25f)
        assertEquals(0.35f, next, 1e-5f)

        val clamped = PetTiltMath.lowPass(previous = 0.9f, target = 2.0f, alpha = 0.5f)
        assertEquals(0.95f, clamped, 1e-5f)
        assertTrue(clamped in -1f..1f)
    }

    @Test fun `zero gravity input converges cleanly to steady-state zero`() {
        var gx = 0.85f
        var gy = -0.72f
        repeat(60) {
            val (nx, ny) = PetTiltMath.stepTilt(gx, gy, accelX = 0f, accelY = 0f)
            gx = nx
            gy = ny
            assertTrue(gx in -1f..1f)
            assertTrue(gy in -1f..1f)
        }
        assertTrue("gx should converge near 0, got $gx", abs(gx) < 1e-4f)
        assertTrue("gy should converge near 0, got $gy", abs(gy) < 1e-4f)
    }
}
