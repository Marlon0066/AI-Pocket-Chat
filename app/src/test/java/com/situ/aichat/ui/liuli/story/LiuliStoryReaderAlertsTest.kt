package com.situ.aichat.ui.liuli.story

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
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
 * T2-4（故事重构卷二 §7）：琉璃阅读器错误提示框（可重试失败 / 不可重试失败；已移除退役 askNext 弹窗）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliStoryReaderAlertsTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmCount = 0
    private var dismissCount = 0

    private fun show(title: String, body: String, confirmText: String, dismissText: String?) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliStoryReaderSheetFace.ReaderAlert(
                        onDismissRequest = { dismissCount++ },
                        title = title,
                        body = body,
                        confirmText = confirmText,
                        onConfirm = { confirmCount++ },
                        dismissText = dismissText,
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun clickButton(text: String) {
        compose.onNode(hasText(text) and isButton).performClick()
        compose.waitForIdle()
    }

    @Test fun a1_retryableFailure_showsRetryAndConfirmButtons() {
        show("提示", "生成失败", confirmText = "重试", dismissText = "确定")
        compose.onNode(hasText("重试") and isButton).assertExists()
        compose.onNode(hasText("确定") and isButton).assertExists()
        clickButton("重试")
        assertEquals(1, confirmCount)
    }

    @Test fun a2_nonRetryableFailure_onlyConfirmButton() {
        show("提示", "操作失败", confirmText = "确定", dismissText = null)
        compose.onAllNodes(isButton).assertCountEquals(1)
        compose.onNode(hasText("确定") and isButton).assertExists()
    }
}
