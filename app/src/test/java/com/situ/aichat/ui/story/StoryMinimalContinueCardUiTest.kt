package com.situ.aichat.ui.story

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
import com.situ.aichat.story.StoryPlainProseParser
import com.situ.aichat.story.StoryProseBlock
import com.situ.aichat.story.StoryReaderTypography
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
 * T2-3（故事重构卷二 §7）：暖陶极简章末推进卡、完结续篇卡与纯纸本段落渲染 UI 测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class StoryMinimalContinueCardUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = darkTheme, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Column(Modifier.fillMaxSize().padding(16.dp)) { content() }
                }
            }
        }
    }

    @Test
    fun blankInputShowsContinueNext_typingSwitchesLabelAndClearsOnSubmit() {
        val continued = mutableListOf<String>()
        show {
            StoryMinimalContinueCard(
                chapterId = "ch5",
                chapterNumber = 5,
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
        compose.onNodeWithText("第5章已读完").assertIsDisplayed()
        compose.onNodeWithText("继续写第6章").assertIsDisplayed()
        compose.onNodeWithText("上一版").assertDoesNotExist()

        // 留空点击 1 步回调空串
        compose.onNodeWithText("继续写第6章").performClick()
        assertEquals(listOf(""), continued)

        // 输入走向后主按钮切为「按走向写第6章」，点击回调原文并清空输入
        compose.onNode(hasSetTextAction()).performTextInput("让她先开口")
        compose.onNodeWithText("按走向写第6章").assertIsDisplayed().performClick()
        assertEquals(listOf("", "让她先开口"), continued)
        compose.onNodeWithText("继续写第6章").assertIsDisplayed()
    }

    @Test
    fun secondaryActionsRespectPreviousDraftVisibilityAndFireCallbacks() {
        var rewrite = 0
        var prevDraft = 0
        var ending = 0
        show(darkTheme = true) {
            StoryMinimalContinueCard(
                chapterId = "ch5",
                chapterNumber = 5,
                isDark = true,
                canRewrite = true,
                canViewPreviousDraft = true,
                onContinue = {},
                onRewrite = { rewrite++ },
                onViewPreviousDraft = { prevDraft++ },
                onWriteEnding = { ending++ },
            )
        }

        compose.onNodeWithText("重写本章").assertIsDisplayed().performClick()
        compose.onNodeWithText("上一版").assertIsDisplayed().performClick()
        compose.onNodeWithText("写大结局").assertIsDisplayed().performClick()
        assertEquals(1, rewrite)
        assertEquals(1, prevDraft)
        assertEquals(1, ending)
    }

    @Test
    fun completedCardShowsContinueArcAndOptionalPreviousDraft() {
        var arc = 0
        var prevDraft = 0
        show {
            StoryCompletedContinueCard(
                isDark = false,
                canViewPreviousDraft = true,
                onContinueArc = { arc++ },
                onViewPreviousDraft = { prevDraft++ },
            )
        }

        compose.onNodeWithText("全书已完结").assertIsDisplayed()
        compose.onNodeWithText("还可以随时开启续篇，继续这段故事").assertIsDisplayed()
        compose.onNodeWithText("开启续篇").performClick()
        compose.onNodeWithText("上一版").performClick()
        assertEquals(1, arc)
        assertEquals(1, prevDraft)
    }

    @Test
    fun plainProseParagraphRendersStrippedLegacyTextWithoutRawTags() {
        val raw = "[text:angry]夜雨敲打着玻璃窗。[/text]\n［text:thought］她没有回头。［/text］"
        val blocks = StoryPlainProseParser.parse(raw)
        show {
            blocks.forEach { block ->
                val p = block.kind as StoryProseBlock.Kind.Paragraph
                StoryProseParagraph(
                    text = p.text,
                    isFirstParagraph = block.isFirstParagraph,
                    isDark = false,
                    typography = StoryReaderTypography.forIndex(1),
                )
            }
        }

        compose.onNodeWithText("夜雨敲打着玻璃窗。").assertIsDisplayed()
        compose.onNodeWithText("她没有回头。").assertIsDisplayed()
        compose.onNodeWithText("[text:angry]", substring = true).assertDoesNotExist()
        compose.onNodeWithText("［text:thought］", substring = true).assertDoesNotExist()
    }
}
