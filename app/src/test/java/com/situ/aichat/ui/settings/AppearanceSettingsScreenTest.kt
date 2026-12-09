package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2：外观与语言页（卷二 §4.1）：
 * - 顶部实时效果橱窗存在且随脸切换标识（琉璃通透 / 暖陶纸感）
 * - 暖陶/琉璃与 API 30/34 均已移除「玻璃质感」节与「底部导航栏」节
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class AppearanceSettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun vmWith(skin: AppSkin): AppearanceSettingsViewModel {
        val prefs = mockk<SettingsPreferences>(relaxed = true)
        every { prefs.appSkin } returns flowOf(skin)
        every { prefs.appearanceMode } returns flowOf(AppearanceMode.LIGHT)
        every { prefs.useDynamicColor } returns flowOf(false)
        every { prefs.bottomNavOpacity } returns flowOf(SettingsPreferences.DEFAULT_BOTTOM_NAV_OPACITY)
        coEvery { prefs.setAppSkin(any()) } returns Unit
        return AppearanceSettingsViewModel(prefs)
    }

    private fun show(skin: AppSkin) {
        val vm = vmWith(skin)
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = skin) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    AppearanceSettingsScreen(onBack = {}, viewModel = vm)
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `琉璃 + API34：含实时效果橱窗琉璃通透、无玻璃质感与底部导航栏、合入语言行`() {
        show(AppSkin.LIULI)
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("琉璃通透").assertExists()
        compose.onNodeWithText("玻璃质感").assertDoesNotExist()
        compose.onNodeWithText("通透").assertDoesNotExist()
        compose.onNodeWithText("底部导航栏").assertDoesNotExist()
        compose.onNodeWithText("琉璃").assertIsSelected()
        compose.onNodeWithText("浅色").performScrollTo().assertIsSelected()
        assertTrue(compose.onAllNodesWithText("语言").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `暖陶 + API34：含实时效果橱窗暖陶纸感、已移除底部导航栏与玻璃质感`() {
        show(AppSkin.CLAY)
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("暖陶纸感").assertExists()
        compose.onNodeWithText("底部导航栏").assertDoesNotExist()
        compose.onNodeWithText("暖陶").assertIsSelected()
        compose.onNodeWithText("玻璃质感").assertDoesNotExist()
        compose.onNodeWithText("通透").assertDoesNotExist()
        assertTrue(compose.onAllNodesWithText("语言").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    @Config(sdk = [30], qualifiers = "zh-rCN-w411dp-h891dp")
    fun `琉璃 + API30：无玻璃质感节、橱窗固定琉璃通透且无底部导航栏`() {
        show(AppSkin.LIULI)
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("琉璃通透").assertExists()
        compose.onNodeWithText("琉璃").assertIsSelected()
        compose.onNodeWithText("玻璃质感").assertDoesNotExist()
        compose.onNodeWithText("毛玻璃").assertDoesNotExist()
        compose.onNodeWithText("通透").assertDoesNotExist()
        compose.onNodeWithText("底部导航栏").assertDoesNotExist()
    }
}
