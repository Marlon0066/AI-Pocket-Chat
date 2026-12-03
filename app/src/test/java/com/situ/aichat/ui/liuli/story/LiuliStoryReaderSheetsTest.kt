package com.situ.aichat.ui.liuli.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.story.StoryChapterDraft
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
 * T2-4（故事重构卷二 §7）：琉璃「上一版」只读回翻弹层测试（已移除退役自由输入弹层）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderSheetsTest {

    @get:Rule
    val compose = createComposeRule()

    private var dismissCount = 0
    private var restoreCount = 0

    private fun host(content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) { content() }
            }
        }
        compose.waitForIdle()
    }

    private fun showDraft(draft: StoryChapterDraft) = host {
        LiuliStoryReaderSheetFace.PreviousDraftSheet(draft = draft, onRestore = { restoreCount++ }, onDismiss = { dismissCount++ })
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private fun button(text: String) = compose.onNode(hasText(text) and isButton)

    @Test fun s1_prevDraft_titleWithDraftTitle_sanitizesLegacyTags() {
        showDraft(StoryChapterDraft(title = "旧的七楼", content = "电梯门开了一半。[mood:tense]"))
        compose.onNodeWithText("上一版 · 旧的七楼").assertExists()
        compose.onNodeWithText("重写前保留的版本，可随时换回").assertExists()
        compose.onNodeWithText("电梯门开了一半。").assertExists()
        compose.onAllNodesWithText("[mood", substring = true).assertCountEquals(0)
    }

    @Test fun s2_prevDraft_blankTitle_showsBaseTitleOnly() {
        showDraft(StoryChapterDraft(title = "  ", content = "电梯门开了一半。"))
        compose.onNodeWithText("上一版").assertExists()
        compose.onAllNodesWithText("上一版 · ", substring = true).assertCountEquals(0)
    }

    @Test fun s3_prevDraft_restoreRequiresConfirm() {
        showDraft(StoryChapterDraft(title = "旧的七楼", content = "电梯门开了一半。"))
        button("换回这一版").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("换回上一版？").assertExists()
        assertEquals(0, restoreCount)
        button("换回").performClick()
        compose.waitForIdle()
        assertEquals(1, restoreCount)
    }
}
