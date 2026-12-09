package com.situ.aichat.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.settings.LiuliMemoryCallbacks
import com.situ.aichat.ui.liuli.settings.LiuliMemoryHubContent
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3（图纸 §7 / E10）：暖陶与琉璃双脸记忆设置页「主动翻看历史与照片」开关卡片、
 * 模型支持/不支持两态注脚文案，以及不支持时绝不置灰仍可点击切换。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class MemorySettingsAgentToggleUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun warmClay_renders_supported_note_and_toggles_switch() {
        val toggled = mutableListOf<Boolean>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MemorySettingsContent(
                            s = AppSettings(agentHistoryRecallEnabled = true),
                            onApplyPreset = {},
                            onSetShortTermLength = {},
                            onSetAutoSummarizeInterval = {},
                            onSetSummaryMaxLength = {},
                            onSetStructuredInterval = {},
                            onSetVectorThreshold = {},
                            onSetMeetingMemoryInjectCount = {},
                            onSetMeetingMemoryMaxLength = {},
                            chatSupportsFullTools = true,
                            onSetAgentHistoryRecallEnabled = { toggled.add(it) },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("主动翻看历史与照片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("当前聊天模型支持完整工具调用，线上可查聊天与照片、线下可查历史回忆").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("主动翻看历史与照片").performClick()
        compose.waitForIdle()
        assertEquals(listOf(false), toggled)
    }

    @Test
    fun warmClay_renders_warning_note_and_keeps_switch_clickable() {
        val toggled = mutableListOf<Boolean>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = true, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MemorySettingsContent(
                            s = AppSettings(agentHistoryRecallEnabled = false),
                            onApplyPreset = {},
                            onSetShortTermLength = {},
                            onSetAutoSummarizeInterval = {},
                            onSetSummaryMaxLength = {},
                            onSetStructuredInterval = {},
                            onSetVectorThreshold = {},
                            onSetMeetingMemoryInjectCount = {},
                            onSetMeetingMemoryMaxLength = {},
                            chatSupportsFullTools = false,
                            onSetAgentHistoryRecallEnabled = { toggled.add(it) },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("当前聊天模型暂不支持完整工具调用，将自动沿用基础记忆检索").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("主动翻看历史与照片").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("不支持工具时开关绝不置灰，点击应仍可开启", listOf(true), toggled)
    }

    @Test
    fun liuli_renders_both_states_and_toggles_switch() {
        val toggled = mutableListOf<Boolean>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliMemoryHubContent(
                        settings = AppSettings(agentHistoryRecallEnabled = true),
                        memoryCallbacks = LiuliMemoryCallbacks(
                            onSetShortTermLength = {},
                            onSetAutoSummarizeInterval = {},
                            onSetSummaryMaxLength = {},
                            onSetStructuredInterval = {},
                            onSetVectorThreshold = {},
                            onSetAgentHistoryRecallEnabled = { toggled.add(it) },
                        ),
                        onBack = {},
                        chatSupportsFullTools = false,
                    )
                }
            }
        }
        compose.onNodeWithText("主动翻看历史与照片").assertIsDisplayed()
        compose.onNodeWithText("当前聊天模型暂不支持完整工具调用，将自动沿用基础记忆检索").assertIsDisplayed()
        compose.onNodeWithText("主动翻看历史与照片").performClick()
        compose.waitForIdle()
        assertEquals(listOf(false), toggled)
    }
}
