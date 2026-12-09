package com.situ.aichat.baselineprofile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 稳定性防线 G（2026-12-08 补 6 扩充）：核心流程 UI 自动化冒烟——在混淆后的包（benchmarkRelease）上从头走一遍：
 *   1. 冷启 → 过协议 / 引导 → 四个底栏页逐个点开；
 *   2. 建角色「小基线」→ 进聊天 → 进资料页 → 进编辑角色页 → 回聊天发一条消息并确认落库到会话列表；
 *   3. 高频二级页巡检：朋友圈列表（圈子）→ 故事书架 → 设置中心 → 外观切换（琉璃 → 暖陶 → 复原琉璃）→ 状态与日志 → 返回「聊天」确认消息仍在。
 *
 * 每步硬断言（失败信息带当时屏上文字）；复用 [Journeys] 的已打磨旅程，不改动 BaselineProfile 生成路径。
 * 跑法 = `tools/stability/core_flow.sh --device <模拟器> --wipe-ok`（全新安装起步）。只在 instrumentation 参数
 * `coreFlow=true` 时运行——生成 Baseline Profile / 跑启动基准时本类自动跳过，不拖慢、不污染那两条流程。
 */
@RunWith(AndroidJUnit4::class)
class CoreFlowTest {

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun onlyWhenAsked() = assumeTrue(
        "只由 tools/stability/core_flow.sh 触发（instrumentation 参数 coreFlow=true）",
        InstrumentationRegistry.getArguments().getString(ARG_CORE_FLOW) == "true",
    )

    @Test
    fun coreFlow() {
        device.pinAppLocale()
        device.executeShellCommand("am start -W -n $TARGET_PACKAGE/.MainActivity")
        device.dismissFirstRunGates()
        device.visitBottomTabs()
        device.ensureCharacterExists()
        device.openFirstChat()
        device.openCharacterProfile()
        device.findObject(By.text(appString("tab_contacts")))?.click()
        device.openFirstChat()
        device.visitCharacterEditFromChat()
        device.sendMessageAndSeeItSaved()
        device.visitSecondaryCoreScreens()
        check(device.executeShellCommand("pidof $TARGET_PACKAGE").isNotBlank()) { "app process died at end of core flow" }
    }

    /** 四个底栏页逐个点开：每页点完 App 仍在前台、底栏仍在（页面组合期崩溃 / 跳出 App 都会在这里红）。 */
    private fun UiDevice.visitBottomTabs() {
        for (tab in listOf("tab_contacts", "tab_moments", "tab_profile", "tab_chats")) {
            val sel = By.text(appString(tab))
            check(wait(Until.hasObject(sel), SHORT_WAIT)) { "bottom tab '$tab' missing; screen=[${visibleTexts()}]" }
            retryOnStale { findObject(sel).click() }
            waitForIdle()
            assertStillInApp("tapping tab '$tab'")
            bpLog("tabs: $tab ok")
        }
    }

    /** 聊天页 → 资料页 → 角色编辑页（验证编辑页组合与返航零崩溃，不修改名字，最终回到聊天屏）。 */
    private fun UiDevice.visitCharacterEditFromChat() {
        val profileSentinel = By.desc(appString("profile_edit_character"))
        var attempts = 0
        while (attempts++ < 5 && !hasObject(profileSentinel)) {
            waitForIdle()
            try {
                findObjects(By.text(CHARACTER_NAME)).minByOrNull { it.visibleBounds.top }?.click()
            } catch (_: androidx.test.uiautomator.StaleObjectException) {
            }
            wait(Until.hasObject(profileSentinel), 2_000L)
        }
        check(hasObject(profileSentinel)) { "profile not reached for edit check; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(profileSentinel).click() }
        val saveSel = By.text(appString("action_save"))
        check(wait(Until.hasObject(saveSel), LAUNCH_WAIT)) { "character edit screen not reached; screen=[${visibleTexts()}]" }
        assertStillInApp("character edit screen")
        bpLog("secondary: character-edit ok")
        pressBack()
        check(wait(Until.hasObject(profileSentinel), SHORT_WAIT)) { "failed to back from character edit to profile; screen=[${visibleTexts()}]" }
        pressBack()
        check(wait(Until.hasObject(By.text(CHAT_INPUT_PLACEHOLDER)), SHORT_WAIT)) { "failed to back from profile to chat; screen=[${visibleTexts()}]" }
    }

    /**
     * 输入 → 点发送 → 输入框回到占位符（已清空）→ 退回「聊天」页，会话行预览必须是这句话（「你: 核心流程体检」）。
     */
    private fun UiDevice.sendMessageAndSeeItSaved() {
        val inputSel = By.clazz("android.widget.EditText")
        check(wait(Until.hasObject(inputSel), SHORT_WAIT)) { "chat input not found; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(inputSel).click() }
        waitForIdle()
        retryOnStale { findObject(inputSel).text = PROBE_MESSAGE }
        val send = By.desc(appString("a11y_send"))
        check(wait(Until.hasObject(send), SHORT_WAIT)) { "send button not shown after typing; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(send).click() }
        check(wait(Until.hasObject(By.text(CHAT_INPUT_PLACEHOLDER)), LAUNCH_WAIT)) { "input not cleared after send; screen=[${visibleTexts()}]" }
        val chatsTab = By.text(appString("tab_chats"))
        pressBack() // 键盘还在就先收键盘；不在则直接 聊天 → 主脚手架
        if (!wait(Until.hasObject(chatsTab), 1_500L)) pressBack()
        check(wait(Until.hasObject(chatsTab), SHORT_WAIT)) { "main scaffold not back after send; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(chatsTab).click() }
        check(wait(Until.hasObject(By.textContains(PROBE_MESSAGE)), LAUNCH_WAIT)) { "sent message not saved (no chat-list preview); screen=[${visibleTexts()}]" }
        bpLog("send: saved, chat-list preview shown")
    }

    /**
     * 高频二级核心区巡检（补 6）：全部离线零 API 费用，验证混淆包下二级路由、双脸皮肤热切与日志页零崩溃。
     * 顺序：动态（圈子列表 → 故事书架）→ 我（设置中心 → 外观切换琉璃↔暖陶 → 状态与日志）→ 回到「聊天」复核消息预览仍在。
     */
    private fun UiDevice.visitSecondaryCoreScreens() {
        val chatsTab = By.text(appString("tab_chats"))
        val momentsTab = By.text(appString("tab_moments"))
        val profileTab = By.text(appString("tab_profile"))

        // 1) 动态 → 朋友圈列表（圈子）
        retryOnStale { findObject(momentsTab).click() }
        waitForIdle()
        val circleBtn = scrollToFind(By.text(appString("moment_nav_title")))
        check(circleBtn != null) { "moments circle entry not found; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(By.text(appString("moment_nav_title"))).click() }
        val momentsSentinel = By.desc(appString("moment_publish"))
        val momentsEmpty = By.text(appString("moment_empty_action"))
        check(wait(Until.hasObject(momentsSentinel), LAUNCH_WAIT) || hasObject(momentsEmpty)) {
            "moments list screen not reached; screen=[${visibleTexts()}]"
        }
        assertStillInApp("moments list")
        bpLog("secondary: moments-list ok")
        pressBack()
        check(wait(Until.hasObject(momentsTab), SHORT_WAIT)) { "failed to back from moments list; screen=[${visibleTexts()}]" }

        // 2) 动态 → 故事书架
        val storyEntry = scrollToFind(By.text(appString("moment_hub_story")))
        check(storyEntry != null) { "story entry not found on moments hub; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(By.text(appString("moment_hub_story"))).click() }
        val storyAddDesc = By.desc(appString("story_create_new"))
        val storyEmptyBtn = By.text(appString("story_new_story_title"))
        check(wait(Until.hasObject(storyAddDesc), LAUNCH_WAIT) || hasObject(storyEmptyBtn)) {
            "story bookshelf screen not reached; screen=[${visibleTexts()}]"
        }
        assertStillInApp("story bookshelf")
        bpLog("secondary: story-bookshelf ok")
        pressBack()
        check(wait(Until.hasObject(profileTab), SHORT_WAIT)) { "failed to back from story bookshelf; screen=[${visibleTexts()}]" }

        // 3) 我 → 设置中心
        retryOnStale { findObject(profileTab).click() }
        waitForIdle()
        val settingsEntry = scrollToFind(By.text(appString("settings_screen_title")))
        check(settingsEntry != null) { "settings entry not found on profile tab; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(By.text(appString("settings_screen_title"))).click() }
        val appearanceSel = By.text(appString("appearance_lang_title"))
        check(wait(Until.hasObject(appearanceSel), LAUNCH_WAIT)) { "settings screen not reached; screen=[${visibleTexts()}]" }
        assertStillInApp("settings screen")
        bpLog("secondary: settings ok")

        // 4) 设置中心 → 外观与语言 → 实测 琉璃 → 暖陶 → 复原琉璃 双脸实时切换
        retryOnStale { findObject(appearanceSel).click() }
        val claySel = By.text(appString("appearance_palette_clay"))
        val liuliSel = By.text(appString("appearance_palette_liuli"))
        check(wait(Until.hasObject(claySel), LAUNCH_WAIT)) { "appearance screen not reached; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(claySel).click() }
        waitForIdle()
        assertStillInApp("switching to clay skin")
        check(wait(Until.hasObject(liuliSel), SHORT_WAIT)) { "liuli option missing after clay switch; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(liuliSel).click() }
        waitForIdle()
        assertStillInApp("restoring liuli skin")
        bpLog("secondary: skin-switch clay<->liuli ok")
        pressBack()
        check(wait(Until.hasObject(appearanceSel), SHORT_WAIT)) { "failed to back from appearance to settings; screen=[${visibleTexts()}]" }

        // 5) 设置中心 → 状态与日志
        val statusLogSel = By.text(appString("slog_title"))
        val statusLogEntry = scrollToFind(statusLogSel)
        check(statusLogEntry != null) { "status & logs entry not found in settings; screen=[${visibleTexts()}]" }
        retryOnStale { findObject(statusLogSel).click() }
        val logSearch = By.desc(appString("slog_action_search"))
        val logManage = By.desc(appString("slog_action_manage"))
        check(wait(Until.hasObject(logManage), LAUNCH_WAIT) || hasObject(logSearch)) {
            "status & logs screen not reached; screen=[${visibleTexts()}]"
        }
        assertStillInApp("status & logs")
        bpLog("secondary: status-and-logs ok")
        pressBack()
        check(wait(Until.hasObject(statusLogSel), SHORT_WAIT) || hasObject(appearanceSel)) {
            "failed to back from status & logs to settings; screen=[${visibleTexts()}]"
        }
        pressBack()
        check(wait(Until.hasObject(chatsTab), SHORT_WAIT)) { "failed to back from settings to main scaffold; screen=[${visibleTexts()}]" }

        // 收口回「聊天」Tab 并复核此前消息预览仍完好（供紧接其后的抗造与压测使用）
        retryOnStale { findObject(chatsTab).click() }
        check(wait(Until.hasObject(By.textContains(PROBE_MESSAGE)), LAUNCH_WAIT)) {
            "saved message preview missing after secondary tour; screen=[${visibleTexts()}]"
        }
        bpLog("secondary: all done, back on chats with saved message")
    }

    private fun UiDevice.scrollToFind(selector: BySelector, maxScrolls: Int = 6): UiObject2? {
        val safeBottom = displayHeight * 4 / 5 // 避开琉璃悬浮底栏遮挡区，确保目标真正滚入可点视口
        fun findVisible(): UiObject2? =
            findObjects(selector).firstOrNull { it.visibleBounds.centerY() in 1 until safeBottom }

        wait(Until.hasObject(selector), 1_500L)
        findVisible()?.let { return it }
        repeat(maxScrolls) {
            // 从屏下方安全区（y=75%，避开动态页世界 WebView 与顶栏）向上拖动，稳定滚动任意外层 Scroll/LazyColumn
            swipe(displayWidth / 2, displayHeight * 3 / 4, displayWidth / 2, displayHeight / 4, 14)
            waitForIdle()
            findVisible()?.let { return it }
        }
        return findVisible() ?: findObject(selector)
    }

    private fun UiDevice.assertStillInApp(step: String) {
        check(wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), SHORT_WAIT)) {
            "left the app at '$step'; screen=[${visibleTexts()}]"
        }
    }

    private companion object {
        const val ARG_CORE_FLOW = "coreFlow"
        const val PROBE_MESSAGE = "核心流程体检"
        const val SHORT_WAIT = 3_000L
        const val LAUNCH_WAIT = 15_000L
    }
}
