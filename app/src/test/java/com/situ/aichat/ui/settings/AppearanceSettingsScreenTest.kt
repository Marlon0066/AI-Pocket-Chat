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
import com.situ.aichat.data.model.GlassTier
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
 * T2-4：外观与语言页（卷二 §4.6）：
 * - 顶部实时效果橱窗存在且随脸切换标识（琉璃 · 通透 / 暖陶纸感）
 * - 暖陶已退役「底部导航栏」节，深浅模式为 3 档胶囊分段，底部合入「语言」行
 * - 琉璃 + API34 显「玻璃质感」；API30 隐藏「玻璃质感」
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class AppearanceSettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun vmWith(skin: AppSkin, tier: GlassTier = GlassTier.SHEER): AppearanceSettingsViewModel {
        val prefs = mockk<SettingsPreferences>(relaxed = true)
        every { prefs.appSkin } returns flowOf(skin)
        every { prefs.glassTier } returns flowOf(tier)
        every { prefs.appearanceMode } returns flowOf(AppearanceMode.LIGHT)
        every { prefs.useDynamicColor } returns flowOf(false)
        every { prefs.bottomNavOpacity } returns flowOf(SettingsPreferences.DEFAULT_BOTTOM_NAV_OPACITY)
        coEvery { prefs.setAppSkin(any()) } returns Unit
        coEvery { prefs.setGlassTier(any()) } returns Unit
        return AppearanceSettingsViewModel(prefs)
    }

    private fun show(skin: AppSkin, tier: GlassTier = GlassTier.SHEER) {
        val vm = vmWith(skin, tier)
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
    fun `琉璃 + API34：含实时效果橱窗与玻璃质感、无底部导航栏、合入语言行`() {
        show(AppSkin.LIULI)
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("琉璃 · 通透").assertExists()
        compose.onNodeWithText("玻璃质感").assertExists()
        compose.onNodeWithText("通透").assertIsSelected()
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
    fun `琉璃 + API30：安卓 13 以下不给玻璃质感节且无底部导航栏`() {
        show(AppSkin.LIULI)
        compose.onNodeWithText("实时效果橱窗").assertExists()
        compose.onNodeWithText("琉璃 · 毛玻璃").assertExists()
        compose.onNodeWithText("琉璃").assertIsSelected()
        compose.onNodeWithText("玻璃质感").assertDoesNotExist()
        compose.onNodeWithText("通透").assertDoesNotExist()
        compose.onNodeWithText("底部导航栏").assertDoesNotExist()
    }
}
