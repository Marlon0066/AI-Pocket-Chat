package com.situ.aichat.ui.settings

import androidx.camera.core.ImageProxy
import com.situ.aichat.util.QrCodec
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * T1-4（覆盖 E8）：`QrFrameAnalyzer` 后台单线程解码、结果切回 `resultExecutor`、
 * 同尺寸连续帧复用 YUV 缓冲（0 堆分配）与首帧命中后跳过解码且必关 `image.close()`。
 */
class QrFrameAnalyzerTest {

    @Before
    fun setUp() {
        mockkObject(QrCodec)
    }

    @After
    fun tearDown() {
        unmockkObject(QrCodec)
    }

    private fun fakeImage(width: Int = 16, height: Int = 16, rowStride: Int = 16): ImageProxy {
        val bytes = ByteArray(rowStride * height) { (it and 0xff).toByte() }
        val plane = mockk<ImageProxy.PlaneProxy> {
            every { buffer } returns ByteBuffer.wrap(bytes)
            every { this@mockk.rowStride } returns rowStride
        }
        return mockk(relaxed = true) {
            every { planes } returns arrayOf(plane)
            every { this@mockk.width } returns width
            every { this@mockk.height } returns height
        }
    }

    @Test
    fun consecutiveSameSizeFrames_reuseSameYBuffer_andCloseEveryFrame() {
        every { QrCodec.decodeYuvLuminance(any(), any(), any(), any(), any()) } returns null
        val analyzer = QrFrameAnalyzer { }

        val f1 = fakeImage(32, 24, 32)
        val f2 = fakeImage(32, 24, 32)
        analyzer.analyze(f1)
        val firstBuffer = analyzer.yBuffer
        assertEquals(32 * 24, firstBuffer.size)

        analyzer.analyze(f2)
        val secondBuffer = analyzer.yBuffer
        assertSame("同尺寸连续帧必须复用同一 ByteArray 实例", firstBuffer, secondBuffer)

        verify(exactly = 1) { f1.close() }
        verify(exactly = 1) { f2.close() }
    }

    @Test
    fun backgroundExecutorDecodes_dispatchesResultToResultExecutor_andSkipsSubsequentFrames() {
        val decodeThreadName = AtomicReference<String>()
        val resultThreadName = AtomicReference<String>()
        val decodeCalls = AtomicInteger(0)
        val decodedCount = AtomicInteger(0)
        val decodedValue = AtomicReference<String>()
        val latch = CountDownLatch(1)

        every { QrCodec.decodeYuvLuminance(any(), any(), any(), any(), any()) } answers {
            decodeThreadName.set(Thread.currentThread().name)
            if (decodeCalls.incrementAndGet() == 1) "aichat://cfg-payload" else "should-not-run"
        }

        val resultExec = Executors.newSingleThreadExecutor { r -> Thread(r, "test-main-callback") }
        val analyzerExec = Executors.newSingleThreadExecutor { r -> Thread(r, "qr-frame-analyzer") }
        try {
            val analyzer = QrFrameAnalyzer(
                resultExecutor = Executor { r -> resultExec.execute(r) },
            ) { text ->
                resultThreadName.set(Thread.currentThread().name)
                decodedValue.set(text)
                decodedCount.incrementAndGet()
                latch.countDown()
            }

            val f1 = fakeImage()
            val f2 = fakeImage()
            analyzerExec.execute { analyzer.analyze(f1) }
            analyzerExec.execute { analyzer.analyze(f2) }

            assertTrue("应在限时内完成解码回调", latch.await(5, TimeUnit.SECONDS))
            // 等待第二帧也执行完关闭
            analyzerExec.submit {}.get(5, TimeUnit.SECONDS)

            assertEquals("qr-frame-analyzer", decodeThreadName.get())
            assertEquals("test-main-callback", resultThreadName.get())
            assertEquals("aichat://cfg-payload", decodedValue.get())
            assertEquals(1, decodedCount.get())
            assertEquals("命中首帧后后续帧必须跳过解码", 1, decodeCalls.get())
            verify(exactly = 1) { f1.close() }
            verify(exactly = 1) { f2.close() }
        } finally {
            analyzerExec.shutdownNow()
            resultExec.shutdownNow()
        }
    }

    @Test
    fun cancelBeforeResultExecutorRuns_suppressesLateCallbackAfterLeaveScreen() {
        every { QrCodec.decodeYuvLuminance(any(), any(), any(), any(), any()) } returns "aichat://late-frame"
        val queued = mutableListOf<Runnable>()
        val delivered = AtomicInteger(0)
        val analyzer = QrFrameAnalyzer(
            resultExecutor = Executor { r -> queued.add(r) },
        ) {
            delivered.incrementAndGet()
        }

        val f1 = fakeImage()
        analyzer.analyze(f1)
        assertEquals("后台解出结果后已投递到主线程队列", 1, queued.size)

        // 模拟用户在主线程执行队列前退出扫码页（onDispose 调用 cancel）
        analyzer.cancel()
        queued.forEach { it.run() }

        assertEquals("离页 cancel 后迟到的主线程回调必须被静默丢弃", 0, delivered.get())
        verify(exactly = 1) { f1.close() }
    }
}
