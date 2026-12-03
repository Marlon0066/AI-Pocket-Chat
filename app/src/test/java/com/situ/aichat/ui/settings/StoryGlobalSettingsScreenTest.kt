package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.settings.LiuliStoryGlobalSettingsContent
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 故事重构卷三 T2-2：故事全局设置双脸屏测（整理周期 3–30 滑块与 Claude 缓存保鲜 4 档分段器）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class StoryGlobalSettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 暖陶全局设置_渲染整理周期与Claude四档并可切换() {
        val pickedTtls = mutableListOf<String>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    StoryGlobalSettingsContent(
                        settings = AppSettings(
                            storyArchiveInterval = 12,
                            storyClaudeCacheTtl = AppSettings.STORY_CLAUDE_CACHE_TTL_AUTO,
                        ),
                        isThinking = false,
                        onSetArchiveInterval = {},
                        onSetClaudeCacheTtl = { pickedTtls += it },
                        onSetTemperature = {},
                        onOpenField = {},
                        onResetDefaults = {},
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("记忆整理与省流").assertExists()
        compose.onNodeWithText("自动整理《故事总档》周期").assertExists()
        compose.onNodeWithText("每 12 章").assertExists()
        compose.onNodeWithText("Claude 缓存保鲜档").assertExists()
        listOf("智能", "5分钟", "1小时", "关闭").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("1小时").performClick()
        compose.waitForIdle()
        assertEquals(listOf(AppSettings.STORY_CLAUDE_CACHE_TTL_1H), pickedTtls)
    }

    @Test
    fun 琉璃全局设置_渲染整理周期与Claude四档并可切换() {
        val pickedTtls = mutableListOf<String>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliStoryGlobalSettingsContent(
                        settings = AppSettings(
                            storyArchiveInterval = 15,
                            storyClaudeCacheTtl = AppSettings.STORY_CLAUDE_CACHE_TTL_5M,
                        ),
                        isThinking = false,
                        onSetTemperature = {},
                        onOpenField = {},
                        onBack = {},
                        onSetArchiveInterval = {},
                        onSetClaudeCacheTtl = { pickedTtls += it },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("记忆整理与省流").assertExists()
        compose.onNodeWithText("每 15 章").assertExists()
        compose.onNodeWithText("固定 5 分钟短效缓存，适合快速连续生成").assertExists()
        compose.onNodeWithText("关闭").performClick()
        compose.waitForIdle()
        assertEquals(listOf(AppSettings.STORY_CLAUDE_CACHE_TTL_OFF), pickedTtls)
    }
}
