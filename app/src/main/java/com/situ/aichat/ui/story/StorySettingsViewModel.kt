package com.situ.aichat.ui.story

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.R
import com.situ.aichat.data.local.dao.UserStoryTemplateDao
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.local.entity.UserStoryTemplateEntity
import com.situ.aichat.data.local.entity.resolvedConfigOrNull
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CustomStoryPrompts
import com.situ.aichat.data.model.UserStoryTemplatePayload
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.ApiFunctionRouter
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.story.StoryArchiveCoordinator
import com.situ.aichat.story.StoryArchiver
import com.situ.aichat.story.StoryChatInfluenceWeight
import com.situ.aichat.story.StoryDeleter
import com.situ.aichat.story.StoryGenerationService
import com.situ.aichat.story.StoryGenerationTaskManager
import com.situ.aichat.story.StoryPersonaDrafter
import com.situ.aichat.story.StoryStatus
import com.situ.aichat.story.StoryWorldInfoService
import com.situ.aichat.story.sortedStoryRoles
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * 剧组手账创作设定 6 字段草稿（故事重构卷三 §3.4）：离开页面时一次性 [StorySettingsViewModel.persist] 定向落库。
 */
data class StorySettingsDraft(
    val genre: String,
    val writingStyle: String,
    val narrativePerson: String,
    val chapterLengthPreference: Int,
    val worldSetting: String,
    val plotDirection: String,
)

/**
 * 随身剧组手账 / 书页 VM（故事重构卷三 §3.4）：
 * - Tab 1 故事总档：手动「立即整理」、单书周期覆写、端侧本地向量计数流；
 * - Tab 2 人物与设定：创作 6 字段草稿、参演角色增删改与 AI 起草私下反差、世界书联动、存为模板、归档与删除。
 */
@HiltViewModel
class StorySettingsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: StoryRepository,
    private val generationService: StoryGenerationService,
    private val taskManager: StoryGenerationTaskManager,
    private val worldInfoService: StoryWorldInfoService,
    private val archiver: StoryArchiver,
    private val deleter: StoryDeleter,
    private val personaDrafter: StoryPersonaDrafter,
    private val archiveCoordinator: StoryArchiveCoordinator,
    functionRouter: ApiFunctionRouter,
    apiConfigs: ApiConfigRepository,
    private val settingsRepository: SettingsRepository,
    private val userStoryTemplateDao: UserStoryTemplateDao,
) : ViewModel() {

    private val storyId: String = savedStateHandle.get<String>("storyId").orEmpty()

    /** 故事创作当前是否解析得到模型配置（控制角色弹层「AI 起草」显隐）。 */
    val hasCreationConfig: StateFlow<Boolean> = combine(
        functionRouter.assignments,
        apiConfigs.observeAll(),
        apiConfigs.observeActive(),
    ) { assignments, all, active ->
        resolvedConfigOrNull(assignments[ApiFunction.STORY_CREATION], all, active) != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val appSettings: StateFlow<AppSettings> = settingsRepository.appSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val story: StateFlow<StoryEntity?> =
        repository.observeStory(storyId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 本书已建端侧本地向量的章节数（供透明省流舱）。 */
    val embeddedChapterCount: StateFlow<Int> =
        repository.observeEmbeddedChapterCount(storyId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** 本书当前是否正在生成中（库状态或任务表任一为真即禁用手动整理）。 */
    val isGenerating: StateFlow<Boolean> = combine(story, taskManager.activeGenerations) { s, active ->
        s?.status == StoryStatus.GENERATING || active.containsKey(storyId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _roles = MutableStateFlow<List<StoryCharacterRoleEntity>>(emptyList())
    val roles: StateFlow<List<StoryCharacterRoleEntity>> = _roles.asStateFlow()

    /** 世界书联动组显隐：绑定角色都没挂世界书时整组隐藏。 */
    val hasWorldBooks: StateFlow<Boolean> =
        roles.map { worldInfoService.hasWorldBooks(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _draft = MutableStateFlow<StorySettingsDraft?>(null)
    val draft: StateFlow<StorySettingsDraft?> = _draft.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var initialized = false
    private var originalGenre = ""

    init {
        reloadRoles()
        viewModelScope.launch {
            story.filterNotNull().collect { s ->
                if (!initialized) {
                    initialized = true
                    originalGenre = s.genre
                    _draft.value = StorySettingsDraft(
                        genre = s.genre,
                        writingStyle = s.writingStyle,
                        narrativePerson = s.narrativePerson,
                        chapterLengthPreference = s.chapterLengthPreference,
                        worldSetting = s.worldSetting.orEmpty(),
                        plotDirection = s.plotDirection.orEmpty(),
                    )
                }
            }
        }
    }

    fun updateDraft(transform: (StorySettingsDraft) -> StorySettingsDraft) = _draft.update { it?.let(transform) }

    fun setWorldInfoEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { repository.setWorldInfoEnabled(storyId, enabled) }
                .onFailure { _error.value = it.message; Log.e(TAG, "世界观开关写入失败", it) }
        }
    }

    fun saveCustomPrompts(genreTechniques: String, writerIdentity: String, writingRules: String, bannedExpressions: String) {
        viewModelScope.launch {
            runCatching {
                val current = CustomStoryPrompts.decode(repository.getStory(storyId)?.customPromptsJson) ?: CustomStoryPrompts()
                val merged = current.copy(
                    genreTechniques = genreTechniques.trim().ifBlank { null },
                    writerIdentity = writerIdentity.trim().ifBlank { null },
                    writingRules = writingRules.trim().ifBlank { null },
                    bannedExpressions = bannedExpressions.trim().ifBlank { null },
                )
                val json = if (merged.hasAnyValue) CustomStoryPrompts.encode(merged) else null
                repository.updateCustomPrompts(storyId, json)
            }.onFailure { _error.value = it.message; Log.e(TAG, "自定义提示词写入失败", it) }
        }
    }

    fun savePacing(text: String) {
        viewModelScope.launch {
            runCatching {
                val current = CustomStoryPrompts.decode(repository.getStory(storyId)?.customPromptsJson)
                    ?: CustomStoryPrompts()
                val merged = current.copy(pacingPreference = CustomStoryPrompts.normalizedPacing(text))
                val json = if (merged.hasAnyValue) CustomStoryPrompts.encode(merged) else null
                repository.updateCustomPrompts(storyId, json)
            }.onFailure { _error.value = it.message; Log.e(TAG, "节奏偏好写入失败", it) }
        }
    }

    // ── 参演角色增删改 ──

    private fun reloadRoles() {
        viewModelScope.launch {
            runCatching { _roles.value = sortedStoryRoles(repository.getRoles(storyId)) }
                .onFailure { _error.value = it.message; Log.e(TAG, "读取参演角色失败", it) }
        }
    }

    fun saveRole(role: StoryCharacterRoleEntity) {
        viewModelScope.launch {
            runCatching { repository.insertRoles(listOf(role)) }
                .onFailure { _error.value = it.message; Log.e(TAG, "保存参演角色失败", it) }
                .onSuccess { reloadRoles() }
        }
    }

    suspend fun draftPersona(role: StoryCharacterRoleEntity, name: String, description: String): String? =
        personaDrafter.draft(storyId, role.characterId, name, description, System.currentTimeMillis())

    fun deleteRole(roleId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteRole(roleId) }
                .onFailure { _error.value = it.message; Log.e(TAG, "移出参演角色失败", it) }
                .onSuccess { reloadRoles() }
        }
    }

    fun dismissError() { _error.value = null }

    suspend fun latestChapterId(): String? = runCatching {
        repository.getLatestChapterMeta(storyId)?.id
    }.onFailure { Log.e(TAG, "取最新章失败", it) }.getOrNull()

    // ── 我的模板 ──

    private val _toastEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val toastEvents = _toastEvents.asSharedFlow()

    val userTemplateCount: StateFlow<Int> = userStoryTemplateDao.observeAll()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun saveAsTemplate(name: String) {
        viewModelScope.launch {
            if (!persist()) return@launch
            runCatching {
                val story = repository.getStory(storyId) ?: return@runCatching
                if (userStoryTemplateDao.count() >= UserStoryTemplatePayload.MAX_USER_TEMPLATES) {
                    _toastEvents.tryEmit(R.string.story_save_template_limit)
                    return@runCatching
                }
                userStoryTemplateDao.insert(
                    UserStoryTemplateEntity(
                        uuid = UUID.randomUUID().toString(),
                        name = name.trim(),
                        createdAt = System.currentTimeMillis(),
                        payloadJson = UserStoryTemplatePayload.encode(UserStoryTemplatePayload.fromStory(story)),
                    ),
                )
                _toastEvents.tryEmit(R.string.story_template_saved_toast)
                Log.i(TAG, "存为我的模板 story=$storyId")
            }.onFailure { _error.value = it.message; Log.e(TAG, "存模板失败", it) }
        }
    }

    /** 落库草稿（单条列级 UPDATE，仅写创作设定 6 字段；废弃列保持现值不修改）。 */
    suspend fun persist(): Boolean {
        val d = _draft.value ?: return true
        return runCatching {
            repository.updateCreativeSettings(
                storyId,
                d.genre.trim().ifBlank { originalGenre },
                d.writingStyle,
                d.narrativePerson,
                d.chapterLengthPreference,
                story.value?.chatInfluenceWeight ?: StoryChatInfluenceWeight.NONE,
                d.worldSetting.ifBlank { null },
                d.plotDirection.ifBlank { null },
            )
            Log.i(TAG, "保存故事设定 $storyId")
        }.onFailure { _error.value = it.message; Log.e(TAG, "保存设定失败", it) }.isSuccess
    }

    // ── 手动整理《故事总档》与单书整理周期覆写 ──

    private val _consolidating = MutableStateFlow(false)
    val consolidating: StateFlow<Boolean> = _consolidating.asStateFlow()

    suspend fun consolidateMasterArchive() {
        if (_consolidating.value) return
        _consolidating.value = true
        try {
            val fresh = repository.getStory(storyId) ?: return
            if (fresh.status == StoryStatus.GENERATING || taskManager.activeGenerations.value.containsKey(storyId)) {
                _toastEvents.tryEmit(R.string.story_archive_busy_toast)
                return
            }
            val latest = fresh.cachedLatestChapterNumber ?: 0
            if (latest <= fresh.lastArchiveChapter || latest <= 0) {
                _toastEvents.tryEmit(R.string.story_master_archive_up_to_date)
                return
            }
            val config = generationService.creationConfig()
            if (config == null) {
                _toastEvents.tryEmit(R.string.story_master_archive_no_api)
                return
            }
            val ok = archiveCoordinator.triggerManualArchive(storyId, latest, config)
            _toastEvents.tryEmit(if (ok) R.string.story_master_archive_done else R.string.story_master_archive_failed)
            Log.i(TAG, "手动整理故事总档 $storyId latest=$latest ok=$ok")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "手动整理故事总档异常 $storyId", e)
            _toastEvents.tryEmit(R.string.story_master_archive_failed)
        } finally {
            _consolidating.value = false
        }
    }

    fun setArchiveIntervalOverride(interval: Int?) {
        val sanitized = interval?.coerceIn(AppSettings.STORY_ARCHIVE_INTERVAL_MIN, AppSettings.STORY_ARCHIVE_INTERVAL_MAX)
        viewModelScope.launch {
            runCatching { repository.updateArchiveIntervalOverride(storyId, sanitized) }
                .onFailure { _error.value = it.message; Log.e(TAG, "单书整理周期写入失败", it) }
        }
    }

    // ── 完结续写 / 重开 / 归档 / 删除 ──

    suspend fun continueCompletedStory() {
        val s = story.value ?: return
        if (s.status != StoryStatus.COMPLETED) return
        runCatching {
            generationService.continueStory(s, System.currentTimeMillis())
            val updated = repository.getStory(s.id) ?: s
            taskManager.startGeneration(updated)
            Log.i(TAG, "续写故事 ${s.id}")
        }.onFailure { _error.value = it.message; Log.e(TAG, "续写失败", it) }
    }

    private val _exitEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitEvents = _exitEvents.asSharedFlow()

    fun archiveStory() {
        viewModelScope.launch {
            when (archiver.archive(storyId, System.currentTimeMillis())) {
                StoryArchiver.Result.ARCHIVED -> {
                    _toastEvents.tryEmit(R.string.story_archived_toast)
                    _exitEvents.tryEmit(Unit)
                }
                StoryArchiver.Result.BUSY -> _toastEvents.tryEmit(R.string.story_archive_busy_toast)
                StoryArchiver.Result.SKIPPED -> Unit
            }
        }
    }

    fun deleteStory() {
        viewModelScope.launch {
            runCatching { deleter.delete(storyId) }
                .onFailure { _error.value = it.message; Log.e(TAG, "删除故事失败", it) }
                .onSuccess { Log.i(TAG, "删除故事 $storyId"); _exitEvents.tryEmit(Unit) }
        }
    }

    suspend fun restartStory() {
        val s = story.value ?: return
        runCatching {
            val newStory = generationService.restartStory(s, System.currentTimeMillis())
            taskManager.startGeneration(newStory)
            Log.i(TAG, "重开故事 ${s.id} → ${newStory.id}")
        }.onFailure { _error.value = it.message; Log.e(TAG, "重开失败", it) }
    }

    private companion object {
        const val TAG = "StorySettings"
    }
}
