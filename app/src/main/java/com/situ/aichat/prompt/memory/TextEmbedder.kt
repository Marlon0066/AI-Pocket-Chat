package com.situ.aichat.prompt.memory

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.LongBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * On-device sentence embedder backed by bge-small-zh-v1.5 (int8 ONNX) via ONNX Runtime.
 * Produces a 512-dim L2-normalized vector (CLS pooling). GMS-free, fully local.
 * 含文件缓存加载（[OnnxModelFileCache]）、8 槽 LRU 单飞去重、读写锁并发卸载保护。
 */
@Singleton
class TextEmbedder internal constructor(
    private val context: Context,
    private val customEngineLoader: (() -> EmbedEngine)?,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, customEngineLoader = null)

    /** 推理引擎内部测试接缝，便于 JVM/Robolectric 确定性压测单飞缓存与读写锁并发释放。 */
    internal interface EmbedEngine : AutoCloseable {
        fun embed(text: String): EmbedOutcome
    }

    private class OrtEmbedEngine(
        private val env: OrtEnvironment,
        private val session: OrtSession,
        private val tokenizer: BertTokenizer,
    ) : EmbedEngine {
        override fun embed(text: String): EmbedOutcome {
            val ids = tokenizer.encode(text, MAX_SEQUENCE_LENGTH)
            if (ids.size <= 2) return EmbedOutcome.NoContent // 只有 [CLS][SEP]，无实义内容

            val n = ids.size
            val shape = longArrayOf(1, n.toLong())
            var idTensor: OnnxTensor? = null
            var maskTensor: OnnxTensor? = null
            var typeTensor: OnnxTensor? = null
            return try {
                idTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { ids[it].toLong() }), shape)
                maskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { 1L }), shape)
                typeTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n) { 0L }), shape)
                val inputs = mapOf("input_ids" to idTensor, "attention_mask" to maskTensor, "token_type_ids" to typeTensor)
                session.run(inputs).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val lastHidden = result[0].value as Array<Array<FloatArray>> // [1, seq, 512]
                    EmbedOutcome.Ok(l2Normalize(lastHidden[0][0])) // CLS pooling
                }
            } catch (t: Throwable) {
                Log.e(TAG, "embed failed", t)
                EmbedOutcome.Failed // 推理异常 = 瞬态，绝不据此写永久哨兵
            } finally {
                idTensor?.close()
                maskTensor?.close()
                typeTensor?.close()
            }
        }

        override fun close() {
            // 仅关闭 OrtSession，绝不关闭进程全局单例 OrtEnvironment.getEnvironment()。
            runCatching { session.close() }.onFailure { Log.w(TAG, "ort session close failed: ${it.message}") }
        }
    }

    private val sessionLock = ReentrantReadWriteLock()
    @Volatile private var loadedEngine: EmbedEngine? = null
    private val sessionGeneration = AtomicLong(0L)

    private val cacheLock = Any()
    private val outcomeCache = object : LinkedHashMap<String, EmbedOutcome>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EmbedOutcome>?) = size > OUTCOME_CACHE_CAPACITY
    }
    private val inFlight = ConcurrentHashMap<String, CompletableFuture<EmbedOutcome>>()
    private val trimReleaseExecutor by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "text-embedder-trim").apply { isDaemon = true } }
    }

    /** 仅永久失败累加，满 [MAX_LOAD_FAILURES] 次本进程放弃；瞬态失败（OOM）不计入。 */
    @Volatile internal var loadFailures = 0
        private set

    /** 加载器最近一次结果（被动记录·**读取绝不触发加载**）。 */
    enum class LoadState { NOT_ATTEMPTED, LOADED, FAILED }

    private val _loadState = MutableStateFlow(LoadState.NOT_ATTEMPTED)
    val loadState: StateFlow<LoadState> = _loadState.asStateFlow()

    val isAvailable: Boolean
        get() = ensureLoaded() != null

    /** 嵌入结果三态：永久不可嵌（[NoContent]）与瞬态失败（[Failed]）严格分开。 */
    sealed interface EmbedOutcome {
        class Ok(val vector: FloatArray) : EmbedOutcome
        data object NoContent : EmbedOutcome
        data object Failed : EmbedOutcome
    }

    fun embed(text: String): FloatArray? = (embedDetailed(text) as? EmbedOutcome.Ok)?.vector

    /** 带失败归因的嵌入（8 槽 LRU + 同句在途单飞 + 读写锁降级；全局锁序严格 `sessionLock → cacheLock`）。 */
    fun embedDetailed(text: String): EmbedOutcome {
        val cacheKey = text.trim()
        synchronized(cacheLock) { outcomeCache[cacheKey] }?.let { return defensiveCopy(it) }

        val myFuture = CompletableFuture<EmbedOutcome>()
        val existing = inFlight.putIfAbsent(cacheKey, myFuture)
        if (existing != null) {
            val result = try {
                existing.get()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                EmbedOutcome.Failed
            } catch (_: Throwable) {
                EmbedOutcome.Failed
            }
            return defensiveCopy(result)
        }

        try {
            sessionLock.readLock().lock()
            var engine = loadedEngine
            if (engine == null) {
                sessionLock.readLock().unlock()
                sessionLock.writeLock().lock()
                try {
                    engine = loadedEngine ?: loadLocked()
                    if (engine == null) {
                        myFuture.complete(EmbedOutcome.Failed)
                        return EmbedOutcome.Failed
                    }
                    // 持有写锁时直接获取读锁完成原子锁降级，堵死加载后、推理前被并发卸载的缝隙。
                    sessionLock.readLock().lock()
                } finally {
                    sessionLock.writeLock().unlock()
                }
            }

            val gen: Long
            val outcome = try {
                gen = sessionGeneration.get()
                engine.embed(text)
            } finally {
                sessionLock.readLock().unlock()
            }

            if (outcome !is EmbedOutcome.Failed) {
                synchronized(cacheLock) {
                    if (sessionGeneration.get() == gen) outcomeCache[cacheKey] = outcome
                }
            }
            inFlight.remove(cacheKey, myFuture)
            myFuture.complete(outcome)
            return defensiveCopy(outcome)
        } finally {
            inFlight.remove(cacheKey, myFuture)
            if (!myFuture.isDone) myFuture.complete(EmbedOutcome.Failed)
        }
    }

    /** 响应系统内存压力回调：仅在真正严重压力下异步切后台写锁释放，主线程 0 ms 阻塞。 */
    fun onTrimMemory(level: Int) {
        if (!shouldReleaseForTrimLevel(level)) return
        if (loadedEngine == null && synchronized(cacheLock) { outcomeCache.isEmpty() }) return
        trimReleaseExecutor.execute { releaseSessionBlocking() }
    }

    internal fun releaseSessionBlocking() {
        sessionLock.writeLock().lock()
        try {
            sessionGeneration.incrementAndGet()
            synchronized(cacheLock) { outcomeCache.clear() }
            val old = loadedEngine
            loadedEngine = null
            if (old != null) runCatching { old.close() }.onFailure { Log.w(TAG, "embedder close failed: ${it.message}") }
            if (_loadState.value == LoadState.LOADED) _loadState.value = LoadState.NOT_ATTEMPTED
        } finally {
            sessionLock.writeLock().unlock()
        }
    }

    private fun ensureLoaded(): EmbedEngine? {
        loadedEngine?.let { return it }
        if (loadFailures >= MAX_LOAD_FAILURES) return null
        sessionLock.writeLock().lock()
        return try { loadedEngine ?: loadLocked() } finally { sessionLock.writeLock().unlock() }
    }

    private fun loadLocked(): EmbedEngine? {
        loadedEngine?.let { return it }
        if (loadFailures >= MAX_LOAD_FAILURES) return null
        return try {
            val engine = customEngineLoader?.invoke() ?: loadOrtEngine()
            loadedEngine = engine
            loadFailures = 0
            _loadState.value = LoadState.LOADED
            engine
        } catch (t: Throwable) {
            loadFailures = nextLoadFailureCount(loadFailures, t)
            if (loadFailures >= MAX_LOAD_FAILURES) _loadState.value = LoadState.FAILED
            val kind = if (isTransientFailure(t)) "transient·不计永久闩" else "permanent"
            Log.w(TAG, "embedder load failed [$kind] ($loadFailures/$MAX_LOAD_FAILURES) — ${t.message}")
            null
        }
    }

    private fun loadOrtEngine(): EmbedEngine {
        val modelFile = OnnxModelFileCache.resolveOrExtract(context, MODEL_PATH, VectorMemoryService.MODEL_SIGNATURE)
        val vocab = context.assets.open(VOCAB_PATH).bufferedReader().use { BertTokenizer.parseVocab(it.lineSequence()) }
        val intraOpThreads = resolveIntraOpThreads(Runtime.getRuntime().availableProcessors())
        val env = OrtEnvironment.getEnvironment()
        val session = OrtSession.SessionOptions().use { opts ->
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setIntraOpNumThreads(intraOpThreads)
            opts.setInterOpNumThreads(INTER_OP_THREADS)
            if (modelFile != null) {
                try {
                    env.createSession(modelFile.absolutePath, opts)
                } catch (t: Throwable) {
                    if (!isTransientFailure(t)) OnnxModelFileCache.invalidate(context, VectorMemoryService.MODEL_SIGNATURE)
                    throw t
                }
            } else {
                val modelBytes = context.assets.open(MODEL_PATH).use { it.readBytes() }
                env.createSession(modelBytes, opts)
            }
        }
        val source = if (modelFile != null) "file" else "memory"
        Log.i(TAG, "bge-small-zh-v1.5 embedder loaded (vocab=${vocab.size}, threads=$intraOpThreads, source=$source)")
        return OrtEmbedEngine(env, session, BertTokenizer(vocab))
    }

    private fun defensiveCopy(outcome: EmbedOutcome): EmbedOutcome =
        if (outcome is EmbedOutcome.Ok) EmbedOutcome.Ok(outcome.vector.copyOf()) else outcome

    companion object {
        private const val TAG = "TextEmbedder"
        internal const val MODEL_PATH = "models/bge-small-zh-v1.5/model_quantized.onnx"
        internal const val VOCAB_PATH = "models/bge-small-zh-v1.5/vocab.txt"
        const val MAX_SEQUENCE_LENGTH = 512

        internal const val OUTCOME_CACHE_CAPACITY = 8
        internal const val MAX_INTRA_OP_THREADS = 4
        internal const val MIN_INTRA_OP_THREADS = 1
        internal const val INTER_OP_THREADS = 1
        private const val MAX_LOAD_FAILURES = 3

        internal fun resolveIntraOpThreads(availableProcessors: Int): Int =
            (availableProcessors / 2).coerceIn(MIN_INTRA_OP_THREADS, MAX_INTRA_OP_THREADS)

        @Suppress("DEPRECATION")
        internal fun shouldReleaseForTrimLevel(level: Int): Boolean =
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL

        internal fun isTransientFailure(t: Throwable): Boolean =
            t is OutOfMemoryError || t.cause is OutOfMemoryError

        internal fun nextLoadFailureCount(current: Int, t: Throwable): Int =
            if (isTransientFailure(t)) current else current + 1

        internal fun l2Normalize(v: FloatArray): FloatArray {
            var sum = 0.0
            for (x in v) sum += x.toDouble() * x.toDouble()
            val norm = sqrt(sum).toFloat()
            if (norm <= 0f) return v
            return FloatArray(v.size) { v[it] / norm }
        }
    }
}
