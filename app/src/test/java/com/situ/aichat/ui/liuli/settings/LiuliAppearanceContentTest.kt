package com.situ.aichat.ui.liuli.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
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
 * T2-3：琉璃外观页内容层（卷二 §4.1：已移除玻璃质感节与安卓 12 置灰提示，橱窗固定「琉璃通透」）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliAppearanceContentTest {

    @get:Rule
    val compose = createComposeRule()

    private val skin = mutableStateOf(AppSkin.LIULI)
    private val mode = mutableStateOf(AppearanceMode.SYSTEM)
    private val calls = mutableMapOf<String, Any>()

    private fun show() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliAppearanceContent(
                        skin = skin.value,
                        mode = mode.value,
                        onSetSkin = { calls["skin"] = it },
                        onSetMode = { calls["mode"] = it },
                        onSelectLanguage = { calls["lang"] = it },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun 主题两张脸都在且只有当前脸被选中() {
        show()
        compose.onNodeWithText("琉璃").assertIsSelected()
        compose.onNodeWithText("暖陶").assertIsNotSelected()
    }

    @Test fun 点另一张脸恰回调一次带新值() {
        show()
        compose.onNodeWithText("暖陶").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AppSkin.CLAY, calls["skin"])
    }

    @Test fun 玻璃质感与安卓13以下置灰提示已彻底移除() {
        show()
        compose.onNodeWithText("玻璃质感").assertDoesNotExist()
        compose.onNodeWithText("毛玻璃").assertDoesNotExist()
        compose.onNodeWithText("标准").assertDoesNotExist()
        compose.onNodeWithText("通透").assertDoesNotExist()
    }

    @Test fun 深浅模式三段与切换回调() {
        show()
        compose.onNodeWithText("跟随系统").performScrollTo().assertIsSelected()
        compose.onNodeWithText("深色").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AppearanceMode.DARK, calls["mode"])
    }

    @Test fun 动态取色假开关已下架() {
        show()
        compose.onNodeWithText("动态取色").assertDoesNotExist()
    }

    @Test fun 底栏不透明度节琉璃不做() {
        show()
        compose.onNodeWithText("底部导航栏").assertDoesNotExist()
    }

    @Test fun 顶部实时橱窗固定琉璃通透且底部语言切换入口齐备() {
        show()
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("琉璃通透").assertExists()
        compose.onNodeWithText("简体中文").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("English").performClick()
        compose.waitForIdle()
        assertEquals("en", calls["lang"])
    }
}
