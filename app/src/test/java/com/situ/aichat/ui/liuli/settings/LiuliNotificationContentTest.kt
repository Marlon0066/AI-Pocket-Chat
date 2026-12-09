package com.situ.aichat.ui.liuli.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.notification.CalendarReminderMode
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3（琉璃脸）：通知与后台保障合页内容层（卷二 §4.5 / E7）：
 * - 顶部后台保活状态卡未豁免/已豁免双态
 * - 3 组胶囊分段条替代原 9 行单选并动态展示说明
 * - 单行深夜免打扰点开弹层选时，滑杆松手才写库且吸附 30min 整档
 * - 合并「动态圈子通知」单开关兼容历史分歧态（newPost=true, interaction=false → 显开，点关双写 false）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliNotificationContentTest {

    @get:Rule
    val compose = createComposeRule()

    private val hasPermission = mutableStateOf(true)
    private val batteryExempt = mutableStateOf(true)
    private val globalOn = mutableStateOf(true)
    private val quietOn = mutableStateOf(false)
    private val otherState = mutableStateOf(LiuliOtherNotificationsState())
    private val chars = mutableStateOf(emptyList<CharacterEntity>())
    private val calls = mutableMapOf<String, Any>()
    private val charToggles = mutableListOf<Pair<String, Boolean>>()

    private fun character(uuid: String, name: String) = CharacterEntity(
        uuid = uuid,
        name = name,
        creationDate = 0L,
    )

    private fun sliders() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun show(worldOn: Boolean = true) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliNotificationContent(
                        hasPermission = hasPermission.value,
                        batteryExempt = batteryExempt.value,
                        globalEnabled = globalOn.value,
                        quietHoursEnabled = quietOn.value,
                        quietHoursStart = 1320,
                        quietHoursEnd = 450,
                        worldSystemEnabled = worldOn,
                        worldTier = AppSettings.WORLD_NOTIFICATION_GENTLE,
                        calendarMode = CalendarReminderMode.BOTH,
                        economyTier = EconomyNotificationTier.BRIEF,
                        other = otherState.value,
                        characters = chars.value,
                        disabledIds = setOf("b"),
                        onGrantPermission = { calls["grant"] = true },
                        onOpenSystemSettings = { calls["sys"] = true },
                        onRequestBatteryExemption = { calls["exempt"] = true },
                        onOpenAutoStart = { calls["autostart"] = true },
                        onSetGlobalEnabled = { calls["global"] = it },
                        onSetQuietHoursEnabled = { calls["quiet"] = it },
                        onSetQuietHoursStart = { calls["start"] = it },
                        onSetQuietHoursEnd = { calls["end"] = it },
                        onSetWorldTier = { calls["world"] = it },
                        onSetCalendarMode = { calls["calendar"] = it },
                        onSetEconomyTier = { calls["economy"] = it },
                        onSetMilestoneEnabled = { calls["milestone"] = it },
                        onSetMomentCircleEnabled = { calls["momentCircle"] = it },
                        onSetStoryFinishedEnabled = { calls["story"] = it },
                        onSetMeetingReminderEnabled = { calls["meeting"] = it },
                        onSetRedPacketExpiringEnabled = { calls["redPacket"] = it },
                        onSetCharacterEnabled = { uuid, on -> charToggles += uuid to on },
                        onBack = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun 顶部后台保障卡已豁免与未豁免双态及按钮回调() {
        batteryExempt.value = true
        show()
        compose.onNodeWithText("后台准时保障已就绪").assertExists()
        compose.onNodeWithText("去豁免").assertDoesNotExist()
        compose.onNodeWithText("自启动设置").performClick()
        compose.waitForIdle()
        assertEquals(true, calls["autostart"])

        compose.runOnIdle { batteryExempt.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("建议开启后台省电白名单").assertExists()
        compose.onNodeWithText("去豁免").performClick()
        compose.waitForIdle()
        assertEquals(true, calls["exempt"])
    }

    @Test fun 已授权时不显权限卡未授权时显两钮() {
        show()
        compose.onNodeWithText("授予通知权限").assertDoesNotExist()
        compose.runOnIdle { hasPermission.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("授予通知权限").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["grant"])
        compose.onNodeWithText("前往系统设置").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(true, calls["sys"])
    }

    @Test fun 总开关关闭时免打扰行世界分段与每角色开关均禁点() {
        globalOn.value = false
        chars.value = listOf(character("a", "小满"))
        show()
        compose.onNodeWithText("深夜免打扰").assertIsNotEnabled()
        assertTrue(
            compose.onAllNodesWithText("先开启上方的「角色消息通知」", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
        compose.onNodeWithText("全部").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("小满").performScrollTo().assertIsNotEnabled()
    }

    @Test fun 单行深夜免打扰点开弹层调滑杆按30分钟吸附() {
        quietOn.value = false
        show()
        compose.onNodeWithText("已关闭").assertExists()
        sliders().assertCountEquals(0)

        compose.runOnIdle { quietOn.value = true }
        compose.waitForIdle()
        compose.onNodeWithText("22:00 – 07:30").assertExists()
        compose.onNodeWithText("深夜免打扰").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("22:00 – 次日 07:30").assertExists()
        sliders().assertCountEquals(2)
        sliders()[0].performSemanticsAction(SemanticsActions.SetProgress) { it(1295f) }
        compose.waitForIdle()
        assertEquals(1290, calls["start"])
        assertTrue("落库值必须落在 30 分钟整档上", (calls["start"] as Int) % 30 == 0)
        assertTrue("终点滑杆没被误写", calls["end"] == null)
    }

    @Test fun 三组胶囊分段切换与合并动态圈子双写兼容历史分歧态() {
        otherState.value = LiuliOtherNotificationsState(
            momentNewPostEnabled = true,
            momentInteractionEnabled = false,
        )
        show()
        compose.onNodeWithText("克制").performScrollTo().assertIsSelected()
        compose.onNodeWithText("全部").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AppSettings.WORLD_NOTIFICATION_ALL, calls["world"])

        compose.onNodeWithText("系统+角色").performScrollTo().assertIsSelected()
        compose.onNodeWithText("仅系统").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(CalendarReminderMode.SYSTEM, calls["calendar"])

        compose.onNodeWithText("简要").performScrollTo().assertIsSelected()
        compose.onNodeWithText("关闭").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(EconomyNotificationTier.OFF, calls["economy"])

        // 历史分歧态 (newPost=true, interaction=false) 应显示开启，点击一次双写 false
        compose.onNodeWithText("动态圈子通知").performScrollTo().assertIsOn().performClick()
        compose.waitForIdle()
        assertEquals(false, calls["momentCircle"])
        compose.onNodeWithText("新动态通知").assertDoesNotExist()
        compose.onNodeWithText("朋友圈评论和点赞").assertDoesNotExist()
    }

    @Test fun 每角色空态与开关带uuid与底部说明条齐备() {
        show()
        compose.onNodeWithText("还没有角色").performScrollTo().assertExists()
        compose.runOnIdle { chars.value = listOf(character("a", "小满"), character("b", "林晚")) }
        compose.waitForIdle()
        compose.onNodeWithText("林晚").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("b" to true), charToggles)
        compose.onNodeWithText("宠物照顾提醒在宠物页里管理，故事更新提醒跟随每本书自己的设置。")
            .performScrollTo().assertExists()
    }

    @Test fun 卷四_世界系统关闭时隐藏世界动态提醒分段() {
        show(worldOn = false)
        compose.onNodeWithText("世界动态提醒").assertDoesNotExist()
        compose.onNodeWithText("日历日程提醒").performScrollTo().assertExists()
    }
}
