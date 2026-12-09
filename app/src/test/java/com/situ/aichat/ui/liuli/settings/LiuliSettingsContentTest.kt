package com.situ.aichat.ui.liuli.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.settings.MemoryPreset
import com.situ.aichat.ui.settings.OfflineAtmospherePreset
import com.situ.aichat.ui.settings.hub.SettingsHubEntry
import com.situ.aichat.ui.settings.hub.SettingsHubSnapshot
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-5：设置主页内容层（卷二 §4.2 / E9）：
 * 4 组顺序锁定；全部 15 个入口（2 大卡 + 11 核心 + 2 页脚含居中「关于」）各点一次精准回调；
 * 后台未豁免时通知行显示「建议开启省电白名单」；归并关键词搜索命中正确。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliSettingsContentTest {

    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableMapOf<SettingsHubEntry, Int>()
    private var backTaps = 0
    private val configured = mutableStateOf(false)
    private val configuredLabel = mutableStateOf("deepseek-chat")
    private val batteryExempt = mutableStateOf(true)

    private fun show(worldOn: Boolean = true) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliSettingsContent(
                        snapshot = SettingsHubSnapshot(
                            activeConfigLabel = if (configured.value) configuredLabel.value else null,
                            appSkin = AppSkin.LIULI,
                            appearanceMode = AppearanceMode.SYSTEM,
                            ttsProviderName = "火山引擎",
                            offlineAtmosphere = OfflineAtmospherePreset.STARS,
                            memoryPreset = MemoryPreset.BALANCED,
                            enabledWorldBookCount = 2,
                            companionActiveCount = 4,
                            worldSystemEnabled = worldOn,
                            notificationsEnabled = true,
                            activeNotifCategoryCount = 8,
                        ),
                        isBatteryExempt = batteryExempt.value,
                        versionName = "1.8.0",
                        onBack = { backTaps++ },
                        onOpenEntry = { e -> opened[e] = (opened[e] ?: 0) + 1 },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun row(text: String) = compose.onNode(hasText(text, substring = true) and hasClickAction())
    private fun header(text: String) = compose.onNode(hasText(text) and isHeading())
    private fun searchField() = compose.onNode(hasSetTextAction())

    private fun clickRow(text: String) {
        row(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun 四组按新骨架自上而下排列() {
        show()
        val headers = listOf("互动与陪伴", "记忆与设定", "生活与创作", "系统与数据")
        headers.forEach { text -> header(text).performScrollTo().assertExists() }
        headers.zipWithNext().forEach { (a, b) ->
            header(b).performScrollTo()
            val topB = header(b).getUnclippedBoundsInRoot().top.value
            val topA = header(a).getUnclippedBoundsInRoot().top.value
            assert(topA < topB) { "「$a」应排在「$b」之上（实测 $topA ≥ $topB）" }
        }
    }

    @Test fun 全部十五个入口各点一次且恰回调对应枚举() {
        show()
        val expected = listOf(
            "AI 服务" to SettingsHubEntry.AI_SERVICE,
            "外观与语言" to SettingsHubEntry.APPEARANCE,
            "聊天与表情" to SettingsHubEntry.CHAT_AND_STICKERS,
            "语音与通话" to SettingsHubEntry.VOICE,
            "线下见面" to SettingsHubEntry.OFFLINE_MEETING,
            "记忆" to SettingsHubEntry.MEMORY,
            "设定集" to SettingsHubEntry.WORLDBOOKS,
            "日常陪伴" to SettingsHubEntry.COMPANION,
            "世界" to SettingsHubEntry.WORLD,
            "日记与朋友圈" to SettingsHubEntry.DIARY_MOMENTS,
            "故事创作" to SettingsHubEntry.STORY,
            "通知与后台保障" to SettingsHubEntry.NOTIFICATIONS,
            "备份与恢复" to SettingsHubEntry.BACKUP,
            "高级调优与诊断" to SettingsHubEntry.ADVANCED,
            "AI Pocket Chat v1.8.0 · 关于与协议 ›" to SettingsHubEntry.ABOUT,
        )
        assertEquals(15, expected.size)
        expected.forEach { (title, _) -> clickRow(title) }
        expected.forEach { (title, entry) ->
            assertEquals("「$title」应恰回调一次", 1, opened[entry] ?: 0)
        }
        assertEquals("点行不该误触返回", 0, backTaps)
    }

    @Test fun 大卡与行尾当前值回显含后台未豁免警示() {
        batteryExempt.value = false
        show()
        listOf(
            "AI 服务" to "未配置，点此添加",
            "外观与语言" to "琉璃 · 跟随系统",
            "语音与通话" to "火山引擎",
            "记忆" to "均衡推荐",
            "设定集" to "2 本启用",
            "日常陪伴" to "4 项开启",
            "通知与后台保障" to "建议开启省电白名单",
        ).forEach { (title, value) ->
            row(title).performScrollTo().assert(hasText(value, substring = true))
        }

        compose.runOnIdle { batteryExempt.value = true; configured.value = true }
        compose.waitForIdle()
        row("AI 服务").performScrollTo().assert(hasText("deepseek-chat", substring = true))
        row("通知与后台保障").performScrollTo().assert(hasText("已开启 8 类", substring = true))
    }

    @Test fun 超长主力模型名下顶部双大卡强制等高对齐() {
        configured.value = true
        configuredLabel.value = "@preset/story-claude-sonnet-4-5-extended-2026-ultra-long"
        show()
        val aiBounds = row("AI 服务").getUnclippedBoundsInRoot()
        val appearanceBounds = row("外观与语言").getUnclippedBoundsInRoot()
        assertEquals(
            "顶部两张大卡底边应严格等高对齐",
            appearanceBounds.bottom.value,
            aiBounds.bottom.value,
            1.0f,
        )
    }

    @Test fun 归并关键词搜索全部准确命中并支持清空恢复() {
        show()
        val cases = listOf(
            "宠物" to "日常陪伴",
            "钱包" to "日常陪伴",
            "日历" to "日常陪伴",
            "English" to "外观与语言",
            "表情包" to "聊天与表情",
            "自启动" to "通知与后台保障",
            "朋友圈" to "日记与朋友圈",
        )
        cases.forEach { (kw, targetTitle) ->
            searchField().performTextReplacement(kw)
            compose.waitForIdle()
            row(targetTitle).assertExists()
        }

        searchField().performTextReplacement("zzz没有这一项")
        compose.waitForIdle()
        compose.onNodeWithText("没有找到相关设置").assertExists()

        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.waitForIdle()
        header("互动与陪伴").performScrollTo().assertExists()
    }

    @Test fun 卷四_世界系统关闭时隐藏世界行且搜索世界命中日常陪伴() {
        show(worldOn = false)
        // 主列表隐藏「世界」入口
        compose.onNode(hasText("世界", substring = false) and hasClickAction() and !hasSetTextAction()).assertDoesNotExist()
        // 搜索「世界」不返回 WORLD 入口，精准命中「日常陪伴」并展示命中关键词副标
        searchField().performTextReplacement("世界")
        compose.waitForIdle()
        row("日常陪伴").assertExists()
        compose.onNode(hasText("世界", substring = false) and hasClickAction() and !hasSetTextAction()).assertDoesNotExist()
        row("日常陪伴").performClick()
        compose.waitForIdle()
        assertEquals(1, opened[SettingsHubEntry.COMPANION] ?: 0)
        assertEquals(0, opened[SettingsHubEntry.WORLD] ?: 0)
    }
}
