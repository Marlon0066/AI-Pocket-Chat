package com.situ.aichat.ui.story

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryChapterDraft
import com.situ.aichat.story.StoryChoiceClassifier
import com.situ.aichat.story.StoryEndingType
import com.situ.aichat.story.StoryGenerationService
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryReaderTypography
import com.situ.aichat.story.StoryReadingProgressStore
import com.situ.aichat.story.StoryRecapLogic
import com.situ.aichat.story.StoryScrollPosition
import com.situ.aichat.story.StoryStateTransitions
import com.situ.aichat.story.StoryStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 阅读器错误弹窗载荷：[retryable] 决定是否显示「重试」键。
 * 只有生成失败（lastErrors 路）可重试；操作类失败恒 false。
 */
data class StoryReaderError(val message: String, val retryable: Boolean)

/**
 * 故事阅读器 VM（故事重构卷二瘦身版）：
 * 负责章节导航、流式零跳顶交接、1 步写下一章、重写本章、换回上一版、本章小结编辑、
 * 写大结局、开启续篇、字号与滚动持久化。生成统一经 [StoryGenerationService] + [StoryGenerationTaskManager]。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StoryReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: StoryRepository,
    private val generationService: StoryGenerationService,
    private val taskManager: StoryGenerationTaskManager,
    private val readingProgressStore: StoryReadingProgressStore,
) : ViewModel() {

    private val initialChapterId: String = savedStateHandle.get<String>("chapterId").orEmpty()
    private val storyIdFlow = MutableStateFlow<String?>(null)

    private val _currentChapterId = MutableStateFlow(initialChapterId)
    val currentChapterId: StateFlow<String> = _currentChapterId.asStateFlow()

    /** 阅读字号档位下标（初值默认档位，init 内在 IO 线程回读 store 避免主线程读盘）。 */
    private val _fontSizeIndex = MutableStateFlow(StoryReaderTypography.DEFAULT_INDEX)
    val fontSizeIndex: StateFlow<Int> = _fontSizeIndex.asStateFlow()

    /** 章节列表显式刷新触发器：章数不变但元数据改写时强制重载。 */
    private val chapterRefresh = MutableStateFlow(0L)

    private val _toastEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val toastEvents = _toastEvents.asSharedFlow()

    val story: StateFlow<StoryEntity?> = storyIdFlow
        .filterNotNull()
        .flatMapLatest { repository.observeStory(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 章节列表（升序元数据投影；正文只经 [currentChapter] 全列单查）。 */
    val chapters: StateFlow<List<StoryChapterEntity>> = storyIdFlow
        .filterNotNull()
        .flatMapLatest { sid ->
            combine(
                repository.observeStory(sid).map { it?.cachedChapterCount ?: 0 }.distinctUntilChanged(),
                chapterRefresh,
            ) { _, _ -> sid }
                .map { repository.getChapterMetas(sid) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前章全列单查唯一源流（卷二 §3.3）：进页仅查 1 次 `getChapter`，供 `currentChapter`、storyId 播种与进章存进度共用。 */
    private val loadedChapterFlow = combine(_currentChapterId, chapterRefresh) { id, _ -> id }
        .mapLatest { id -> repository.getChapter(id) }
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    /** 当前章全列单查（正文与「上一版」槽需要整行）。 */
    val currentChapter: StateFlow<StoryChapterEntity?> = loadedChapterFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 当前章「上一版」单槽：无槽或损坏一律 null，切章在 Default 线程解码不阻塞主线程。 */
    val previousDraft: StateFlow<StoryChapterDraft?> =
        currentChapter.map { StoryChapterDraft.decode(it?.previousDraftJson) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val activeGeneration: StateFlow<StoryGenerationTaskManager.GenerationProgress?> =
        combine(storyIdFlow, taskManager.activeGenerations) { sid, gens -> sid?.let { gens[it] } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    @Volatile
    private var viewingLiveStream: Boolean = false

    private val generationWatcher = StoryReaderGenerationWatcher(
        viewModelScope,
        activeGeneration,
        storyIdFlow,
        repository::getLatestChapterMeta,
        _currentChapterId,
        isViewingLiveStream = { viewingLiveStream },
    )

    /** 翻看旧章期间写完的新章（亮起底部「第 N 章写好了 · 翻开 ›」胶囊）。 */
    val readyChapter: StateFlow<StoryReadyChapter?> = generationWatcher.ready

    /** 直播写完刚无缝交接过来的章 id（一次性标记，供滚动持久化跳过回顶）。 */
    val handedOffLiveChapterId: StateFlow<String?> = generationWatcher.handedOffLiveChapterId

    // ── 「上回说到」回访前情条（进屏快照，零 LLM）──

    private val _entryLastReadAtMillis = MutableStateFlow<Long?>(null)
    private val _entryNowMillis = MutableStateFlow(0L)
    private var recapSnapshotTaken = false

    val recapSummary: StateFlow<String?> = combine(
        currentChapter,
        chapters,
        _entryLastReadAtMillis,
        _entryNowMillis,
    ) { chapter, list, lastReadAt, now ->
        val ch = chapter ?: return@combine null
        val summary = list.firstOrNull { it.chapterNumber == ch.chapterNumber - 1 }?.chapterSummary?.trim().orEmpty()
        val show = StoryRecapLogic.showRecap(
            chapterNumber = ch.chapterNumber,
            lastReadAtMillis = lastReadAt,
            nowMillis = now,
            previousSummaryBlank = summary.isEmpty(),
        )
        if (show) summary else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _error = MutableStateFlow<StoryReaderError?>(null)
    val error: StateFlow<StoryReaderError?> = _error.asStateFlow()

    private fun postError(message: String?, retryable: Boolean) {
        _error.value = message?.let { StoryReaderError(it, retryable) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _fontSizeIndex.value = readingProgressStore.fontSizeIndex()
        }
        viewModelScope.launch {
            loadedChapterFlow
                .filterNotNull()
                .distinctUntilChangedBy { it.id }
                .collect { ch ->
                    if (storyIdFlow.value == null) {
                        storyIdFlow.value = ch.storyId
                    }
                    if (!recapSnapshotTaken) {
                        recapSnapshotTaken = true
                        _entryNowMillis.value = System.currentTimeMillis()
                        _entryLastReadAtMillis.value = withContext(Dispatchers.IO) {
                            readingProgressStore.lastReadAtMillis(ch.storyId)
                        }
                    }
                    withContext(Dispatchers.IO) {
                        readingProgressStore.saveProgress(ch.storyId, ch.id, ch.chapterNumber)
                    }
                    Log.i(TAG, "打开章节 #${ch.chapterNumber} (${ch.id.take(8)})")
                }
        }
        generationWatcher.start()
        viewModelScope.launch {
            combine(storyIdFlow, taskManager.lastErrors) { sid, errs -> sid?.let { errs[it] } }
                .filterNotNull()
                .collect { msg ->
                    val sid = storyIdFlow.value ?: return@collect
                    postError(taskManager.consumeLastError(sid) ?: msg, retryable = true)
                }
        }
    }

    // ── 章节导航与直播交接 ──

    fun goToChapter(id: String) {
        if (id != _currentChapterId.value) _currentChapterId.value = id
    }

    fun goPrevious() {
        val list = chapters.value
        val idx = list.indexOfFirst { it.id == _currentChapterId.value }
        if (idx > 0) goToChapter(list[idx - 1].id)
    }

    fun goNext() {
        val list = chapters.value
        val idx = list.indexOfFirst { it.id == _currentChapterId.value }
        if (idx in 0 until list.lastIndex) goToChapter(list[idx + 1].id)
    }

    fun setViewingLiveStream(viewing: Boolean) {
        viewingLiveStream = viewing
    }

    fun consumeLiveHandoff() = generationWatcher.consumeLiveHandoff()

    fun openReadyChapter() = generationWatcher.openReady()

    private fun refreshChapters() {
        chapterRefresh.value += 1
    }

    /** ST11 结局意图覆盖：只在主写库成功后、fresh 读与 `startGeneration` 之前清除残留结局意图。 */
    private suspend fun clearEndingRequestAfterUserAction(storyId: String, nowMillis: Long) {
        runCatching { repository.clearEndingRequest(storyId, nowMillis) }
            .onFailure { Log.e(TAG, "清结局意图失败 story=${storyId.take(8)}", it) }
    }

    // ── 1 步写下一章 / 开启续篇 / 请求结局 / 重写本章 ──

    fun continueNextChapter(direction: String?) {
        val s = story.value ?: return
        if (activeGeneration.value != null) return
        val trimmed = direction?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val latest = chapters.value.lastOrNull() ?: currentChapter.value
                if (trimmed != null && latest != null) {
                    repository.commitUserChoice(s.id, latest.id, trimmed, now, setSerializing = true, fromStatus = s.status)
                    refreshChapters()
                } else {
                    if (latest != null && latest.userChoice != null) {
                        repository.commitUserChoice(
                            s.id, latest.id, StoryChoiceClassifier.NATURAL_FLOW_CHOICE, now,
                            setSerializing = true, fromStatus = s.status,
                        )
                        refreshChapters()
                    } else if (s.status == StoryStatus.WAITING_CHOICE || s.status == StoryStatus.PAUSED) {
                        StoryStateTransitions.check(s.status, StoryStatus.SERIALIZING, "StoryReaderViewModel.continueNextChapter")
                        repository.updateStatus(s.id, StoryStatus.SERIALIZING, now)
                    }
                }
                // ST11 E4 顺序锁：主写库成功后、fresh 读与 startGeneration 之前清除残留结局意图
                clearEndingRequestAfterUserAction(s.id, now)
                val updated = repository.getStory(s.id) ?: s
                taskManager.startGeneration(updated)
                Log.i(TAG, "推进下一章 story=${s.id.take(8)} hasDirection=${trimmed != null}")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "推进下一章失败", it) }
        }
    }

    /** 完结末章「开启续篇」。 */
    fun continueCompletedStory() {
        val s = story.value ?: return
        viewModelScope.launch {
            runCatching {
                generationService.continueStory(s, System.currentTimeMillis())
                val updated = repository.getStory(s.id) ?: s
                taskManager.startGeneration(updated)
                Log.i(TAG, "开启续篇 story=${s.id.take(8)}")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "开启续篇失败", it) }
        }
    }

    /** 请求大结局（open / ai / custom）：若最新章残留旧未答选择则静默补记跳过后直启生成。 */
    fun requestEnding(type: String, detail: String?) {
        val s = story.value ?: return
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                chapters.value.lastOrNull()
                    ?.takeIf { it.hasChoice && it.userChoice == null }
                    ?.let { latest ->
                        repository.commitUserChoice(
                            s.id, latest.id, StoryChoiceClassifier.SKIP_FOR_ENDING_CHOICE, now,
                            setSerializing = false, fromStatus = s.status,
                        )
                        refreshChapters()
                    }
                val effectiveDetail = if (type == StoryEndingType.CUSTOM) detail else null
                StoryStateTransitions.check(s.status, StoryStatus.SERIALIZING, "StoryReaderViewModel.requestEnding")
                repository.updateEndingRequest(s.id, type, effectiveDetail, StoryStatus.SERIALIZING, now)
                val updated = repository.getStory(s.id) ?: s
                taskManager.startGeneration(updated)
                Log.i(TAG, "请求结局 type=$type story=${s.id.take(8)}")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "请求结局失败", it) }
        }
    }

    /** 重写本章：重读全列 → prepareRewrite → 清残留结局意图 → 跳前章 → 重启生成。 */
    fun rewrite(instruction: String?) {
        val s = story.value ?: return
        val latest = chapters.value.lastOrNull() ?: return
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val fullLatest = repository.getChapter(latest.id) ?: return@runCatching
                generationService.prepareRewrite(s, fullLatest, instruction, now)
                clearEndingRequestAfterUserAction(s.id, now)
                val prev = repository.getLatestChapterMeta(s.id)
                if (prev != null) {
                    _currentChapterId.value = prev.id
                } else {
                    refreshChapters()
                }
                val updated = repository.getStory(s.id) ?: s
                taskManager.startGeneration(updated)
                Log.i(TAG, "重写本章 story=${s.id.take(8)} hasInstruction=${!instruction.isNullOrBlank()}")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "重写失败", it) }
        }
    }

    // ── 单槽「换回上一版」与「本章小结」编辑 ──

    fun restorePreviousDraft() {
        val chapter = currentChapter.value ?: return
        val draft = StoryChapterDraft.decode(chapter.previousDraftJson) ?: return
        viewModelScope.launch {
            runCatching {
                repository.swapChapterDraft(StoryChapterDraft.swapApplied(chapter, draft))
                refreshChapters()
                _toastEvents.tryEmit(R.string.story_prev_draft_swapped_toast)
                Log.i(TAG, "换回上一版 #${chapter.chapterNumber}")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "换回上一版失败", it) }
        }
    }

    fun saveChapterSummary(text: String) {
        val chapter = currentChapter.value ?: return
        val summary = text.trim().ifBlank { null }
        viewModelScope.launch {
            runCatching {
                repository.updateChapterSummary(chapter.id, summary)
                refreshChapters()
                Log.i(TAG, "本章小结已保存 #${chapter.chapterNumber}（${summary?.length ?: 0} 字）")
            }.onFailure { postError(it.message, retryable = false); Log.e(TAG, "保存本章小结失败", it) }
        }
    }

    fun dismissError() { _error.value = null }

    fun retryGeneration() {
        _error.value = null
        story.value?.let { taskManager.retryGeneration(it) }
    }

    fun setFontSizeIndex(index: Int) {
        readingProgressStore.setFontSizeIndex(index)
        _fontSizeIndex.value = index
    }

    fun saveScroll(chapterId: String, index: Int, offset: Int) {
        val sid = storyIdFlow.value ?: return
        readingProgressStore.saveScrollPosition(sid, chapterId, index, offset)
    }

    fun loadScroll(chapterId: String): StoryScrollPosition? {
        val sid = storyIdFlow.value ?: return null
        return readingProgressStore.loadScrollPosition(sid, chapterId)
    }

    private companion object {
        const val TAG = "StoryReader"
    }
}
