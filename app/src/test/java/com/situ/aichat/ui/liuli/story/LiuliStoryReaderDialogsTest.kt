package com.situ.aichat.ui.liuli.story

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.story.ReaderDialog
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4（故事重构卷二 §7）：琉璃 5 支精简对话框测试（`EndingPicker` / `EndingCustom` / `RewriteConfirm` / `RewriteInstruction` / `ChapterSummary`）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderDialogsTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(dialog: ReaderDialog?, chapterSummary: String? = null) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliStoryReaderSheetFace.Dialogs(
                        dialog = dialog,
                        chapterSummary = chapterSummary,
                        onSaveChapterSummary = { calls += "saveSummary:$it" },
                        onDismiss = { calls += "dismiss" },
                        onEnding = { type, detail -> calls += "ending:$type:$detail" },
                        onOpenEndingCustom = { calls += "openEndingCustom" },
                        onOpenRewriteInstruction = { calls += "openRewriteInstruction" },
                        onRewrite = { calls += "rewrite:$it" },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun clickButton(text: String) {
        compose.onNode(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        compose.waitForIdle()
    }

    private fun field() = compose.onAllNodes(hasSetTextAction()).onFirst()

    @Test fun d1_endingPicker_openAiAndCustom() {
        show(ReaderDialog.EndingPicker)
        compose.onNodeWithText("选择结局类型").assertExists()
        clickButton("开放式结局")
        clickButton("AI 自由发挥")
        clickButton("我来指定结局")
        assertEquals(listOf("ending:open:null", "ending:ai:null", "openEndingCustom"), calls)
    }

    @Test fun d2_endingCustom_trimsAndDismisses() {
        show(ReaderDialog.EndingCustom)
        compose.onNodeWithText("描述你想要的结局").assertExists()
        field().performTextInput("  她回来了  ")
        compose.waitForIdle()
        clickButton("确定")
        assertEquals(listOf("ending:custom:她回来了", "dismiss"), calls)
    }

    @Test fun d3_rewriteConfirm_directAndWithInstruction() {
        show(ReaderDialog.RewriteConfirm)
        compose.onNodeWithText("重写本章").assertExists()
        clickButton("直接重写")
        clickButton("补充指令后重写")
        assertEquals(listOf("rewrite:null", "openRewriteInstruction"), calls)
    }

    @Test fun d4_rewriteInstruction_emptyOrText() {
        show(ReaderDialog.RewriteInstruction)
        compose.onNodeWithText("补充重写指令").assertExists()
        clickButton("确认重写")
        assertEquals(listOf("rewrite:null", "dismiss"), calls)
    }

    @Test fun d4_rewriteInstruction_withText() {
        show(ReaderDialog.RewriteInstruction)
        field().performTextInput("换视角")
        compose.waitForIdle()
        clickButton("确认重写")
        assertEquals(listOf("rewrite:换视角", "dismiss"), calls)
    }

    @Test fun d5_chapterSummary_prefillsOldValueAndSavesTrimmed() {
        show(ReaderDialog.ChapterSummary, chapterSummary = "旧小结")
        compose.onNodeWithText("本章小结").assertExists()
        compose.onNodeWithText("旧小结").assertExists()
        field().performTextClearance()
        field().performTextInput(" 新小结 ")
        compose.waitForIdle()
        clickButton("保存")
        assertEquals(listOf("saveSummary:新小结", "dismiss"), calls)
    }

    @Test fun d6_nullDialog_rendersNothing() {
        show(null)
        listOf("选择结局类型", "描述你想要的结局", "重写本章", "补充重写指令", "本章小结")
            .forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        assertEquals(emptyList<String>(), calls)
    }
}
