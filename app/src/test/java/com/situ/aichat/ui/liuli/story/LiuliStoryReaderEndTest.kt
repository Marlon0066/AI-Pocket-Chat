package com.situ.aichat.ui.liuli.story

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4（故事重构卷二 §7）：琉璃极简章末推进卡与完结续篇卡测试（`LiuliStoryMinimalContinueCard` / `LiuliStoryCompletedContinueCard`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderEndTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = darkTheme, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Column(Modifier.fillMaxSize().padding(16.dp)) { content() }
                }
            }
        }
    }

    @Test
    fun e1_minimalContinueCard_switchesLabelAndSubmitsDirection() {
        val continued = mutableListOf<String>()
        show {
            LiuliStoryMinimalContinueCard(
                chapterId = "c2",
                chapterNumber = 2,
                isDark = false,
                canRewrite = true,
                canViewPreviousDraft = false,
                onContinue = { continued += it },
                onRewrite = {},
                onViewPreviousDraft = {},
                onWriteEnding = {},
            )
        }

        compose.onNodeWithText("接下来怎么发展？").assertIsDisplayed()
        compose.onNodeWithText("第2章已读完").assertIsDisplayed()
        compose.onNodeWithText("继续写第3章").assertIsDisplayed().performClick()
        assertEquals(listOf(""), continued)

        compose.onNode(hasSetTextAction()).performTextInput("去天台看烟花")
        compose.onNodeWithText("按走向写第3章").assertIsDisplayed().performClick()
        assertEquals(listOf("", "去天台看烟花"), continued)
        compose.onNodeWithText("继续写第3章").assertIsDisplayed()
    }

    @Test
    fun e2_minimalContinueCard_secondaryActionsAndPreviousDraftGate() {
        var rewrite = 0
        var prevDraft = 0
        var ending = 0
        show(darkTheme = true) {
            LiuliStoryMinimalContinueCard(
                chapterId = "c2",
                chapterNumber = 2,
                isDark = true,
                canRewrite = true,
                canViewPreviousDraft = true,
                onContinue = {},
                onRewrite = { rewrite++ },
                onViewPreviousDraft = { prevDraft++ },
                onWriteEnding = { ending++ },
            )
        }

        compose.onNodeWithText("重写本章").performClick()
        compose.onNodeWithText("上一版").performClick()
        compose.onNodeWithText("写大结局").performClick()
        assertEquals(1, rewrite)
        assertEquals(1, prevDraft)
        assertEquals(1, ending)
    }

    @Test
    fun e3_completedContinueCard_showsContinueArcAndPreviousDraft() {
        var arc = 0
        var prevDraft = 0
        show {
            LiuliStoryCompletedContinueCard(
                isDark = false,
                canViewPreviousDraft = true,
                onContinueArc = { arc++ },
                onViewPreviousDraft = { prevDraft++ },
            )
        }

        compose.onNodeWithText("全书已完结").assertIsDisplayed()
        compose.onNodeWithText("开启续篇").performClick()
        compose.onNodeWithText("上一版").performClick()
        assertEquals(1, arc)
        assertEquals(1, prevDraft)
    }
}
