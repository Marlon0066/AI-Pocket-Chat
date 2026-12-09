package com.situ.aichat.prompt.memory

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.LongBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T3-1：真实 Android ART + 真 24 MB `model_quantized.onnx` + `libonnxruntime.so` 原生精度与并发卸载压测。
 */
@RunWith(AndroidJUnit4::class)
class TextEmbedderDeviceTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun optimizedFileLoadedEmbedder_matchesLegacyByteArrayBaseline_andExtractsExactBytes() {
        val samples = listOf(
            "今天傍晚一起去江边吹风，晚霞特别温柔。",
            "Remember to bring the umbrella before meeting at 7pm.",
            "我们上次约定周末去吃那家老字号小笼包，你记得吗？",
            "ONNX Runtime 1.24.3 bge-small-zh-v1.5 端侧向量检索测试 2026",
            "昨晚聊到小时候养过一只橘猫，总是趴在书桌上打呼噜。",
            "Hello 世界，这是一段中英混排且带标点、数字 12345 的长对话记忆样本！",
        )

        // 先清旧缓存确保本次真实走 64 KB 流式提取
        val cacheDir = File(context.cacheDir, OnnxModelFileCache.CACHE_SUBDIR)
        cacheDir.deleteRecursively()

        val embedder = TextEmbedder(context)
        assertEquals(TextEmbedder.LoadState.NOT_ATTEMPTED, embedder.loadState.value)

        // 与旧基线（bytes + 默认 SessionOptions）逐句比对
        val baselineVectors = runLegacyBaseline(context, samples)
        val optimizedVectors = samples.map { text ->
            val out = embedder.embedDetailed(text)
            assertTrue("样本应嵌入成功: $out", out is TextEmbedder.EmbedOutcome.Ok)
            (out as TextEmbedder.EmbedOutcome.Ok).vector
        }

        // 验证缓存文件精确落盘 24,010,842 字节
        val extracted = File(cacheDir, "${VectorMemoryService.MODEL_SIGNATURE}.onnx")
        assertTrue("模型缓存文件应存在", extracted.isFile)
        assertEquals("模型缓存字节长度应精确匹配 APK 资产", 24_010_842L, extracted.length())
        assertEquals(TextEmbedder.LoadState.LOADED, embedder.loadState.value)

        for (i in samples.indices) {
            val base = baselineVectors[i]
            val opt = optimizedVectors[i]
            assertEquals(512, base.size)
            assertEquals(512, opt.size)
            val l2Diff = l2Distance(base, opt)
            val cosine = VectorMemoryService.cosineSimilarity(base, opt)
            assertTrue("样本#$i L2 差过大: $l2Diff", l2Diff < 1e-6)
            assertTrue("样本#$i 余弦漂移: $cosine", cosine > 0.999999)
        }

        // 纯空白与纯不可切内容（≤2 token）返回 NoContent
        assertEquals(TextEmbedder.EmbedOutcome.NoContent, embedder.embedDetailed("   \n\t  "))
        embedder.releaseSessionBlocking()
    }

    @Test
    fun concurrent8ThreadsEmbedAndRelease_zeroCrash_andReloadsCleanly() {
        val embedder = TextEmbedder(context)
        val phrases = listOf(
            "第一句用来压测多线程并发推理的中文句子",
            "第二句聊到周末去爬山看日出和喝热咖啡",
            "Third phrase testing mixed English Chinese ONNX stability",
            "第四句记录今天的心情和刚刚发生的小确幸",
        )
        val pool = Executors.newFixedThreadPool(9)
        val stop = AtomicBoolean(false)
        val firstError = AtomicReference<Throwable?>(null)
        try {
            val workers = (0 until 8).map { workerIdx ->
                pool.submit {
                    var iter = 0
                    while (!stop.get() && firstError.get() == null) {
                        try {
                            val text = phrases[(workerIdx + iter) % phrases.size] + " #$iter"
                            val out = embedder.embedDetailed(text)
                            if (out !is TextEmbedder.EmbedOutcome.Ok || out.vector.size != 512) {
                                firstError.compareAndSet(null, AssertionError("Unexpected outcome: $out"))
                            }
                            iter++
                        } catch (t: Throwable) {
                            firstError.compareAndSet(null, t)
                        }
                    }
                }
            }
            val releaser = pool.submit {
                try {
                    repeat(5) {
                        Thread.sleep(80)
                        embedder.releaseSessionBlocking()
                    }
                } catch (t: Throwable) {
                    firstError.compareAndSet(null, t)
                } finally {
                    stop.set(true)
                }
            }

            releaser.get(30, TimeUnit.SECONDS)
            workers.forEach { it.get(30, TimeUnit.SECONDS) }
            assertNull("并发压测出现异常: ${firstError.get()}", firstError.get())

            // 压测收尾后再卸载并重加载，验证最终仍可产出有效 512 维向量
            embedder.releaseSessionBlocking()
            assertEquals(TextEmbedder.LoadState.NOT_ATTEMPTED, embedder.loadState.value)
            val after = embedder.embedDetailed("压测完成后重新加载验证向量有效性")
            assertTrue("卸载后应能无缝重载", after is TextEmbedder.EmbedOutcome.Ok)
            assertEquals(512, (after as TextEmbedder.EmbedOutcome.Ok).vector.size)
            assertEquals(TextEmbedder.LoadState.LOADED, embedder.loadState.value)
        } finally {
            pool.shutdownNow()
            embedder.releaseSessionBlocking()
        }
    }

    private fun runLegacyBaseline(context: Context, samples: List<String>): List<FloatArray> {
        val modelBytes = context.assets.open(TextEmbedder.MODEL_PATH).use { it.readBytes() }
        val vocab = context.assets.open(TextEmbedder.VOCAB_PATH).bufferedReader().use {
            BertTokenizer.parseVocab(it.lineSequence())
        }
        val tokenizer = BertTokenizer(vocab)
        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { opts ->
            env.createSession(modelBytes, opts).use { session ->
                samples.map { text ->
                    val ids = tokenizer.encode(text, TextEmbedder.MAX_SEQUENCE_LENGTH)
                    val n = ids.size
                    val shape = longArrayOf(1, n.toLong())
                    OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { ids[it].toLong() }), shape).use { idT ->
                        OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { 1L }), shape).use { maskT ->
                            OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { 0L }), shape).use { typeT ->
                                val inputs = mapOf(
                                    "input_ids" to idT,
                                    "attention_mask" to maskT,
                                    "token_type_ids" to typeT,
                                )
                                session.run(inputs).use { result ->
                                    @Suppress("UNCHECKED_CAST")
                                    val lastHidden = result[0].value as Array<Array<FloatArray>>
                                    TextEmbedder.l2Normalize(lastHidden[0][0])
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun l2Distance(a: FloatArray, b: FloatArray): Double {
        var sum = 0.0
        for (i in a.indices) {
            val d = a[i].toDouble() - b[i].toDouble()
            sum += d * d
        }
        return sqrt(sum)
    }
}
