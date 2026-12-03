package com.situ.aichat.ui.contextlog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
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
import com.situ.aichat.diagnostics.LogSearchHitRow
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import com.situ.aichat.ui.contextlog.model.TrendRange
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T2-1（状态与日志重构·卷二 §3.2·E3/E4/E5/E8/E13）：
 * 被动只读 embedder.loadState（0 次调 isAvailable）、ARG_TAB 一次性清零、
 * 7d/30d 切换防越界、搜索 250ms 防抖与空串归空、管理写动作透传。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ContextLogHomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val remembered = MutableStateFlow("")
    private val prefs = mockk<SettingsPreferences>()
    private val logDao = mockk<LogDao>()
    private val statsDao = mockk<LogStatsDao>()
    private val characters = mockk<CharacterRepository>()
    private val settings = mockk<SettingsRepository>(relaxed = true)
    private val service = mockk<ContextLogService>(relaxed = true)
    private val apiConfig = mockk<ApiConfigRepository>()
    private val embedder = mockk<TextEmbedder>()
    private val bgDiag = mockk<BackgroundWorkDiagnostics>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { prefs.contextLogHomeTab } returns remembered
        coEvery { prefs.setContextLogHomeTab(any()) } answers { remembered.value = firstArg() }
        every { logDao.recent(any()) } returns flowOf(emptyList())
        coEvery { logDao.searchRecent(any(), any()) } returns emptyList()
        every { statsDao.since(any()) } returns flowOf(emptyList())
        every { characters.observeAll() } returns flowOf(emptyList())
        every { settings.appSettings } returns flowOf(AppSettings())
        every { apiConfig.observeActive() } returns flowOf(null)
        every { embedder.loadState } returns MutableStateFlow(TextEmbedder.LoadState.NOT_ATTEMPTED)
        coEvery { bgDiag.inspectSnapshot() } returns BgWorkHealthSnapshot()
    }

    private val created = mutableListOf<ContextLogHomeViewModel>()

    @After
    fun tearDown() {
        created.forEach { it.viewModelScope.cancel() }
        created.clear()
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }

    private fun vm(
        tab: String? = null,
        handle: SavedStateHandle = SavedStateHandle(if (tab == null) emptyMap() else mapOf("tab" to tab)),
    ) = ContextLogHomeViewModel(
        savedStateHandle = handle,
        logDao = logDao,
        logStatsDao = statsDao,
        characterRepository = characters,
        settingsRepository = settings,
        settingsPreferences = prefs,
        contextLog = service,
        apiConfigRepository = apiConfig,
        textEmbedder = embedder,
        bgDiagnostics = bgDiag,
    ).also(created::add)

    @Test
    fun init_passiveEmbedderRead_neverTriggersIsAvailable() = runTest(dispatcher) {
        val vm = vm()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        assertTrue(vm.state.value.loaded)
        assertEquals(TextEmbedder.LoadState.NOT_ATTEMPTED, vm.state.value.health.deepMemory.loadState)
        verify(exactly = 0) { embedder.isAvailable }
    }

    @Test
    fun routeTabTrend_overridesAndClearsSavedStateHandleOnce() = runTest(dispatcher) {
        val handle = SavedStateHandle(mapOf("tab" to "trend"))
        val vm = vm(handle = handle)
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        coVerify(exactly = 1) { prefs.setContextLogHomeTab("trend") }
        assertEquals(LogHomeTab.TREND, vm.state.value.tab)
        assertEquals("trend", remembered.value)
        assertNull("路由参数用完即清（E4）", handle.get<String>("tab"))
    }

    @Test
    fun legacyRememberedFlow_mapsToFeedWithoutWriting() = runTest(dispatcher) {
        remembered.value = "flow"
        val vm = vm()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        coVerify(exactly = 0) { prefs.setContextLogHomeTab(any()) }
        assertEquals(LogHomeTab.FEED, vm.state.value.tab)
    }

    @Test
    fun switchTrendRange_resetsOutOfBoundsSelectedDayIndex() = runTest(dispatcher) {
        val vm = vm()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        vm.setTrendRange(TrendRange.MONTH)
        vm.selectTrendDay(25)
        advanceUntilIdle()
        assertEquals(25, vm.state.value.selectedTrendDayIndex)

        vm.setTrendRange(TrendRange.WEEK)
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(TrendRange.WEEK, s.trendRange)
        assertTrue("切回 7 天后选中日索引不越界（E5）", s.selectedTrendDayIndex in s.trend.days.indices)
        assertEquals(s.trend.defaultSelectedDayIndex, s.selectedTrendDayIndex)
    }

    @Test
    fun search_debounces250ms_cancelsPrevious_andBlankClearsImmediately() = runTest(dispatcher) {
        coEvery { logDao.searchRecent("%猫咪日记%", 60) } returns listOf(
            LogSearchHitRow(id = 42L, timestampMillis = 10_000L, characterName = "林晚", responseContent = "写下猫咪日记"),
        )
        val vm = vm()
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()

        vm.openSearch()
        vm.setSearchQuery("猫")
        advanceTimeBy(100)
        vm.setSearchQuery("猫咪")
        advanceTimeBy(100)
        vm.setSearchQuery("猫咪日记")
        advanceTimeBy(249)
        coVerify(exactly = 0) { logDao.searchRecent(any(), any()) }

        advanceTimeBy(2)
        val done = vm.state.first { !it.searchLoading && it.searchResults.isNotEmpty() }
        assertEquals(1, done.searchResults.size)
        assertEquals(42L, done.searchResults.single().row.id)
        coVerify(exactly = 1) { logDao.searchRecent("%猫咪日记%", 60) }

        vm.setSearchQuery("   ")
        advanceUntilIdle()
        assertFalse(vm.state.value.searchLoading)
        assertTrue(vm.state.value.searchResults.isEmpty())
    }

    @Test
    fun managementActions_delegateToRepositoryAndService() = runTest(dispatcher) {
        val vm = vm()
        vm.setDetailEnabled(true)
        vm.setRetentionCount(200)
        vm.purgeFullText()
        vm.clearAll()
        advanceUntilIdle()

        coVerify(exactly = 1) { settings.setLogDetailEnabled(true) }
        coVerify(exactly = 1) { settings.setLogRetentionCount(200) }
        coVerify(exactly = 1) { service.enforceRetentionLimit() }
        coVerify(exactly = 1) { service.purgeSensitiveText() }
        coVerify(exactly = 1) { service.clearAll() }
    }
}
