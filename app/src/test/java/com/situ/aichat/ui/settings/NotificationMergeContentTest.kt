package com.situ.aichat.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.notification.CalendarReminderMode
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * T2-3（暖陶脸 + 仓库原子双写）：通知与后台保障合页（卷二 §4.5 / E7）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class NotificationMergeContentTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test fun 暖陶合页_保障卡双态_分段条_免打扰弹层与动态圈子合并开关() {
        val batteryExempt = mutableStateOf(false)
        val globalOn = mutableStateOf(true)
        val quietOn = mutableStateOf(true)
        val calls = mutableMapOf<String, Any>()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    NotificationSettingsContent(
                        hasPermission = true,
                        batteryExempt = batteryExempt.value,
                        globalEnabled = globalOn.value,
                        quietHoursEnabled = quietOn.value,
                        quietHoursStart = 1380,
                        quietHoursEnd = 450,
                        worldSystemEnabled = true,
                        worldTier = AppSettings.WORLD_NOTIFICATION_GENTLE,
                        calendarMode = CalendarReminderMode.BOTH,
                        economyTier = EconomyNotificationTier.BRIEF,
                        milestoneEnabled = true,
                        momentCircleEnabled = true,
                        storyFinishedEnabled = true,
                        meetingReminderEnabled = true,
                        redPacketExpiringEnabled = true,
                        characters = emptyList(),
                        disabledIds = emptySet(),
                        onGrantPermission = {},
                        onOpenSystemSettings = {},
                        onRequestBatteryExemption = { calls["exempt"] = true },
                        onOpenAutoStart = { calls["autostart"] = true },
                        onSetGlobalEnabled = { calls["global"] = it },
                        onSetQuietHoursEnabled = { calls["quiet"] = it },
                        onSetQuietHoursStart = { calls["start"] = it },
                        onSetQuietHoursEnd = { calls["end"] = it },
                        onSetWorldTier = { calls["world"] = it },
                        onSetCalendarMode = { calls["calendar"] = it },
                        onSetEconomyTier = { calls["economy"] = it },
                        onSetMilestoneEnabled = {},
                        onSetMomentCircleEnabled = { calls["momentCircle"] = it },
                        onSetStoryFinishedEnabled = {},
                        onSetMeetingReminderEnabled = {},
                        onSetRedPacketExpiringEnabled = {},
                        onSetCharacterEnabled = { _, _ -> },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("建议开启后台省电白名单").assertExists()
        compose.onNodeWithText("去豁免").performClick()
        compose.waitForIdle()
        assertEquals(true, calls["exempt"])

        compose.runOnIdle { batteryExempt.value = true }
        compose.waitForIdle()
        compose.onNodeWithText("后台准时保障已就绪").assertExists()

        // 点击单行深夜免打扰打开暖陶弹层
        compose.onNodeWithText("23:00 – 07:30").assertExists()
        compose.onNodeWithText("深夜免打扰").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("23:00 – 次日 07:30").assertExists()

        // 切回主页面测试三组胶囊与动态圈子单开关
        compose.runOnIdle { quietOn.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("克制").performScrollTo().assertIsSelected()
        compose.onNodeWithText("系统+角色").performScrollTo().assertIsSelected()
        compose.onNodeWithText("含金额").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(EconomyNotificationTier.DETAILED, calls["economy"])

        compose.onNodeWithText("动态圈子通知").performScrollTo().assertIsOn().performClick()
        compose.waitForIdle()
        assertEquals(false, calls["momentCircle"])

        // 总开关关时禁用世界分段
        compose.runOnIdle { globalOn.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("全部").performScrollTo().assertIsNotEnabled()
    }

    @Test fun 卷四_暖陶通知页世界系统关闭时隐藏世界动态提醒分段() {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    NotificationSettingsContent(
                        hasPermission = true,
                        batteryExempt = true,
                        globalEnabled = true,
                        quietHoursEnabled = false,
                        quietHoursStart = 1380,
                        quietHoursEnd = 450,
                        worldSystemEnabled = false,
                        worldTier = AppSettings.WORLD_NOTIFICATION_GENTLE,
                        calendarMode = CalendarReminderMode.BOTH,
                        economyTier = EconomyNotificationTier.BRIEF,
                        milestoneEnabled = true,
                        momentCircleEnabled = true,
                        storyFinishedEnabled = true,
                        meetingReminderEnabled = true,
                        redPacketExpiringEnabled = true,
                        characters = emptyList(),
                        disabledIds = emptySet(),
                        onGrantPermission = {},
                        onOpenSystemSettings = {},
                        onRequestBatteryExemption = {},
                        onOpenAutoStart = {},
                        onSetGlobalEnabled = {},
                        onSetQuietHoursEnabled = {},
                        onSetQuietHoursStart = {},
                        onSetQuietHoursEnd = {},
                        onSetWorldTier = {},
                        onSetCalendarMode = {},
                        onSetEconomyTier = {},
                        onSetMilestoneEnabled = {},
                        onSetMomentCircleEnabled = {},
                        onSetStoryFinishedEnabled = {},
                        onSetMeetingReminderEnabled = {},
                        onSetRedPacketExpiringEnabled = {},
                        onSetCharacterEnabled = { _, _ -> },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("世界动态提醒").assertDoesNotExist()
        compose.onNodeWithText("日历日程提醒").performScrollTo().assertExists()
    }

    @Test fun 仓库原子双写动态圈子开关同时收敛两键() = runBlocking {
        val ds = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { File(tempFolder.newFolder(), "notif_merge.preferences_pb") },
        )
        val repo = SettingsRepository(ds)
        // 制造历史分歧态
        repo.setMomentNewPostNotificationEnabled(true)
        repo.setNotifMomentInteractionEnabled(false)
        val split = repo.getAppSettings()
        assertTrue(split.momentNewPostNotificationEnabled)
        assertFalse(split.notifMomentInteractionEnabled)

        // 关闭一次，双键同时变 false
        repo.setMomentNotificationsEnabled(false)
        val off = repo.getAppSettings()
        assertFalse(off.momentNewPostNotificationEnabled)
        assertFalse(off.notifMomentInteractionEnabled)

        // 再打开，双键同时变 true
        repo.setMomentNotificationsEnabled(true)
        val on = repo.getAppSettings()
        assertTrue(on.momentNewPostNotificationEnabled)
        assertTrue(on.notifMomentInteractionEnabled)
    }
}
