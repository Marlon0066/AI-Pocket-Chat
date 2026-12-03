package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.contextlog.model.parseStructuredJsonOrNull
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2（状态与日志重构·卷一 §7 · E5）：
 * 验证 [LogStructuredCard] 无损渲染友好键+原键、未知键保留、布尔胶囊、空列表、null、超 5 项数组折叠展开与复制回调。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LogStructuredCardContentTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rendersAllFieldTypesLosslesslyAndTriggersCopyCallback() {
        val raw = """
            {
              "mood": "开心",
              "mystery_key": "保留值",
              "confirmed": true,
              "empty_tags": [],
              "missing": null
            }
        """.trimIndent()
        val node = parseStructuredJsonOrNull(raw)!!
        var copied: String? = null

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                AIPocketChatTheme {
                    LogStructuredCard(
                        node = node,
                        rawJson = raw,
                        onCopyRaw = { copied = it },
                    )
                }
            }
        }

        compose.onNodeWithText("心情").assertIsDisplayed()
        compose.onNodeWithText("mood").assertIsDisplayed()
        compose.onNodeWithText("开心").assertIsDisplayed()
        compose.onNodeWithText("mystery_key").assertIsDisplayed()
        compose.onNodeWithText("保留值").assertIsDisplayed()
        compose.onNodeWithText("是").assertIsDisplayed()
        compose.onNodeWithText("空列表（0 项）").assertIsDisplayed()
        compose.onNodeWithText("无").assertIsDisplayed()

        compose.onNodeWithContentDescription("复制原始 JSON").performClick()
        assertEquals(raw, copied)
    }

    @Test
    fun objectArrayOver5Items_collapsesByDefaultAndExpandsOnClick() {
        val itemsJson = (1..7).joinToString(",") { """{"title":"条目$it"}""" }
        val raw = """{"items":[$itemsJson]}"""
        val node = parseStructuredJsonOrNull(raw)!!

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                AIPocketChatTheme {
                    LogStructuredCard(
                        node = node,
                        rawJson = raw,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            }
        }

        compose.onNodeWithText("条目5").assertExists()
        compose.onNodeWithText("条目6").assertDoesNotExist()
        compose.onNodeWithText("展开其余 2 项").performClick()
        compose.onNodeWithText("条目6").assertExists()
        compose.onNodeWithText("条目7").assertExists()
        compose.onNodeWithText("收起多余项").assertExists()
    }

    @Test
    fun searchHitInCollapsedItems_autoExpandsAndCanBeCollapsedManually() {
        val itemsJson = (1..7).joinToString(",") { """{"title":"条目$it"}""" }
        val raw = """{"items":[$itemsJson]}"""
        val node = parseStructuredJsonOrNull(raw)!!

        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                AIPocketChatTheme {
                    LogStructuredCard(
                        node = node,
                        rawJson = raw,
                        highlightQuery = "条目6",
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            }
        }

        // 命中折叠项时自动展开
        compose.onNodeWithText("条目6").assertExists()
        // 手动点「收起多余项」必须真正收起（防死按钮回归）
        compose.onNodeWithText("收起多余项").performScrollTo().performClick()
        compose.onNodeWithText("条目6").assertDoesNotExist()
        compose.onNodeWithText("展开其余 2 项").assertExists()
    }

    @Test
    fun emptyJsonObject_showsNoneInsteadOfEmptyList() {
        val node = parseStructuredJsonOrNull("{}")!!
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                AIPocketChatTheme {
                    LogStructuredCard(node = node, rawJson = "{}")
                }
            }
        }
        compose.onNodeWithText("结构化数据 · 0 项").assertIsDisplayed()
        compose.onNodeWithText("无").assertIsDisplayed()
        compose.onNodeWithText("空列表（0 项）").assertDoesNotExist()
    }
}
