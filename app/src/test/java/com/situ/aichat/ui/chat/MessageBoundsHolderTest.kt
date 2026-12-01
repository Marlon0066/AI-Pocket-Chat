package com.situ.aichat.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-5（图纸 §7 / E9）：[MessageBoundsHolder] 非快照持有契约。
 * 连续写入 100 次坐标触发 0 次额外 Compose 重组，且回调能读到最新写入的 [Rect]。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class MessageBoundsHolderTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun writingRect100TimesTriggersZeroRecompositionsAndCallbackReadsLatest() {
        var compositions = 0
        var observedByCallback: Rect? = null
        lateinit var holderRef: MessageBoundsHolder

        rule.setContent {
            compositions++
            val holder = remember { MessageBoundsHolder() }
            holderRef = holder
            SideEffect { holderRef = holder }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .testTag("bounds_target")
                    .clickable { observedByCallback = holder.rect },
            )
        }
        rule.waitForIdle()
        val initialCompositions = compositions
        assertEquals("初始应恰组合一次", 1, initialCompositions)

        repeat(100) { i ->
            val f = (i + 1).toFloat()
            holderRef.rect = Rect(f, f * 2f, f + 100f, f * 2f + 50f)
        }
        rule.waitForIdle()
        assertEquals("连续写入 100 次 rect 必须触发 0 次额外重组", initialCompositions, compositions)

        rule.onNodeWithTag("bounds_target").performClick()
        rule.waitForIdle()
        assertEquals(Rect(100f, 200f, 200f, 250f), observedByCallback)
    }
}
