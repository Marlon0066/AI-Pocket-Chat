package com.situ.aichat.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import com.situ.aichat.data.local.dao.CharacterIdentity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MomentPostEntity
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MomentRepository
import com.situ.aichat.data.repository.PetRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.Runs
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 性能卷一 · T2-7（E13）：3 个桌面小组件同步桥动态 0 订阅门控与 3 个 Receiver 驱动验证。
 *
 * 覆盖 [PetWidgetSync]、[CharacterStatusWidgetSync]、[MomentWidgetSync]：
 * ① 初始 `active = false` 时上游 Room Flow 订阅计数恒为 0；
 * ② 运行期切 `active = true` 立刻建立订阅，数据变更后触发 `updater.refresh()`；
 * ③ 切回 `active = false` 立刻取消订阅释放回 0；
 * ④ 3 个 Receiver 的 `onEnabled`/`onUpdate`/`onDisabled` 正确更新 [WidgetActiveRegistry]；
 * ⑤ `AppWidgetManager` 异常环境安全兜底为 `false`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetSyncDynamicGateTest {

    @Before
    fun setUp() = WidgetActiveRegistry.resetForTest()

    @After
    fun tearDown() = WidgetActiveRegistry.resetForTest()

    private fun awaitCondition(message: String, predicate: () -> Boolean) {
        repeat(400) {
            if (predicate()) return
            Thread.sleep(5)
        }
        error("等待超时：$message")
    }

    @Test
    fun `PetWidgetSync 无组件零订阅_中途新增即接入并随变更刷新_删完退订释放`() {
        val activeSubs = AtomicInteger(0)
        val petsFlow = MutableStateFlow(
            listOf(CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 80, adoptedDate = 100L)),
        )
        val petRepo = mockk<PetRepository>()
        every { petRepo.observeAll() } returns petsFlow
            .onStart { activeSubs.incrementAndGet() }
            .onCompletion { activeSubs.decrementAndGet() }

        val refreshCount = AtomicInteger(0)
        val updater = mockk<PetWidgetUpdater>()
        coEvery { updater.refresh() } coAnswers { refreshCount.incrementAndGet() }

        val activeGate = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sync = PetWidgetSync(petRepo, updater, activeGate, scope)
            sync.start()
            Thread.sleep(60)
            assertEquals("无小组件时 Room 订阅数必须为 0", 0, activeSubs.get())
            assertEquals(0, refreshCount.get())

            // 运行期用户新增小组件
            activeGate.value = true
            awaitCondition("激活后应建立 1 条 Room 订阅") { activeSubs.get() == 1 }
            Thread.sleep(40)
            assertEquals("首帧 drop(1) 不额外刷", 0, refreshCount.get())

            // 宠物状态变化 → 触发刷新
            petsFlow.value = listOf(
                CharacterPetEntity(uuid = "p1", name = "团子", speciesRaw = "cat", characterUuid = "c1", hunger = 50, adoptedDate = 100L),
            )
            awaitCondition("状态变动应触发 refresh") { refreshCount.get() == 1 }

            // 删完最后一个小组件 → 立即退订
            activeGate.value = false
            awaitCondition("停用后应立刻释放 Room 订阅") { activeSubs.get() == 0 }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `CharacterStatusWidgetSync 无组件零订阅_激活走瘦投影observeIdentities_删完退订`() {
        val convSubs = AtomicInteger(0)
        val charSubs = AtomicInteger(0)
        val convsFlow = MutableStateFlow(
            listOf(ConversationEntity(uuid = "conv-1", title = "标题", characterUuid = "c1", creationDate = 0L, lastMessageDate = 1000L)),
        )
        val charsFlow = MutableStateFlow(listOf(CharacterIdentity("c1", "林夕", null)))

        val convRepo = mockk<ConversationRepository>()
        every { convRepo.observeActive() } returns convsFlow
            .onStart { convSubs.incrementAndGet() }
            .onCompletion { convSubs.decrementAndGet() }
        val charRepo = mockk<CharacterRepository>(relaxed = true)
        every { charRepo.observeIdentities() } returns charsFlow
            .onStart { charSubs.incrementAndGet() }
            .onCompletion { charSubs.decrementAndGet() }

        val refreshCount = AtomicInteger(0)
        val updater = mockk<CharacterStatusWidgetUpdater>()
        coEvery { updater.refresh() } coAnswers { refreshCount.incrementAndGet() }

        val activeGate = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sync = CharacterStatusWidgetSync(convRepo, charRepo, updater, activeGate, scope)
            sync.start()
            Thread.sleep(60)
            assertEquals(0, convSubs.get())
            assertEquals(0, charSubs.get())

            activeGate.value = true
            awaitCondition("激活后两条上游流各 1 条订阅") { convSubs.get() == 1 && charSubs.get() == 1 }
            charsFlow.value = listOf(CharacterIdentity("c1", "林夕改名", "/new.png"))
            awaitCondition("改名后应触发 refresh") { refreshCount.get() == 1 }

            activeGate.value = false
            awaitCondition("停用后两条上游流归 0") { convSubs.get() == 0 && charSubs.get() == 0 }
            coVerify(exactly = 0) { charRepo.observeAll() }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `MomentWidgetSync 无组件零订阅_中途新增接入并随新帖刷新_删完退订`() {
        val postSubs = AtomicInteger(0)
        val postFlow = MutableStateFlow<MomentPostEntity?>(
            MomentPostEntity(uuid = "m1", content = "早安", timestamp = 1_000L, authorTypeRaw = "character", characterUuid = "c1"),
        )
        val momentRepo = mockk<MomentRepository>()
        every { momentRepo.observeLatestCharacterPost() } returns postFlow
            .onStart { postSubs.incrementAndGet() }
            .onCompletion { postSubs.decrementAndGet() }

        val refreshCount = AtomicInteger(0)
        val updater = mockk<MomentWidgetUpdater>()
        coEvery { updater.refresh() } coAnswers { refreshCount.incrementAndGet() }

        val activeGate = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sync = MomentWidgetSync(momentRepo, updater, activeGate, scope)
            sync.start()
            Thread.sleep(60)
            assertEquals(0, postSubs.get())

            activeGate.value = true
            awaitCondition("激活后应建立订阅") { postSubs.get() == 1 }
            postFlow.value = MomentPostEntity(uuid = "m2", content = "晚安", timestamp = 2_000L, authorTypeRaw = "character", characterUuid = "c1")
            awaitCondition("新帖应触发 refresh") { refreshCount.get() == 1 }

            activeGate.value = false
            awaitCondition("停用后应立刻释放订阅") { postSubs.get() == 0 }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `三个 Receiver 回调正确驱动 WidgetActiveRegistry 且异常环境安全兜底 false`() {
        val context = RuntimeEnvironment.getApplication()
        val manager = AppWidgetManager.getInstance(context)

        val petReceiver = spyk(PetGlanceWidgetReceiver())
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.PET).value)
        petReceiver.onEnabled(context)
        assertTrue(WidgetActiveRegistry.observe(WidgetKind.PET).value)
        petReceiver.onDisabled(context)
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.PET).value)

        // 为 GlanceAppWidgetReceiver.onUpdate 内部的 goAsync() 注入可控 PendingResult 并等其 finish()，彻底防 COROUTINE-LEAK。
        fun <T : BroadcastReceiver> invokeOnUpdateSafely(receiver: T, call: (T) -> Unit) {
            val done = CountDownLatch(1)
            val pr = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
            every { pr.finish() } answers { done.countDown() }
            every { receiver.goAsync() } returns pr
            call(receiver)
            assertTrue("Glance goAsync 协程应在 5 秒内收尾", done.await(5, TimeUnit.SECONDS))
        }

        invokeOnUpdateSafely(petReceiver) { it.onUpdate(context, manager, intArrayOf()) }
        assertFalse("空 appWidgetIds 不得误标激活", WidgetActiveRegistry.observe(WidgetKind.PET).value)
        invokeOnUpdateSafely(petReceiver) { it.onUpdate(context, manager, intArrayOf(7)) }
        assertTrue("非空 appWidgetIds 应标激活（兜底仅发 onUpdate 的 ROM）", WidgetActiveRegistry.observe(WidgetKind.PET).value)

        val charReceiver = CharacterStatusGlanceWidgetReceiver()
        charReceiver.onEnabled(context)
        assertTrue(WidgetActiveRegistry.observe(WidgetKind.CHARACTER_STATUS).value)
        charReceiver.onDisabled(context)
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.CHARACTER_STATUS).value)

        val momentReceiver = spyk(MomentFeedGlanceWidgetReceiver())
        invokeOnUpdateSafely(momentReceiver) { it.onUpdate(context, manager, intArrayOf(9)) }
        assertTrue(WidgetActiveRegistry.observe(WidgetKind.MOMENT).value)
        momentReceiver.onDisabled(context)
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.MOMENT).value)

        // 异常 Context 环境安全兜底为 false
        WidgetActiveRegistry.setActive(WidgetKind.PET, true)
        val brokenContext = mockk<Context>()
        every { brokenContext.getSystemService(any<String>()) } throws RuntimeException("boom")
        WidgetActiveRegistry.refreshFromSystem(brokenContext, WidgetKind.PET, PetGlanceWidgetReceiver::class.java)
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.PET).value)
    }

    @Test
    fun `refreshFromSystem 探测期间收到广播激活_旧探测结果绝不倒退覆盖新状态`() {
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.PET).value)
        // 模拟后台探测先启动读到 epoch=0，IPC 期间主线程 onEnabled 抢先置 true，随后旧探测返回 false
        WidgetActiveRegistry.refreshWithProbe(WidgetKind.PET) {
            WidgetActiveRegistry.setActive(WidgetKind.PET, true)
            false
        }
        assertTrue(
            "探测期间收到广播 setActive(true) 后，过时探测返回 false 不得倒退覆盖",
            WidgetActiveRegistry.observe(WidgetKind.PET).value,
        )

        // 无并发写入干扰时，正常探测结果应生效
        WidgetActiveRegistry.refreshWithProbe(WidgetKind.PET) { false }
        assertFalse(WidgetActiveRegistry.observe(WidgetKind.PET).value)
        WidgetActiveRegistry.refreshWithProbe(WidgetKind.PET) { true }
        assertTrue(WidgetActiveRegistry.observe(WidgetKind.PET).value)
    }
}
