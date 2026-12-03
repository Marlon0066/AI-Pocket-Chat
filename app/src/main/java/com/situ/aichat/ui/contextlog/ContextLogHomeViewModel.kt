package com.situ.aichat.ui.contextlog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.local.dao.LogDao
import com.situ.aichat.data.local.dao.LogStatsDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.LogDailyStatEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.BackgroundWorkDiagnostics
import com.situ.aichat.diagnostics.BgWorkHealthSnapshot
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogListRow
import com.situ.aichat.diagnostics.LogTrend
import com.situ.aichat.diagnostics.escapeSqlLike
import com.situ.aichat.prompt.memory.TextEmbedder
import com.situ.aichat.ui.contextlog.model.AiServiceHealth
import com.situ.aichat.ui.contextlog.model.DeepMemoryHealth
import com.situ.aichat.ui.contextlog.model.LogFeedFilter
import com.situ.aichat.ui.contextlog.model.LogFeedState
import com.situ.aichat.ui.contextlog.model.LogHealthGrade
import com.situ.aichat.ui.contextlog.model.LogHealthState
import com.situ.aichat.ui.contextlog.model.LogHomeTab
import com.situ.aichat.ui.contextlog.model.LogRichTrendState
import com.situ.aichat.ui.contextlog.model.LogSearchResultItem
import com.situ.aichat.ui.contextlog.model.LogStorageHealth
import com.situ.aichat.ui.contextlog.model.PhoneSurvivalHealth
import com.situ.aichat.ui.contextlog.model.RECENT_LIMIT
import com.situ.aichat.ui.contextlog.model.TrendRange
import com.situ.aichat.ui.contextlog.model.buildLogFeed
import com.situ.aichat.ui.contextlog.model.buildLogHealth
import com.situ.aichat.ui.contextlog.model.buildRichTrend
import com.situ.aichat.ui.contextlog.model.buildSearchResultItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import javax.inject.Inject

/** 状态与日志首页统一状态（卷二 §3.2 锁定）。 */
data class ContextLogHomeUiState(
    val loaded: Boolean = false,
    val tab: LogHomeTab = LogHomeTab.FEED,
    val feedFilter: LogFeedFilter = LogFeedFilter.ALL,
    val selectedCharacterKey: String? = null,
    val feed: LogFeedState = LogFeedState(),
    val health: LogHealthState = emptyLogHealthState(),
    val trendRange: TrendRange = TrendRange.WEEK,
    val trend: LogRichTrendState = LogRichTrendState(),
    val selectedTrendDayIndex: Int = -1,
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val searchLoading: Boolean = false,
    val searchResults: List<LogSearchResultItem> = emptyList(),
    val detailEnabled: Boolean = false,
    val retentionCount: Int = 100,
    val storedCount: Int = 0,
)

internal fun emptyLogHealthState(): LogHealthState = LogHealthState(
    overallGrade = LogHealthGrade.GOOD,
    phoneSurvival = PhoneSurvivalHealth(
        isBatteryExempt = true,
        notificationsGranted = true,
        pendingJobCount = 0,
        stoppedWorkerCount = 0,
        bgSnapshot = BgWorkHealthSnapshot(),
        grade = LogHealthGrade.GOOD,
    ),
    deepMemory = DeepMemoryHealth(
        loadState = TextEmbedder.LoadState.NOT_ATTEMPTED,
        grade = LogHealthGrade.GOOD,
    ),
    aiService = AiServiceHealth(
        activeConfigLabel = null,
        calls24h = 0,
        failures24h = 0,
        successRatePercent24h = null,
        avgLatencyMillis24h = null,
        cacheSaverEnabled = false,
        chatCacheRatePercent24h = null,
        alerts = emptyList(),
        grade = LogHealthGrade.GOOD,
    ),
    storage = LogStorageHealth(detailEnabled = false, retentionCount = 100, currentStoredCount = 0),
)

internal data class SystemEnvState(
    val isBatteryExempt: Boolean = true,
    val notificationsGranted: Boolean = true,
    val bgSnapshot: BgWorkHealthSnapshot = BgWorkHealthSnapshot(),
)

private data class SearchPart(
    val active: Boolean = false,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<LogSearchResultItem> = emptyList(),
)

private data class CoreData(
    val rows: List<LogListRow>,
    val stats: List<LogDailyStatEntity>,
    val characters: List<CharacterEntity>,
    val settings: AppSettings,
)

private data class EnvData(
    val activeConfigLabel: String?,
    val embedderState: TextEmbedder.LoadState,
    val systemEnv: SystemEnvState,
)

private data class HomeControls(
    val rememberedRaw: String,
    val tabOverride: LogHomeTab?,
    val feedFilter: LogFeedFilter,
    val selectedCharacterKey: String?,
    val trendRange: TrendRange,
    val selectedTrendDayIndex: Int,
)

/**
 * 状态与日志首页五合一 VM（卷二 §3.2）：动态流 / 统一系统体检 / 60 天升级趋势 / 250ms 防抖全文搜索 / 记录管理。
 * 严格被动观察 `textEmbedder.loadState`，绝不触发 23MB 嵌入模型加载。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ContextLogHomeViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val logDao: LogDao,
    logStatsDao: LogStatsDao,
    characterRepository: CharacterRepository,
    private val settingsRepository: SettingsRepository,
    private val settingsPreferences: SettingsPreferences,
    private val contextLog: ContextLogService,
    apiConfigRepository: ApiConfigRepository,
    textEmbedder: TextEmbedder,
    private val bgDiagnostics: BackgroundWorkDiagnostics,
) : ViewModel() {

    private val todayKey = LogTrend.dayKey(System.currentTimeMillis())
    private val tabOverride = MutableStateFlow(savedStateHandle.get<String>(ARG_TAB)?.let(LogHomeTab::fromRaw))
    private val feedFilter = MutableStateFlow(LogFeedFilter.ALL)
    private val selectedCharacterKey = MutableStateFlow<String?>(null)
    private val trendRange = MutableStateFlow(TrendRange.WEEK)
    private val selectedTrendDayIndex = MutableStateFlow(-1)
    private val searchActive = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    private val systemEnv = MutableStateFlow(SystemEnvState())
    private var refreshJob: Job? = null

    init {
        tabOverride.value?.let { tab -> viewModelScope.launch { settingsPreferences.setContextLogHomeTab(tab.raw) } }
        savedStateHandle[ARG_TAB] = null
    }

    private val coreDataFlow = combine(
        logDao.recent(RECENT_LIMIT),
        logStatsDao.since(LogTrend.daysBefore(todayKey, 59)),
        characterRepository.observeAll(),
        settingsRepository.appSettings,
        ::CoreData,
    )

    private val envDataFlow = combine(
        apiConfigRepository.observeActive().map { cfg -> cfg?.let { "${it.providerName} · ${it.modelName}" } },
        textEmbedder.loadState,
        systemEnv,
        ::EnvData,
    )

    private val controlsFlow = combine(
        combine(settingsPreferences.contextLogHomeTab, tabOverride, feedFilter, selectedCharacterKey) { rem, ov, flt, ch ->
            listOf(rem, ov, flt, ch)
        },
        trendRange,
        selectedTrendDayIndex,
    ) { arr, range, dayIdx ->
        @Suppress("UNCHECKED_CAST")
        HomeControls(
            rememberedRaw = arr[0] as String,
            tabOverride = arr[1] as LogHomeTab?,
            feedFilter = arr[2] as LogFeedFilter,
            selectedCharacterKey = arr[3] as String?,
            trendRange = range,
            selectedTrendDayIndex = dayIdx,
        )
    }

    private val searchFlow: StateFlow<SearchPart> = combine(
        searchActive,
        searchQuery.flatMapLatest { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                flowOf(Triple(raw, false, emptyList<LogSearchResultItem>()))
            } else {
                flow {
                    emit(Triple(raw, true, emptyList()))
                    delay(SEARCH_DEBOUNCE_MILLIS)
                    val results = withContext(Dispatchers.IO) {
                        logDao.searchRecent(escapeSqlLike(trimmed), SEARCH_LIMIT).map { buildSearchResultItem(it, trimmed) }
                    }
                    emit(Triple(raw, false, results))
                }
            }
        },
    ) { active, (q, loading, results) -> SearchPart(active = active, query = q, loading = loading, results = results) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchPart())

    val state: StateFlow<ContextLogHomeUiState> = combine(
        coreDataFlow, envDataFlow, controlsFlow, searchFlow,
    ) { core, env, ctrl, search ->
        buildUnifiedHomeUiState(
            rows = core.rows, stats = core.stats, characters = core.characters, settings = core.settings,
            activeConfigLabel = env.activeConfigLabel, embedderState = env.embedderState, systemEnv = env.systemEnv,
            rememberedRaw = ctrl.rememberedRaw, tabOverride = ctrl.tabOverride, feedFilter = ctrl.feedFilter,
            selectedCharacterKey = ctrl.selectedCharacterKey, trendRange = ctrl.trendRange,
            selectedTrendDayIndex = ctrl.selectedTrendDayIndex, searchActive = search.active,
            searchQuery = search.query, searchLoading = search.loading, searchResults = search.results,
            todayKey = todayKey, nowMillis = System.currentTimeMillis(), zone = ZoneId.systemDefault(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContextLogHomeUiState())

    fun selectTab(tab: LogHomeTab) {
        tabOverride.value = tab
        viewModelScope.launch { settingsPreferences.setContextLogHomeTab(tab.raw) }
    }

    fun setFeedFilter(filter: LogFeedFilter) { feedFilter.value = filter }

    fun selectCharacter(key: String?) { selectedCharacterKey.value = key }

    fun setTrendRange(range: TrendRange) {
        trendRange.value = range
        selectedTrendDayIndex.value = -1
    }

    fun selectTrendDay(index: Int) { selectedTrendDayIndex.value = index }

    fun openSearch() { searchActive.value = true }

    fun closeSearch() {
        searchActive.value = false
        searchQuery.value = ""
    }

    fun setSearchQuery(query: String) { searchQuery.value = query }

    fun refreshSystemHealth(isBatteryExempt: Boolean, notificationsGranted: Boolean) {
        systemEnv.value = systemEnv.value.copy(isBatteryExempt = isBatteryExempt, notificationsGranted = notificationsGranted)
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(Dispatchers.Default) {
            val snapshot = bgDiagnostics.inspectSnapshot()
            systemEnv.value = SystemEnvState(isBatteryExempt, notificationsGranted, snapshot)
        }
    }

    fun setDetailEnabled(enabled: Boolean) { viewModelScope.launch { settingsRepository.setLogDetailEnabled(enabled) } }

    fun setRetentionCount(count: Int) {
        viewModelScope.launch {
            settingsRepository.setLogRetentionCount(count)
            contextLog.enforceRetentionLimit()
        }
    }

    fun purgeFullText() { viewModelScope.launch { contextLog.purgeSensitiveText() } }

    fun clearAll() { viewModelScope.launch { contextLog.clearAll() } }

    companion object {
        const val ARG_TAB = "tab"
        const val SEARCH_DEBOUNCE_MILLIS = 250L
        const val SEARCH_LIMIT = 60
    }
}

/** 首页五合一纯装配（卷二 §3.2 锁定）。 */
internal fun buildUnifiedHomeUiState(
    rows: List<LogListRow>,
    stats: List<LogDailyStatEntity>,
    characters: List<CharacterEntity>,
    settings: AppSettings,
    activeConfigLabel: String?,
    embedderState: TextEmbedder.LoadState,
    systemEnv: SystemEnvState,
    rememberedRaw: String,
    tabOverride: LogHomeTab?,
    feedFilter: LogFeedFilter,
    selectedCharacterKey: String?,
    trendRange: TrendRange,
    selectedTrendDayIndex: Int,
    searchActive: Boolean,
    searchQuery: String,
    searchLoading: Boolean,
    searchResults: List<LogSearchResultItem>,
    todayKey: String,
    nowMillis: Long,
    zone: ZoneId,
): ContextLogHomeUiState {
    val feed = buildLogFeed(rows, characters, feedFilter, selectedCharacterKey, nowMillis, zone)
    val health = buildLogHealth(
        isBatteryExempt = systemEnv.isBatteryExempt,
        notificationsGranted = systemEnv.notificationsGranted,
        bgWork = systemEnv.bgSnapshot,
        embedderLoadState = embedderState,
        activeConfigLabel = activeConfigLabel,
        cacheSaverEnabled = settings.cacheSaverEnabled,
        recentRows = rows,
        detailEnabled = settings.logDetailEnabled,
        retentionCount = settings.sanitizedLogRetentionCount,
        currentStoredCount = rows.size,
        nowMillis = nowMillis,
    )
    val trend = buildRichTrend(stats, rows, characters, trendRange, todayKey, zone)
    val safeDayIndex = if (selectedTrendDayIndex in trend.days.indices) selectedTrendDayIndex else trend.defaultSelectedDayIndex
    return ContextLogHomeUiState(
        loaded = true,
        tab = tabOverride ?: LogHomeTab.fromRaw(rememberedRaw),
        feedFilter = feedFilter,
        selectedCharacterKey = selectedCharacterKey,
        feed = feed,
        health = health,
        trendRange = trendRange,
        trend = trend,
        selectedTrendDayIndex = safeDayIndex,
        searchActive = searchActive,
        searchQuery = searchQuery,
        searchLoading = searchLoading,
        searchResults = searchResults,
        detailEnabled = settings.logDetailEnabled,
        retentionCount = settings.sanitizedLogRetentionCount,
        storedCount = rows.size,
    )
}
