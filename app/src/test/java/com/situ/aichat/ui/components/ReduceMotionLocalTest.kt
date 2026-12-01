package com.situ.aichat.ui.components

import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T1-6（图纸 §7 / E13）：[LocalReduceMotion] 与 [rememberReduceMotion] 契约。
 * 显式提供 `LocalReduceMotion` 时直接采用注入值（绕过系统 IPC）；未提供时回退读取 `Settings.Global.ANIMATOR_DURATION_SCALE`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ReduceMotionLocalTest {

    @get:Rule
    val rule = createComposeRule()

    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @Test
    fun localTrueOverridesSystemScaleOne() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        var observed: Boolean? = null
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                observed = rememberReduceMotion()
            }
        }
        rule.waitForIdle()
        assertEquals(true, observed)
    }

    @Test
    fun localFalseOverridesSystemScaleZero() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var observed: Boolean? = null
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                observed = rememberReduceMotion()
            }
        }
        rule.waitForIdle()
        assertEquals(false, observed)
    }

    @Test
    fun fallsBackToSystemSettingWhenLocalNotProvided() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var observedZero: Boolean? = null
        rule.setContent {
            observedZero = rememberReduceMotion()
        }
        rule.waitForIdle()
        assertEquals("未提供 LocalReduceMotion 且系统缩放=0 时须返 true", true, observedZero)
    }

    @Test
    fun fallsBackToFalseWhenSystemScaleIsOne() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        var observedOne: Boolean? = null
        rule.setContent {
            observedOne = rememberReduceMotion()
        }
        rule.waitForIdle()
        assertEquals("未提供 LocalReduceMotion 且系统缩放=1 时须返 false", false, observedOne)
    }
}
