package com.situ.aichat.ui.worldbook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.CharacterDao
import com.situ.aichat.data.local.dao.WorldBookSummary
import com.situ.aichat.data.local.dao.WorldNativeDao
import com.situ.aichat.data.local.entity.WorldBookEntity
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.worldbook.WorldBookRepository
import com.situ.aichat.world.member.WorldMembershipService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 待确认的「离开世界并换用世界书」目标。 */
data class PendingWorldBookSwitch(
    val bookUuid: String,
    val bookName: String,
    val sole: Boolean,
)

/**
 * 角色 × 世界观绑定（WB7c·契约 §12.5 + 世界×世界书自由切换 + 卷四关闭期临时放行）：
 * - 世界开启态：响应式订阅 [CharacterDao.observeByUuid] 与 [WorldNativeDao.observeAll]，普通角色入世需弹窗切换、原住民锁定；
 * - 世界关闭态（Q3/A2/A3）：[joinedWorld] / [nativeOrigin] 恒发射 false 且零订阅 worldNativeDao，直接落库且不触 [WorldMembershipService]。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WorldBookBindingViewModel @Inject constructor(
    private val repository: WorldBookRepository,
    private val characterDao: CharacterDao,
    private val worldNativeDao: WorldNativeDao,
    private val membershipService: WorldMembershipService,
    private val settingsRepository: SettingsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val characterUuid: String = savedStateHandle["characterUuid"] ?: ""

    private val _joinedWorld = MutableStateFlow(false)
    val joinedWorld: StateFlow<Boolean> = _joinedWorld.asStateFlow()

    private val _nativeOrigin = MutableStateFlow(false)
    val nativeOrigin: StateFlow<Boolean> = _nativeOrigin.asStateFlow()

    init {
        val worldEnabledFlow = settingsRepository.appSettings
            .map { it.worldSystemEnabled }
            .distinctUntilChanged()
        viewModelScope.launch {
            worldEnabledFlow.flatMapLatest { on ->
                if (on) characterDao.observeByUuid(characterUuid).map { it?.joinedWorld == true }
                else flowOf(false)
            }.collect { _joinedWorld.value = it }
        }
        viewModelScope.launch {
            worldEnabledFlow.flatMapLatest { on ->
                if (on) worldNativeDao.observeAll().map { list -> list.any { it.recruitedCharacterUuid == characterUuid } }
                else flowOf(false)
            }.collect { _nativeOrigin.value = it }
        }
    }

    /** 兼容显式刷新入口（进段重组兜底）。 */
    fun refreshJoinedWorld() {
        viewModelScope.launch {
            if (!settingsRepository.getAppSettings().worldSystemEnabled) {
                _joinedWorld.value = false
                _nativeOrigin.value = false
                return@launch
            }
            _joinedWorld.value = characterDao.getByUuid(characterUuid)?.joinedWorld == true
            _nativeOrigin.value = worldNativeDao.getByRecruitedUuid(characterUuid) != null
        }
    }

    /** 直读库当前 joinedWorld（防御纵深·回写 StateFlow；世界关闭态恒 false）。 */
    suspend fun isJoinedWorldNow(): Boolean {
        if (!settingsRepository.getAppSettings().worldSystemEnabled) {
            _joinedWorld.value = false
            return false
        }
        val joined = characterDao.getByUuid(characterUuid)?.joinedWorld == true
        _joinedWorld.value = joined
        return joined
    }

    /** 直读库当前是否原住民出身（世界关闭态恒 false）。 */
    suspend fun isNativeOriginNow(): Boolean {
        if (!settingsRepository.getAppSettings().worldSystemEnabled) {
            _nativeOrigin.value = false
            return false
        }
        val native = worldNativeDao.getByRecruitedUuid(characterUuid) != null
        _nativeOrigin.value = native
        return native
    }

    /** 该角色绑定的书（按绑定先后·带条目数）。 */
    val boundBooks: StateFlow<List<WorldBookSummary>> =
        repository.observeBoundBookUuidsForCharacter(characterUuid)
            .combine(repository.observeBookSummaries()) { uuids, all ->
                uuids.mapNotNull { uuid -> all.firstOrNull { it.book.uuid == uuid } }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 可选列表 = 非全局书（全局书自动生效不参与选择）。 */
    val selectableBooks: StateFlow<List<WorldBookSummary>> = repository.observeBookSummaries()
        .map { list -> list.filter { !it.book.isGlobal } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 启用中的全局书（sheet 里只作提示行）。 */
    val globalBooks: StateFlow<List<WorldBookEntity>> = repository.observeAllBooks()
        .map { list -> list.filter { it.isGlobal && it.enabled } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 未入世或世界关闭态的常规单选（摘除 `bookUuid == null` 始终放行）。 */
    fun selectSole(bookUuid: String?) {
        viewModelScope.launch {
            if (isNativeOriginNow()) return@launch
            if (bookUuid != null && isJoinedWorldNow()) return@launch
            repository.setSoleBinding(characterUuid, bookUuid)
        }
    }

    /** 未入世或世界关闭态的常规多选切换（取消勾选 `!bound` 始终放行）。 */
    fun toggle(bookUuid: String, bound: Boolean) {
        viewModelScope.launch {
            if (isNativeOriginNow()) return@launch
            if (bound && isJoinedWorldNow()) return@launch
            if (bound) repository.bind(characterUuid, bookUuid) else repository.unbind(characterUuid, bookUuid)
        }
    }

    /** 用户在切换弹窗点确认后：单事务离开世界并挂载目标世界书（关闭态不触 membershipService）。 */
    fun switchLeaveAndBind(bookUuid: String, sole: Boolean) {
        viewModelScope.launch {
            if (!settingsRepository.getAppSettings().worldSystemEnabled) {
                if (sole) repository.setSoleBinding(characterUuid, bookUuid) else repository.bind(characterUuid, bookUuid)
                return@launch
            }
            if (isNativeOriginNow()) return@launch
            membershipService.leaveAndBindWorldBook(
                characterUuid = characterUuid,
                bookUuid = bookUuid,
                sole = sole,
                nowMs = System.currentTimeMillis(),
            )
        }
    }
}
