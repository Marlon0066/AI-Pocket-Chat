package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.settings.LiuliCompanionSettingsContent
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-4：「日常陪伴」五合一设置页双脸行为测试（卷二 §4.7）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class CompanionSettingsContentTest {

    @get:Rule
    val compose = createComposeRule()

    @Test fun 暖陶五组父子置灰联动与日历权限卡() {
        val calls = mutableMapOf<String, Any>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    CompanionSettingsContent(
                        settings = AppSettings(
                            growthSystemEnabled = false,
                            scheduleSystemEnabled = true,
                            crossCharacterLevel = 1,
                            petSystemEnabled = false,
                            currencySystemEnabled = false,
                        ),
                        calendarIntegrationEnabled = true,
                        calendarActionConfirmation = true,
                        calendarGranted = false,
                        debugBuild = true,
                        onSetGrowthEnabled = {},
                        onSetRelationshipAdvance = {},
                        onSetScheduleEnabled = {},
                        onSetCrossCharacterLevel = { calls["cross"] = it },
                        onSetPetEnabled = {},
                        onSetPetDiaryAutoGenerate = {},
                        onSetCurrencyEnabled = {},
                        onSetProactiveGift = {},
                        onSetCalendarIntegration = {},
                        onSetCalendarActionConfirmation = {},
                        onRequestCalendarPermission = { calls["grantCal"] = true },
                        onOpenSystemSettings = {},
                        onOpenObservatory = { calls["obs"] = true },
                        onBack = {},
                        onSetWorldEnabled = { calls["world"] = it },
                    )
                }
            }
        }
        compose.waitForIdle()

        // 成长关 → 自动关系进化可见置灰；内核观测台 debug 可点
        compose.onNodeWithText("自动关系进化").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("内核观测台（仅 debug）").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["obs"])

        // 日程开 → 4 格串门分段在场且可点
        compose.onNodeWithText("偶尔约").performScrollTo().assertIsSelected()
        compose.onNodeWithText("经常约").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(2, calls["cross"])

        // 宠物与钱包关 → 子开关保持可见置灰
        compose.onNodeWithText("宠物日记自动生成").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("角色主动送礼").performScrollTo().assertIsNotEnabled()

        // 日历开 + 未授权 → 隐私提示与授权按钮可见可点
        compose.onNodeWithText("授予日历权限").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["grantCal"])

        // 卷四第 ⑥ 组：世界系统总开关与保留数据脚注在场且点击回调 onSetWorldEnabled
        compose.onNodeWithText("关闭后保留全部已有世界数据与角色归属，不再在后台消耗性能；随时开启即可无损恢复。")
            .performScrollTo().assertExists()
        compose.onNodeWithText("小城生活、角色跨城互动、动态页世界卡与聊天位置胶囊")
            .performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["world"])
    }

    @Test fun 琉璃五组与日程关闭时隐藏串门分段() {
        val calls = mutableMapOf<String, Any>()
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliCompanionSettingsContent(
                        settings = AppSettings(
                            growthSystemEnabled = true,
                            scheduleSystemEnabled = false,
                            petSystemEnabled = true,
                            currencySystemEnabled = true,
                        ),
                        calendarIntegrationEnabled = false,
                        calendarActionConfirmation = true,
                        calendarGranted = true,
                        debugBuild = false,
                        onSetGrowthEnabled = {},
                        onSetRelationshipAdvance = { calls["rel"] = it },
                        onSetScheduleEnabled = {},
                        onSetCrossCharacterLevel = {},
                        onSetPetEnabled = {},
                        onSetPetDiaryAutoGenerate = {},
                        onSetCurrencyEnabled = {},
                        onSetProactiveGift = {},
                        onSetCalendarIntegration = {},
                        onSetCalendarActionConfirmation = {},
                        onRequestCalendarPermission = {},
                        onOpenSystemSettings = {},
                        onOpenObservatory = {},
                        onBack = {},
                        onSetWorldEnabled = { calls["world"] = it },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("内核观测台（仅 debug）").assertDoesNotExist()
        compose.onNodeWithText("不串门").assertDoesNotExist()
        compose.onNodeWithText("授予日历权限").assertDoesNotExist()
        compose.onNodeWithText("操作确认").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("关闭后保留全部已有世界数据与角色归属，不再在后台消耗性能；随时开启即可无损恢复。")
            .performScrollTo().assertExists()
        compose.onNodeWithText("小城生活、角色跨城互动、动态页世界卡与聊天位置胶囊")
            .performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["world"])
    }
}
