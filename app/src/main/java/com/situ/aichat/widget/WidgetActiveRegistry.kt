package com.situ.aichat.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** 桌面小组件种类（单源枚举，覆盖宠物 / 角色状态 / 朋友圈 3 个小组件）。 */
enum class WidgetKind {
    PET,
    CHARACTER_STATUS,
    MOMENT,
}

/**
 * 桌面小组件动态在位注册表：驱动 3 个 `*WidgetSync` 实现「无小组件 0 Room 订阅、运行期中途新增立即接通、
 * 删完最后一个立即退订」的零浪费动态门控。
 *
 * 维护按种类隔离的写入代次 [epochs]：后台 [refreshFromSystem] IPC 期间若收到主线程广播 [setActive]
 *（`onEnabled`/`onUpdate`/`onDisabled`），旧探测结果不会倒退覆盖更新鲜的广播状态。
 */
object WidgetActiveRegistry {
    private val states: Map<WidgetKind, MutableStateFlow<Boolean>> =
        WidgetKind.entries.associateWith { MutableStateFlow(false) }
    private val epochs: Map<WidgetKind, AtomicLong> =
        WidgetKind.entries.associateWith { AtomicLong(0L) }
    private val writeLock = Any()

    fun observe(kind: WidgetKind): StateFlow<Boolean> = states.getValue(kind).asStateFlow()

    fun setActive(kind: WidgetKind, active: Boolean) {
        synchronized(writeLock) {
            epochs.getValue(kind).incrementAndGet()
            states.getValue(kind).value = active
        }
    }

    /**
     * 探测系统桌面是否已摆放 [receiverClass] 对应的小组件并回写注册表。
     * 必须在后台协程调用，绝不在主线程调用；异常或无小组件能力环境安全兜底为 `false`。
     */
    fun refreshFromSystem(context: Context, kind: WidgetKind, receiverClass: Class<*>) {
        refreshWithProbe(kind) {
            AppWidgetManager.getInstance(context)
                ?.getAppWidgetIds(ComponentName(context, receiverClass))
                ?.isNotEmpty() == true
        }
    }

    internal fun refreshWithProbe(kind: WidgetKind, probe: () -> Boolean) {
        val epochBefore = epochs.getValue(kind).get()
        val active = runCatching(probe).getOrDefault(false)
        synchronized(writeLock) {
            if (epochs.getValue(kind).get() == epochBefore) {
                states.getValue(kind).value = active
            }
        }
    }

    internal fun resetForTest() {
        synchronized(writeLock) {
            epochs.values.forEach { it.incrementAndGet() }
            states.values.forEach { it.value = false }
        }
    }
}
