package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppTypography
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-9：验证 `LiuliFoldableText` 彻底移除 `BoxWithConstraints` 后：
 * 1) 短文与 ≥12 硬换行均零调用共享 `TextMeasurer.measure()`（strict mock 任一调用即崩）；
 * 2) 展开单条气泡时，通过 `derivedStateOf { fold.isExpanded(uuid) }` 隔离，兄弟气泡零重组。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliFoldableNoBoxWithConstraintsTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    private fun linesOf(n: Int) = (1..n).joinToString("\n") { "第${it}行" }

    @Test fun shortText_andHardOverLimit_zeroMeasureCallsOnSharedTextMeasurer() {
        // strict mock（relaxed = false）：只要触发了 measure() 就会立刻抛 MockKException
        val strictMeasurer = mockk<TextMeasurer>(relaxed = false)
        val hardLong = linesOf(14)
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Column {
                    LiuliFoldableText(
                        text = "早安呀，今天想喝拿铁吗？",
                        style = AppTypography.body,
                        color = Color.Black,
                        revealed = true,
                        isUser = false,
                        expanded = false,
                        onExpand = {},
                        fadeColor = Color.White,
                        maxTextWidth = 260.dp,
                        textMeasurer = strictMeasurer,
                    )
                    LiuliFoldableText(
                        text = hardLong,
                        style = AppTypography.body,
                        color = Color.Black,
                        revealed = true,
                        isUser = false,
                        expanded = false,
                        onExpand = {},
                        fadeColor = Color.White,
                        maxTextWidth = 260.dp,
                        textMeasurer = strictMeasurer,
                    )
                }
            }
        }
        compose.onNodeWithText("早安呀，今天想喝拿铁吗？").assertIsDisplayed()
        compose.onNodeWithText("展开全文").assertIsDisplayed()
    }

    @Test fun expandingOneBubble_doesNotRecomposeSiblingBubble() {
        val fold = LiuliFoldState()
        var siblingCompositions = 0
        var targetCompositions = 0
        val longText = linesOf(16)
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides haptics) {
                Column {
                    IsolatedFoldRow(
                        uuid = "msg-target",
                        text = longText,
                        fold = fold,
                        onComposed = { targetCompositions++ },
                    )
                    IsolatedFoldRow(
                        uuid = "msg-sibling",
                        text = "这是一条短消息兄弟泡",
                        fold = fold,
                        onComposed = { siblingCompositions++ },
                    )
                }
            }
        }
        compose.waitForIdle()
        val initialSibling = siblingCompositions
        val initialTarget = targetCompositions
        assertEquals(1, initialSibling)

        compose.onNodeWithText("展开全文").performClick()
        compose.waitForIdle()

        assertTrue("目标泡应重组完成展开", targetCompositions > initialTarget)
        assertEquals("展开单条泡绝不能重组兄弟泡", initialSibling, siblingCompositions)
        assertTrue(fold.isExpanded("msg-target"))
    }

    @Composable
    private fun IsolatedFoldRow(
        uuid: String,
        text: String,
        fold: LiuliFoldState,
        onComposed: () -> Unit,
    ) {
        val isExpanded by remember(uuid, fold) { derivedStateOf { fold.isExpanded(uuid) } }
        onComposed()
        LiuliFoldableText(
            text = text,
            style = AppTypography.body,
            color = Color.Black,
            revealed = true,
            isUser = false,
            expanded = isExpanded,
            onExpand = { fold.expand(uuid) },
            fadeColor = Color.White,
            maxTextWidth = 260.dp,
        )
    }
}
