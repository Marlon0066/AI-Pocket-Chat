package com.situ.aichat.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.SettingsPreferences
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MomentRepository
import com.situ.aichat.data.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 底部导航 Tab 未读角标数据源（nav-shell-2，对齐 iOS MainTabView 的 chats/moments .badge）。
 *
 * - [chatsUnread]：未读消息总数（SUM(cachedUnreadCount)，非归档）= iOS chats UnreadCountSync 的 reduce 求和。
 * - [momentsUnread]：未读朋友圈通知条数 = iOS moments MomentUnreadCountSync 的 count。
 *
 * 两者口径有意不同（和 vs 计数），对齐 iOS，勿统一。
 */
@HiltViewModel
class NavBadgeViewModel @Inject constructor(
    conversationRepo: ConversationRepository,
    momentRepo: MomentRepository,
    settings: SettingsPreferences,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    val chatsUnread: StateFlow<Int> =
        conversationRepo.observeTotalUnread()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val momentsUnread: StateFlow<Int> =
        momentRepo.observeUnreadNotificationCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** 悬浮底栏背景不透明度（过渡丝滑化·A1；卷二锁定黄金值 0.90f）。 */
    val bottomNavOpacity: StateFlow<Float> =
        settings.bottomNavOpacity
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsPreferences.DEFAULT_BOTTOM_NAV_OPACITY)

    /** 世界系统一键总开关状态（卷四·默认关闭）。 */
    val worldSystemEnabled: StateFlow<Boolean> =
        settingsRepository.appSettings
            .map { it.worldSystemEnabled }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT_WORLD_SYSTEM_ENABLED)

    /** 冷启通知深链专用：挂起直读持久化值，杜绝 stateIn 初始默认值 false 误吞开启用户的世界通知深链（卷四 §3.4）。 */
    suspend fun isWorldSystemEnabledNow(): Boolean = settingsRepository.getAppSettings().worldSystemEnabled
}
