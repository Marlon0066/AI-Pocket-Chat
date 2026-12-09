package com.situ.aichat.ui.world

import androidx.lifecycle.viewModelScope
import com.situ.aichat.data.local.dao.WorldDao
import com.situ.aichat.data.local.entity.WorldStateEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.world.WorldBootstrap
import com.situ.aichat.world.notify.WorldNotifyStateStore
import com.situ.aichat.world.stage.WorldStageService
import com.situ.aichat.world.stage.WorldTownCast
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * 性能卷一 · T2-6（E12）：[WorldViewModel] 两条 60s 轮询的前台门控验证。
 *
 * 验证：
 * ① 退后台 `onProcessForegroundChanged(false)` 后 presence 与 cast 轮询暂停不再调 `stageService`；
 * ② 回前台 `onProcessForegroundChanged(true)` 后两条轮询均立刻补刷 1 次；
 * ③ 同城再次 `startCastRefresh(sameCityId)`（Town → Interior 切换）经单调 token 立刻刷新；
 * ④ `onCleared` 干净摘除观察者不抛异常。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldViewModelForegroundPollTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun awaitCondition(message: String, predicate: () -> Boolean) {
        repeat(400) {
            if (predicate()) return
            Thread.sleep(5)
        }
        error("等待超时：$message")
    }

    @Test
    fun `退后台停轮询_回前台立补刷_同城再次startCastRefresh立刷新`() {
        val presenceCalls = AtomicInteger(0)
        val castCalls = AtomicInteger(0)

        val stage = mockk<WorldStageService>(relaxed = true)
        coEvery { stage.userPresenceCityId(any()) } coAnswers {
            presenceCalls.incrementAndGet()
            "city_yunye"
        }
        coEvery { stage.castOf(any(), any()) } coAnswers {
            castCalls.incrementAndGet()
            mockk<WorldTownCast>(relaxed = true)
        }
        val bootstrap = mockk<WorldBootstrap>()
        coEvery { bootstrap.ensureCreated(any()) } returns WorldStateEntity(seed = 42L, createdAt = 100L)
        val settingsRepo = mockk<SettingsRepository> {
            every { appSettings } returns flowOf(AppSettings(worldSystemEnabled = true))
        }

        val vm = WorldViewModel(
            bootstrap = bootstrap,
            notifyStateStore = WorldNotifyStateStore(context),
            sceneStrings = WorldSceneStrings(context),
            stageService = stage,
            worldDao = mockk<WorldDao>(relaxed = true),
            travelVm = mockk<WorldTravelSheetViewModel>(relaxed = true),
            conversationRepo = mockk<ConversationRepository>(relaxed = true),
            eavesdropService = mockk(relaxed = true),
            loreService = mockk(relaxed = true),
            residentService = mockk(relaxed = true),
            settingsRepository = settingsRepo,
            appContext = context,
        )
        try {
            // 等待初始 bootstrap + 首次 presence 刷新完成
            awaitCondition("初始 ui ready 与 presence 刷新") { vm.ui.value.ready && presenceCalls.get() >= 1 }

            // 开启某城 cast 轮询
            vm.startCastRefresh("city_yunye")
            awaitCondition("首次 cast 刷新") { castCalls.get() >= 1 }

            // 1) 同城再次 startCastRefresh（Town -> Interior）经单调 token 立即触发刷新
            val beforeSameCity = castCalls.get()
            vm.startCastRefresh("city_yunye")
            awaitCondition("同城再次 startCastRefresh 应立刷") { castCalls.get() > beforeSameCity }

            // 2) 退后台：等待片刻让在飞单次完成，随后记录基线；在后台期间不得新增调 stageService
            vm.onProcessForegroundChanged(false)
            Thread.sleep(60)
            val presenceBg = presenceCalls.get()
            val castBg = castCalls.get()
            // 后台态调用 startCastRefresh 也不得触发 stageService（等回前台才刷）
            vm.startCastRefresh("city_yunye")
            Thread.sleep(100)
            assertEquals("退后台期间 presence 不得再刷", presenceBg, presenceCalls.get())
            assertEquals("退后台期间 cast 不得再刷", castBg, castCalls.get())

            // 3) 回前台：两条轮询均应立刻补刷至少 1 次
            vm.onProcessForegroundChanged(true)
            awaitCondition("回前台 presence 立即补刷") { presenceCalls.get() > presenceBg }
            awaitCondition("回前台 cast 立即补刷") { castCalls.get() > castBg }
            assertTrue(presenceCalls.get() > presenceBg)
            assertTrue(castCalls.get() > castBg)
        } finally {
            vm.viewModelScope.cancel()
            WorldViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(vm)
        }
    }
}
