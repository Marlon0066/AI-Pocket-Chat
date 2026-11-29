package com.situ.aichat.ui.liuli.onboarding

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.onboarding.agreementSections
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Haze 2.1 卷一 T2-5（E3 · E7 · E8 · E9）：首启琉璃协议页、五页欢迎引导与双脸分派行为测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliOnboardingScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    private fun render(skin: AppSkin = AppSkin.LIULI, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = dark, skin = skin) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    content()
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun liuliEula_requiresScrollToBottom_locksEnabledOnScrollBack_andShowsDeclineDialog() {
        var accepted = 0
        render { LiuliEulaScreen(onAccept = { accepted++ }) }

        // 1. 初始未滚到底：同意按钮禁用，点击不触发 onAccept
        compose.onNodeWithText("用户协议与免责声明").assertIsDisplayed()
        compose.onNodeWithText("同意并继续").assertIsNotEnabled()
        compose.onNodeWithText("同意并继续").performClick()
        compose.waitForIdle()
        assertEquals("未滚到底绝不触发 onAccept", 0, accepted)

        // 2. 点击「不同意」弹出 LiuliDialog 并可关闭
        compose.onNodeWithText("不同意").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("无法继续").assertIsDisplayed()
        compose.onNodeWithText("我知道了").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("无法继续").assertDoesNotExist()

        // 3. 滚到底解锁（总项数 = 头部 1 + 9 条款 + 尾项 1 = 11，末项索引 = agreementSections.size + 1）
        val lastIndex = agreementSections.size + 1
        compose.onNodeWithTag(LIULI_EULA_LIST_TAG).performScrollToIndex(lastIndex)
        compose.waitForIdle()
        compose.onNodeWithText("同意并继续").assertIsEnabled()

        // 4. 滚回顶部后永久锁存仍可用，点击触发 onAccept 恰一次
        compose.onNodeWithTag(LIULI_EULA_LIST_TAG).performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithText("同意并继续").assertIsEnabled()
        compose.onNodeWithText("同意并继续").performClick()
        compose.waitForIdle()
        assertEquals("滚底解锁后点击应触发 onAccept 恰一次", 1, accepted)
    }

    @Test fun liuliOnboarding_pagesToReliability_swapsScreen_backReturns_andLaterCompletes() {
        var completed = 0
        var backDispatcher: OnBackPressedDispatcher? = null
        render {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            LiuliOnboardingScreen(onComplete = { completed++ })
        }

        // 第 1 页（索引 0）
        compose.onNodeWithText("你的 AI 虚拟伴侣").assertIsDisplayed()

        // 连续左滑 3 次到达第 4 页（索引 3「准备好了吗」）
        repeat(3) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        compose.onNodeWithText("开始体验").assertIsDisplayed()

        // 点「开始体验」翻到第 5 页（后台可靠性）
        compose.onNodeWithText("开始体验").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("让 TA 准时找到你").assertIsDisplayed()
        compose.onNodeWithText("稍后再说").assertIsDisplayed()

        // 点「去设置」分支互换出 LiuliBackgroundReliabilityScreen，底层引导标题不在语义树
        compose.onNodeWithText("去设置").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("后台运行保障").assertIsDisplayed()
        compose.onNodeWithText("让 TA 准时找到你").assertDoesNotExist()

        // 系统返回键退回第 5 页而非退出
        compose.runOnUiThread { checkNotNull(backDispatcher).onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("让 TA 准时找到你").assertIsDisplayed()
        compose.onNodeWithText("后台运行保障").assertDoesNotExist()

        // 点「稍后再说」触发 onComplete 恰一次
        compose.onNodeWithText("稍后再说").performClick()
        compose.waitForIdle()
        assertEquals("点「稍后再说」应触发 onComplete 恰一次", 1, completed)
    }

    @Test fun skinnedEula_dispatchesByAppSkin_liuliVsClay() {
        render(skin = AppSkin.LIULI) { SkinnedEulaScreen(onAccept = {}) }
        compose.onNodeWithTag(LIULI_EULA_SCREEN_TAG).assertExists()
        compose.onNodeWithText("用户协议与免责声明").assertIsDisplayed()
    }

    @Test fun skinnedEula_claySkinUsesClayScreen() {
        render(skin = AppSkin.CLAY) { SkinnedEulaScreen(onAccept = {}) }
        compose.onNodeWithTag(LIULI_EULA_SCREEN_TAG).assertDoesNotExist()
        compose.onNodeWithText("用户协议与免责声明").assertIsDisplayed()
    }

    @Test fun skinnedOnboarding_dispatchesByAppSkin_liuliVsClay() {
        render(skin = AppSkin.LIULI) { SkinnedOnboardingScreen(onComplete = {}) }
        compose.onNodeWithTag(LIULI_ONBOARDING_SCREEN_TAG).assertExists()
        compose.onNodeWithText("你的 AI 虚拟伴侣").assertIsDisplayed()
    }

    @Test fun skinnedOnboarding_claySkinUsesClayScreen() {
        render(skin = AppSkin.CLAY) { SkinnedOnboardingScreen(onComplete = {}) }
        compose.onNodeWithTag(LIULI_ONBOARDING_SCREEN_TAG).assertDoesNotExist()
        compose.onNodeWithText("你的 AI 虚拟伴侣").assertIsDisplayed()
    }
}
