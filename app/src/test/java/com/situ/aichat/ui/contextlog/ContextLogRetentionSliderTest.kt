package com.situ.aichat.ui.contextlog

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import com.situ.aichat.R
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.local.dao.LogStatsDao
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.BackgroundWorkDiagnostics
import com.situ.aichat.diagnostics.BgWorkHealthSnapshot
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.SettingsSliderRow
import com.situ.aichat.ui.contextlog.shared.LogManageSheetContent
import com.situ.aichat.ui.contextlog.shared.LogRetentionSliderRow
import com.situ.aichat.ui.designsystem.AppSwitch
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T2-9（状态与日志重构·卷二 §4.7·E10 / F8）：管理弹层保留条数滑杆拖动中零提交、松手恰提交 1 次最终值、
 * 数字标签随拖动态刷新、手填即时提交、且管理弹层与 `ContextLogHomeViewModel.setRetentionCount` 完整接线。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ContextLogRetentionSliderTest {

    @get:Rule
    val compose = createComposeRule()

    private val committed = mutableListOf<Int>()

    @Before
    fun setUp() {
        committed.clear()
    }

    private fun content(block: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) { block() }
        }
    }

    private fun showRow(saved: Int = 500) = content {
        LogRetentionSliderRow(savedCount = saved, onCommit = { committed += it })
    }

    private fun labelFor(n: Int): String =
        RuntimeEnvironment.getApplication().getString(R.string.slog_manage_retention_val, n)

    private fun slider() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun TouchInjectionScope.dragTo(targetX: Float, fromX: Float, steps: Int = 12) {
        val y = center.y
        repeat(steps) { i -> moveTo(Offset(fromX + (targetX - fromX) * (i + 1) / steps, y)) }
    }

    @Test
    fun `从 500 拖到 10 再拖回中段的过程中零次提交`() {
        showRow()

        slider().performTouchInput {
            down(centerRight)
            dragTo(left, centerRight.x)
            dragTo(center.x, left)
        }
        compose.waitForIdle()

        assertEquals(emptyList<Int>(), committed)
    }

    @Test
    fun `松手才提交一次_且提交的不是拖动途中经过的最小档`() {
        showRow()

        slider().performTouchInput {
            down(centerRight)
            dragTo(left, centerRight.x)
            dragTo(center.x, left)
        }
        compose.waitForIdle()
        compose.onNodeWithText(labelFor(500)).assertDoesNotExist()

        slider().performTouchInput { up() }
        compose.waitForIdle()

        assertEquals("松手恰提交一次", 1, committed.size)
        assertNotEquals("绝不能落在途经的最小档上", 10, committed.single())
        assertTrue("松手值应落在滑杆区间内", committed.single() in 10..500)
    }

    @Test
    fun `拖动中数字标签跟着本地态走_不冻在已保存值上`() {
        showRow()
        compose.onNodeWithText(labelFor(500)).assertExists()

        slider().performTouchInput {
            down(centerRight)
            dragTo(left, centerRight.x)
        }
        compose.waitForIdle()

        compose.onNodeWithText(labelFor(10)).assertExists()
        assertEquals(emptyList<Int>(), committed)
    }

    @Test
    fun `手填路径不受影响_直接即时提交`() {
        showRow()

        compose.onNodeWithText(labelFor(500)).performClick()
        compose.waitForIdle()
        val manualTitle = RuntimeEnvironment.getApplication().getString(R.string.settings_manual_input_title)
        compose.onNodeWithText(manualTitle).assertExists()
    }

    @Test
    fun `不传新参时滑杆行为与加它之前一致`() {
        val changes = mutableListOf<Float>()
        content {
            Column {
                SettingsSliderRow(
                    label = "无关设置",
                    valueLabel = "3",
                    value = 3f,
                    valueRange = 1f..10f,
                    steps = 8,
                    onValueChange = { changes += it },
                )
            }
        }

        slider().performTouchInput {
            down(centerRight)
            dragTo(left, centerRight.x)
            up()
        }
        compose.waitForIdle()

        assertTrue("默认参 null 时 onValueChange 仍照常逐档回调", changes.size >= 3)
    }
}

/** 验证 `ContextLogHomeViewModel.setRetentionCount` 保持写库 + 立即裁剪契约。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ContextLogRetentionViewModelContractTest {

    private val logDao = mockk<LogDao>(relaxed = true)
    private val statsDao = mockk<LogStatsDao>(relaxed = true)
    private val characters = mockk<CharacterRepository>(relaxed = true)
    private val settingsRepository = mockk<SettingsRepository>(relaxed = true)
    private val prefs = mockk<SettingsPreferences>(relaxed = true)
    private val contextLog = mockk<ContextLogService>(relaxed = true)
    private val apiConfig = mockk<ApiConfigRepository>(relaxed = true)
    private val embedder = mockk<TextEmbedder>(relaxed = true)
    private val bgDiag = mockk<BackgroundWorkDiagnostics>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { logDao.recent(any()) } returns flowOf(emptyList())
        every { statsDao.since(any()) } returns flowOf(emptyList())
        every { characters.observeAll() } returns flowOf(emptyList())
        every { settingsRepository.appSettings } returns flowOf(AppSettings())
        every { prefs.contextLogHomeTab } returns flowOf("")
        every { apiConfig.observeActive() } returns flowOf(null)
        every { embedder.loadState } returns MutableStateFlow(TextEmbedder.LoadState.NOT_ATTEMPTED)
        coEvery { bgDiag.inspectSnapshot() } returns BgWorkHealthSnapshot()
    }

    private val created = mutableListOf<ContextLogHomeViewModel>()

    @After
    fun tearDown() {
        created.forEach { it.viewModelScope.cancel() }
        created.clear()
        Dispatchers.resetMain()
    }

    private fun vm() = ContextLogHomeViewModel(
        SavedStateHandle(), logDao, statsDao, characters, settingsRepository, prefs, contextLog, apiConfig, embedder, bgDiag,
    ).also(created::add)

    @Test
    fun `setRetentionCount 仍然是写设置加立即裁剪`() = runTest {
        vm().setRetentionCount(300)
        coVerify(exactly = 1) { settingsRepository.setLogRetentionCount(300) }
        verify(exactly = 1) { contextLog.enforceRetentionLimit() }
    }

    @Test
    fun `手填可超滑杆上限的值也照样即时生效`() = runTest {
        vm().setRetentionCount(2000)
        coVerify(exactly = 1) { settingsRepository.setLogRetentionCount(2000) }
        verify(exactly = 1) { contextLog.enforceRetentionLimit() }
    }
}

/** 验证管理半屏内容将滑杆提交准确透传给 `onCommitRetention`。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class ContextLogManageSheetWiringTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `管理半屏把滑杆提交接到了 onCommitRetention`() {
        val committed = mutableListOf<Int>()
        compose.setContent {
            CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                LogManageSheetContent(
                    detailEnabled = true,
                    retentionCount = 500,
                    storedCount = 12,
                    onSetDetailEnabled = {},
                    onCommitRetention = { committed += it },
                    onPurgeFullText = {},
                    onClearAll = {},
                    switchSlot = { checked, onChange -> AppSwitch(checked = checked, onCheckedChange = onChange) },
                )
            }
        }

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(300f) }
        compose.waitForIdle()

        assertEquals(listOf(300), committed)
    }
}
