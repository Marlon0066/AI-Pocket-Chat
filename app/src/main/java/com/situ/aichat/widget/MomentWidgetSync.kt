package com.situ.aichat.widget

import android.content.Context
import com.situ.aichat.data.repository.MomentRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 最新动态（朋友圈）小组件的响应式同步桥（13.9b）：按 [WidgetActiveRegistry] 动态门控——
 * 桌面未摆放组件时零 Room 订阅，运行期中途新增立即接入观察，删完最后一个立即退订释放。
 */
@Singleton
class MomentWidgetSync private constructor(
    private val momentRepository: MomentRepository,
    private val updater: MomentWidgetUpdater,
    private val appContext: Context?,
    private val activeFlow: Flow<Boolean>,
    private val scope: CoroutineScope,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        momentRepository: MomentRepository,
        updater: MomentWidgetUpdater,
    ) : this(
        momentRepository, updater, context,
        WidgetActiveRegistry.observe(WidgetKind.MOMENT),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    internal constructor(
        momentRepository: MomentRepository,
        updater: MomentWidgetUpdater,
        activeFlow: Flow<Boolean>,
        scope: CoroutineScope,
    ) : this(momentRepository, updater, null, activeFlow, scope)

    private val started = AtomicBoolean(false)

    /** 幂等启动；由 [com.situ.aichat.ui.AppViewModel] 在 init 调用一次。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            appContext?.let {
                WidgetActiveRegistry.refreshFromSystem(it, WidgetKind.MOMENT, MomentFeedGlanceWidgetReceiver::class.java)
            }
            activeFlow
                .distinctUntilChanged()
                .flatMapLatest { active ->
                    if (!active) emptyFlow()
                    else momentRepository.observeLatestCharacterPost()
                        .map { post -> post?.let { Identity(it.uuid, it.content, it.timestamp) } }
                        .distinctUntilChanged()
                        .drop(1)
                }
                .collect { updater.refresh() }
        }
    }

    /** 最新角色帖「身份指纹」：仅这些变化才重刷（相对时间流逝不在此列）。 */
    private data class Identity(val postUuid: String, val content: String, val timestamp: Long)
}
