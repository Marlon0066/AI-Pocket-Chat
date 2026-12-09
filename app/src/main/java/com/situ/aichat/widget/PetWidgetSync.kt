package com.situ.aichat.widget

import android.content.Context
import com.situ.aichat.data.repository.PetRepository
import com.situ.aichat.pet.toPetWidgetData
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
 * 宠物小组件的响应式同步桥（P11.3）：按 [WidgetActiveRegistry] 动态门控——桌面未摆放宠物小组件时零 Room 订阅，
 * 运行期中途新增立即接入观察并随状态变化刷新，删完最后一个立即退订释放。
 */
@Singleton
class PetWidgetSync private constructor(
    private val petRepository: PetRepository,
    private val updater: PetWidgetUpdater,
    private val appContext: Context?,
    private val activeFlow: Flow<Boolean>,
    private val scope: CoroutineScope,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        petRepository: PetRepository,
        updater: PetWidgetUpdater,
    ) : this(
        petRepository, updater, context,
        WidgetActiveRegistry.observe(WidgetKind.PET),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    internal constructor(
        petRepository: PetRepository,
        updater: PetWidgetUpdater,
        activeFlow: Flow<Boolean>,
        scope: CoroutineScope,
    ) : this(petRepository, updater, null, activeFlow, scope)

    private val started = AtomicBoolean(false)

    /** 幂等启动；由 [com.situ.aichat.ui.AppViewModel] 在 init 调用一次。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            appContext?.let { WidgetActiveRegistry.refreshFromSystem(it, WidgetKind.PET, PetGlanceWidgetReceiver::class.java) }
            activeFlow
                .distinctUntilChanged()
                .flatMapLatest { active ->
                    if (!active) emptyFlow()
                    else petRepository.observeAll()
                        .map { pets -> pets.maxByOrNull { it.lastInteractionDate ?: it.adoptedDate }?.toPetWidgetData() }
                        .distinctUntilChanged()
                        .drop(1)
                }
                .collect { updater.refresh() }
        }
    }
}
