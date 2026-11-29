package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.prompt.PromptMacros
import com.situ.aichat.prompt.PromptModulePosition
import com.situ.aichat.prompt.PromptModuleService
import com.situ.aichat.prompt.PromptScene
import com.situ.aichat.prompt.SystemModuleType
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.promptmodule.MACRO_GROUPS as LIULI_MACRO_GROUPS
import com.situ.aichat.ui.liuli.settings.LiuliReplyRuleContent
import com.situ.aichat.ui.promptmodule.MACRO_GROUPS as CLAY_MACRO_GROUPS
import com.situ.aichat.ui.promptmodule.filterVisiblePromptModules
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4（卷一 §7 · E14）：双脸设置页精简与提示词模块隐藏过滤行为测试。
 *
 * - 暖陶 `ReplyRuleSettingsContent` 与琉璃 `LiuliReplyRuleContent` 均不再渲染「消息情绪动画」开关，
 *   但「自然短句口吻」与「表情包」保留完好；
 * - 提示词模块双脸共用过滤 `filterVisiblePromptModules` 排除已退役的 `MOOD_EXPRESSION` 与
 *   `BUSY_REPLY_INSTRUCTION`，保留其他在役模块。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class MoodRetirementSettingsUiTest {

    @get:Rule
    val compose = createComposeRule()

    private fun countText(text: String): Int =
        compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `暖陶聊天与表情页_移除消息情绪动画_保留自然短句口吻与表情包`() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    ReplyRuleSettingsContent(
                        settings = AppSettings(),
                        chatModelIsThinking = false,
                        onSetSegmentRange = { _, _ -> },
                        onSetTemperature = {},
                        onSetTextingTone = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(0, countText("消息情绪动画"))
        assertEquals(1, countText("自然短句口吻"))
        assertEquals(1, countText("允许角色发表情包"))
    }

    @Test
    fun `琉璃聊天与表情页_移除消息情绪动画_保留自然短句口吻与表情包`() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliReplyRuleContent(
                        settings = AppSettings(),
                        chatModelIsThinking = false,
                        onSetSegmentRange = { _, _ -> },
                        onSetTemperature = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(0, countText("消息情绪动画"))
        assertEquals(1, countText("自然短句口吻"))
        assertEquals(1, countText("允许角色发表情包"))
    }

    @Test
    fun `提示词模块显示过滤_隐藏退役的情绪表达与忙碌回复_保留在役模块`() {
        val allDefaults = PromptModuleService.defaultModules()
        val scenes = listOf(null, PromptScene.ONLINE_CHAT, PromptScene.OFFLINE_MEETING, PromptScene.VOICE_CALL)
        for (scene in scenes) {
            val shown = PromptModulePosition.entries.flatMap { pos ->
                filterVisiblePromptModules(allDefaults, pos, scene)
            }
            assertFalse(
                "scene=$scene 不得显示 MOOD_EXPRESSION",
                shown.any { it.systemModuleType == SystemModuleType.MOOD_EXPRESSION },
            )
            assertFalse(
                "scene=$scene 不得显示 BUSY_REPLY_INSTRUCTION",
                shown.any { it.systemModuleType == SystemModuleType.BUSY_REPLY_INSTRUCTION },
            )
        }
        val onlineSuffix = filterVisiblePromptModules(allDefaults, PromptModulePosition.SUFFIX, PromptScene.ONLINE_CHAT)
        assertTrue("在役的 CHAT_FORMAT 必须正常显示", onlineSuffix.any { it.systemModuleType == SystemModuleType.CHAT_FORMAT })
        assertTrue("在役的 RESPONSE_STYLE 必须正常显示", onlineSuffix.any { it.systemModuleType == SystemModuleType.RESPONSE_STYLE })
    }

    @Test
    fun `R1_蓝1_暖陶与琉璃宏插入面板均移除退役MOOD_FORMAT且保留REPLY_SEGMENTS`() {
        val clayMacros = CLAY_MACRO_GROUPS.flatMap { it.macros }
        val liuliMacros = LIULI_MACRO_GROUPS.flatMap { it.macros }

        assertFalse("暖陶宏插入面板不得残留 MOOD_FORMAT", PromptMacros.MOOD_FORMAT in clayMacros)
        assertTrue("暖陶宏插入面板必须保留 REPLY_SEGMENTS", PromptMacros.REPLY_SEGMENTS in clayMacros)

        assertFalse("琉璃宏插入面板不得残留 MOOD_FORMAT", PromptMacros.MOOD_FORMAT in liuliMacros)
        assertTrue("琉璃宏插入面板必须保留 REPLY_SEGMENTS", PromptMacros.REPLY_SEGMENTS in liuliMacros)
        assertEquals("双脸宏插入芯片列表须严格一致", clayMacros, liuliMacros)
    }
}
