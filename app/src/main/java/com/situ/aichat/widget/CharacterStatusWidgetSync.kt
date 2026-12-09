package com.situ.aichat.widget

import android.content.Context
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 角色「此刻」状态小组件的响应式同步桥（13.9a）：按 [WidgetActiveRegistry] 动态门控，
 * 且经 3 列瘦投影 [CharacterRepository.observeIdentities] 监听身份变化，无小组件时 0 Room 订阅。
 */
@Singleton
class CharacterStatusWidgetSync private constructor(
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val updater: CharacterStatusWidgetUpdater,
    private val appContext: Context?,
    private val activeFlow: Flow<Boolean>,
    private val scope: CoroutineScope,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        conversationRepo: ConversationRepository,
        characterRepo: CharacterRepository,
        updater: CharacterStatusWidgetUpdater,
    ) : this(
        conversationRepo, characterRepo, updater, context,
        WidgetActiveRegistry.observe(WidgetKind.CHARACTER_STATUS),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    internal constructor(
        conversationRepo: ConversationRepository,
        characterRepo: CharacterRepository,
        updater: CharacterStatusWidgetUpdater,
        activeFlow: Flow<Boolean>,
        scope: CoroutineScope,
    ) : this(conversationRepo, characterRepo, updater, null, activeFlow, scope)

    private val started = AtomicBoolean(false)

    /** 幂等启动；由 [com.situ.aichat.ui.AppViewModel] 在 init 调用一次。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            appContext?.let {
                WidgetActiveRegistry.refreshFromSystem(it, WidgetKind.CHARACTER_STATUS, CharacterStatusGlanceWidgetReceiver::class.java)
            }
            activeFlow
                .distinctUntilChanged()
                .flatMapLatest { active ->
                    if (!active) emptyFlow()
                    else combine(conversationRepo.observeActive(), characterRepo.observeIdentities()) { convs, chars ->
                        val conv = CharacterStatusWidgetData.pickConversation(convs) ?: return@combine null
                        val character = chars.firstOrNull { it.uuid == conv.characterUuid }
                        Identity(conv.uuid, character?.name?.takeIf { it.isNotBlank() } ?: conv.title, character?.avatarPath)
                    }
                        .distinctUntilChanged()
                        .drop(1)
                }
                .collect { updater.refresh() }
        }
    }

    /** 主对话「身份指纹」：仅这些变化才重刷（状态串时间推进不在此列）。 */
    private data class Identity(val conversationUuid: String, val name: String, val avatarPath: String?)
}
