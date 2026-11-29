package com.situ.aichat.ui.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.SettingsSliderRow
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 记忆设置页 T2-1（卷二 §7）：
 * 三档预设卡渲染与原子批写 7 项、微调抽屉默认收起且展开后 7 滑杆及 `MemoryTriggerPreview` 四态正常、
 * 已彻底移除「两次总结至少间隔」滑杆与「智能渐进压缩」开关。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class MemorySettingsTriggerRowsTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var repo: SettingsRepository

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo = mockk(relaxed = true)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun content(block: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                Column(Modifier.verticalScroll(rememberScrollState())) { block() }
            }
        }
    }

    private fun showSections(settings: AppSettings) {
        every { repo.appSettings } returns MutableStateFlow(settings)
        content { MemorySettingsSections(viewModel = MemorySettingsViewModel(repo)) }
    }

    private fun openDrawer() {
        compose.onNodeWithText("展开底层参数微调", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun sliders() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    // ---- T2-7：SettingsSliderRow 副标默认 null 零回归 ----

    @Test
    fun `T2_7_副标默认null时不放任何节点`() {
        content {
            SettingsSliderRow(
                label = "无副标", valueLabel = "1", value = 1f, valueRange = 0f..10f, steps = 9,
                onValueChange = {},
            )
        }
        compose.onNodeWithText("按现在的设置", substring = true).assertDoesNotExist()
        compose.onNodeWithText("无副标").assertIsDisplayed()
    }

    @Test
    fun `T2_7_副标非null时渲染出该行文字`() {
        content {
            SettingsSliderRow(
                label = "有副标", valueLabel = "1", value = 1f, valueRange = 0f..10f, steps = 9,
                subtitle = "按现在的设置：这是一行副标", onValueChange = {},
            )
        }
        compose.onNodeWithText("按现在的设置", substring = true).assertIsDisplayed()
    }

    // ---- 卷二三档预设卡 + 折叠微调抽屉 ----

    @Test
    fun `三档预设卡渲染且点击超长深情原子写入7项`() {
        showSections(AppSettings())
        compose.onNodeWithText("轻快省流").assertIsDisplayed()
        compose.onNodeWithText("均衡推荐").assertIsDisplayed()
        compose.onNodeWithText("超长深情").assertIsDisplayed()
        // 默认收起：底层滑杆不在场
        assertEquals(0, sliders().fetchSemanticsNodes().size)

        compose.onNodeWithText("超长深情").performClick()
        compose.waitForIdle()
        coVerify(exactly = 1) {
            repo.applyMemoryPreset(
                shortTermLength = 45,
                autoSummarizeInterval = 15,
                summaryMaxLength = 8000,
                structuredInterval = 25,
                meetingInjectCount = 5,
                meetingMaxLength = 2500,
                vectorThreshold = 62,
            )
        }
    }

    @Test
    fun `偏离三档时抽屉标题显示自定义且展开后恰7枚滑杆无退役控件`() {
        showSections(AppSettings(shortTermMemoryLength = 35))
        compose.onNodeWithText("展开底层参数微调（当前：自定义）").assertIsDisplayed()
        openDrawer()
        assertEquals(7, sliders().fetchSemanticsNodes().size)
        compose.onNodeWithText("两次总结至少间隔").assertDoesNotExist()
        compose.onNodeWithText("智能渐进压缩").assertDoesNotExist()
    }

    // ---- T2-8：展开抽屉后活例子四态 + 滑杆接线 ----

    @Test
    fun `T2_8a_默认态活例子_第40轮_攒够10轮_30分钟`() {
        showSections(AppSettings(shortTermMemoryLength = 30, autoSummarizeInterval = 10, memorySummaryCooldownMinutes = 30))
        openDrawer()
        compose.onNodeWithText("第 40 轮", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("攒够 10 轮", substring = true).assertIsDisplayed()
        compose.onNodeWithText("满 30 分钟", substring = true).assertIsDisplayed()
    }

    @Test
    fun `T2_8b_攒够30超出窗口20_出琥珀越界提示并带窗口值`() {
        showSections(AppSettings(shortTermMemoryLength = 20, autoSummarizeInterval = 30))
        openDrawer()
        compose.onNodeWithText("超过了短期窗口（20 轮）", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `T2_8c_攒够设0_活例子改说已关闭自动总结`() {
        showSections(AppSettings(autoSummarizeInterval = 0))
        openDrawer()
        compose.onNodeWithText("已关闭自动总结", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("第 40 轮", substring = true).assertDoesNotExist()
    }

    @Test
    fun `T2_8d_间隔设0_活例子去掉等时间那半句`() {
        showSections(AppSettings(shortTermMemoryLength = 30, autoSummarizeInterval = 10, memorySummaryCooldownMinutes = 0))
        openDrawer()
        compose.onNodeWithText("第 40 轮", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("且距上次", substring = true).assertDoesNotExist()
    }

    @Test
    fun `T2_8e_拖攒够滑杆到15_写进Repository`() {
        showSections(AppSettings(shortTermMemoryLength = 30, autoSummarizeInterval = 10))
        openDrawer()
        sliders()[1].performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        compose.waitForIdle()
        coVerify(exactly = 1) { repo.setAutoSummarizeInterval(15) }
    }
}
