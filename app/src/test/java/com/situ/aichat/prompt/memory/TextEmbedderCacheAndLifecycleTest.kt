package com.situ.aichat.prompt.memory

import android.content.ComponentCallbacks2
import android.content.Context
import com.situ.aichat.prompt.memory.TextEmbedder.EmbedEngine
import com.situ.aichat.prompt.memory.TextEmbedder.EmbedOutcome
import com.situ.aichat.prompt.memory.TextEmbedder.LoadState
import io.mockk.mockk
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1-1：[TextEmbedder] 8 槽 LRU、同句在途单飞去重、读写锁并发卸载与线程/内存压力策略单测。
 */
class TextEmbedderCacheAndLifecycleTest {

    private val dummyContext: Context = mockk(relaxed = true)

    @Test
    fun resolveIntraOpThreads_mapsProcessorCountsPerSpec() {
        assertEquals(1, TextEmbedder.resolveIntraOpThreads(1))
        assertEquals(1, TextEmbedder.resolveIntraOpThreads(2))
        assertEquals(2, TextEmbedder.resolveIntraOpThreads(4))
        assertEquals(3, TextEmbedder.resolveIntraOpThreads(6))
        assertEquals(4, TextEmbedder.resolveIntraOpThreads(8))
        assertEquals(4, TextEmbedder.resolveIntraOpThreads(16))
    }

    @Suppress("DEPRECATION")
    @Test
    fun shouldReleaseForTrimLevel_onlyTriggersOnSeverePressure() {
        assertFalse(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertFalse(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertFalse(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertTrue(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertTrue(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
        assertTrue(TextEmbedder.shouldReleaseForTrimLevel(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    @Test
    fun readingLoadState_neverTriggersEngineLoad() {
        val loadCount = AtomicInteger(0)
        val embedder = TextEmbedder(dummyContext) {
            loadCount.incrementAndGet()
            fakeEngine()
        }
        assertEquals(LoadState.NOT_ATTEMPTED, embedder.loadState.value)
        assertEquals(LoadState.NOT_ATTEMPTED, embedder.loadState.value)
        assertEquals(0, loadCount.get())
    }

    @Test
    fun lruCache_evictsOldestAfter8Slots_andSharesTrimmedKey() {
        val callCount = AtomicInteger(0)
        val embedder = TextEmbedder(dummyContext) {
            fakeEngine { text ->
                val c = callCount.incrementAndGet()
                EmbedOutcome.Ok(floatArrayOf(c.toFloat(), text.trim().length.toFloat()))
            }
        }

        // 空白归一共享键 + 独立防御副本
        val first = embedder.embedDetailed("  今天去海边看日落  ") as EmbedOutcome.Ok
        val second = embedder.embedDetailed("今天去海边看日落") as EmbedOutcome.Ok
        assertEquals("前后空白不同应命中同一缓存键", 1, callCount.get())
        assertNotSame(first.vector, second.vector)
        assertArrayEquals(first.vector, second.vector, 0f)
        // 修改返回数组绝不污染缓存
        first.vector[0] = -999f
        val third = embedder.embedDetailed("今天去海边看日落") as EmbedOutcome.Ok
        assertEquals(1f, third.vector[0], 0f)

        // 再插入 7 个不同 key 填满 8 槽（key 0..7）
        for (i in 1..7) {
            embedder.embedDetailed("query-$i")
        }
        assertEquals(8, callCount.get())

        // 命中第一个 key 刷新其 LRU 位置（现在 query-1 是最旧的）
        embedder.embedDetailed("今天去海边看日落")
        assertEquals(8, callCount.get())

        // 插入第 9 个不同 key，淘汰最旧的 query-1
        embedder.embedDetailed("query-8")
        assertEquals(9, callCount.get())

        // 原第一个 key 仍在缓存中
        embedder.embedDetailed("今天去海边看日落")
        assertEquals(9, callCount.get())

        // query-1 已被淘汰，重算
        embedder.embedDetailed("query-1")
        assertEquals(10, callCount.get())
    }

    @Test
    fun outcomeCache_cachesNoContent_neverCachesFailed() {
        val noContentCalls = AtomicInteger(0)
        val failedCalls = AtomicInteger(0)
        val failOnce = AtomicBoolean(true)
        val embedder = TextEmbedder(dummyContext) {
            fakeEngine { text ->
                when (text.trim()) {
                    "!!!" -> {
                        noContentCalls.incrementAndGet()
                        EmbedOutcome.NoContent
                    }
                    "flaky" -> {
                        failedCalls.incrementAndGet()
                        if (failOnce.compareAndSet(true, false)) {
                            EmbedOutcome.Failed
                        } else {
                            EmbedOutcome.Ok(floatArrayOf(0.5f, 0.5f))
                        }
                    }
                    else -> EmbedOutcome.Ok(floatArrayOf(1f))
                }
            }
        }

        assertEquals(EmbedOutcome.NoContent, embedder.embedDetailed("!!!"))
        assertEquals(EmbedOutcome.NoContent, embedder.embedDetailed("  !!!  "))
        assertEquals("NoContent 应进入缓存", 1, noContentCalls.get())

        assertEquals(EmbedOutcome.Failed, embedder.embedDetailed("flaky"))
        val retry = embedder.embedDetailed("flaky")
        assertTrue("Failed 不应写入缓存，下次应重试成功", retry is EmbedOutcome.Ok)
        assertEquals(2, failedCalls.get())
    }

    @Test
    fun inFlightSingleFlight_4ThreadsSameQuery_runsEngineOnceWithIndependentCopies() {
        val engineCalls = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val embedder = TextEmbedder(dummyContext) {
            fakeEngine {
                engineCalls.incrementAndGet()
                entered.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                EmbedOutcome.Ok(floatArrayOf(0.3f, 0.4f, 0.5f))
            }
        }

        val pool = Executors.newFixedThreadPool(4)
        try {
            val start = CountDownLatch(4)
            val futures = (0 until 4).map { idx ->
                pool.submit<EmbedOutcome> {
                    start.countDown()
                    start.await(5, TimeUnit.SECONDS)
                    embedder.embedDetailed(if (idx % 2 == 0) "同毫秒三路并发问句" else "  同毫秒三路并发问句  ")
                }
            }
            assertTrue("至少 1 线程进入引擎", entered.await(5, TimeUnit.SECONDS))
            Thread.sleep(60)
            release.countDown()

            val results = futures.map { it.get(5, TimeUnit.SECONDS) as EmbedOutcome.Ok }
            assertEquals("4 线程同句并发应只跑 1 次引擎", 1, engineCalls.get())
            for (i in results.indices) {
                assertArrayEquals(floatArrayOf(0.3f, 0.4f, 0.5f), results[i].vector, 0f)
                for (j in i + 1 until results.size) {
                    assertNotSame("每个线程必须拿到独立副本", results[i].vector, results[j].vector)
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun concurrentInferenceAndRelease_neverUsesClosedEngine_andResetsStateSafely() {
        val activeCalls = AtomicInteger(0)
        val useAfterCloseCount = AtomicInteger(0)
        val loadCount = AtomicInteger(0)
        val closeCount = AtomicInteger(0)

        val embedder = TextEmbedder(dummyContext) {
            val id = loadCount.incrementAndGet()
            val closed = AtomicBoolean(false)
            object : EmbedEngine {
                override fun embed(text: String): EmbedOutcome {
                    activeCalls.incrementAndGet()
                    try {
                        if (closed.get()) useAfterCloseCount.incrementAndGet()
                        Thread.sleep(2)
                        if (closed.get()) useAfterCloseCount.incrementAndGet()
                        return EmbedOutcome.Ok(floatArrayOf(id.toFloat(), text.length.toFloat()))
                    } finally {
                        activeCalls.decrementAndGet()
                    }
                }

                override fun close() {
                    if (activeCalls.get() > 0) useAfterCloseCount.incrementAndGet()
                    closed.set(true)
                    closeCount.incrementAndGet()
                }
            }
        }

        val pool = Executors.newFixedThreadPool(5)
        try {
            val stop = AtomicBoolean(false)
            val workers = (0 until 4).map { workerIdx ->
                pool.submit {
                    var step = 0
                    while (!stop.get()) {
                        val out = embedder.embedDetailed("concurrent-$workerIdx-${step++}")
                        assertTrue("并发压测期间不应返回 Failed", out is EmbedOutcome.Ok)
                    }
                }
            }
            val releaser = pool.submit {
                repeat(15) {
                    Thread.sleep(4)
                    embedder.releaseSessionBlocking()
                }
                stop.set(true)
            }

            releaser.get(15, TimeUnit.SECONDS)
            workers.forEach { it.get(15, TimeUnit.SECONDS) }

            assertEquals("读写锁必须保证零 use-after-close", 0, useAfterCloseCount.get())
            assertTrue("应发生多次释放与重载", closeCount.get() >= 1 && loadCount.get() >= 2)

            // 主动释放后状态应由 LOADED 复位 NOT_ATTEMPTED，且下次调用可无缝重载恢复 LOADED
            embedder.embedDetailed("final-warm")
            assertEquals(LoadState.LOADED, embedder.loadState.value)
            embedder.releaseSessionBlocking()
            assertEquals(LoadState.NOT_ATTEMPTED, embedder.loadState.value)
            assertTrue(embedder.embedDetailed("after-release") is EmbedOutcome.Ok)
            assertEquals(LoadState.LOADED, embedder.loadState.value)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun releaseSessionBlocking_doesNotOverwriteFailedState() {
        val embedder = TextEmbedder(dummyContext) { throw IOException("corrupt model") }
        repeat(3) { embedder.isAvailable }
        assertEquals(LoadState.FAILED, embedder.loadState.value)

        embedder.releaseSessionBlocking()
        assertEquals("FAILED 状态绝不可被卸载逻辑覆写", LoadState.FAILED, embedder.loadState.value)
    }

    @Test
    fun inFlightWaiter_whenInterrupted_restoresInterruptFlagAndReturnsFailed() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val embedder = TextEmbedder(dummyContext) {
            fakeEngine {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                EmbedOutcome.Ok(floatArrayOf(1f, 0f))
            }
        }
        val owner = Thread { embedder.embedDetailed("interrupt-test-query") }
        val interruptedAfterReturn = AtomicBoolean(false)
        var waiterOutcome: EmbedOutcome? = null
        val waiter = Thread {
            waiterOutcome = embedder.embedDetailed("interrupt-test-query")
            interruptedAfterReturn.set(Thread.currentThread().isInterrupted)
        }
        owner.start()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        waiter.start()
        Thread.sleep(40)
        waiter.interrupt()
        waiter.join(5_000)
        release.countDown()
        owner.join(5_000)

        assertEquals(EmbedOutcome.Failed, waiterOutcome)
        assertTrue("等待单飞结果被中断后必须恢复线程中断标志", interruptedAfterReturn.get())
    }

    private fun fakeEngine(
        onEmbed: (String) -> EmbedOutcome = { EmbedOutcome.Ok(floatArrayOf(1f)) },
    ): EmbedEngine = object : EmbedEngine {
        override fun embed(text: String): EmbedOutcome = onEmbed(text)
        override fun close() = Unit
    }
}
