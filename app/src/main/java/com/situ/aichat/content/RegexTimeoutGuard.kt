package com.situ.aichat.content

import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 正则匹配回溯超时异常（纯内部控制流信号，由 [RegexTimeoutGuard] 捕获并回退原文）。
 */
internal class RegexTimeoutException : RuntimeException()

/**
 * 带截止时间采样检查的可中断 [CharSequence] 包装。
 *
 * 在 OpenJDK JVM（单测）下，`java.util.regex.Matcher` 逐字符回调 [get]，每 256 次采样一次
 * [System.nanoTime]（含首次 `n == 0`，采用差值比较防 `nanoTime` 溢出），可在原地立即中止灾难性回溯。
 *
 * 严守纯 JVM 零 `android.*` 依赖，以兼容纯 JVM 单元测试。
 */
internal class DeadlineCharSequence(
    private val delegate: CharSequence,
    private val deadlineNanos: Long,
    private val counter: IntArray = IntArray(1),
) : CharSequence {
    override val length: Int get() = delegate.length

    override fun get(index: Int): Char {
        val n = counter[0]++
        if ((n and CHECK_MASK) == 0 && (System.nanoTime() - deadlineNanos) > 0L) {
            throw RegexTimeoutException()
        }
        return delegate[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
        if ((System.nanoTime() - deadlineNanos) > 0L) throw RegexTimeoutException()
        return DeadlineCharSequence(delegate.subSequence(startIndex, endIndex), deadlineNanos, counter)
    }

    override fun toString(): String = delegate.toString()

    companion object {
        private const val CHECK_MASK: Int = 0xFF
    }
}

/**
 * 带单条规则回溯预算上限的正则替换封装：超时或非法替换模板均安全回退原文。
 *
 * **双引擎自适应防护**：
 * 1. 启动首次探测当前运行时 `Matcher` 是否读取 `CharSequence.get`（`< 0.05ms`）：
 *    - **OpenJDK JVM**：`Matcher` 支持 `CharSequence` 回调 → 原地经 [DeadlineCharSequence] 零线程开销熔断；
 *    - **Android ART / ICU4C**：`libcore Matcher.reset(CharSequence)` 会先调 `input.toString()` 绕过 `charAt` →
 *      自动切至**有界守护线程池（上限 4 线程 + `SynchronousQueue`）+ `Future.get(timeoutMs)` + 模式熔断器 + 超时线程降级为 `MIN_PRIORITY`**，
 *      确保真机聊天投递、后台恢复与设置页主线程测试按钮均在预算毫秒内返还原文、零 ANR、不拖死 `Dispatchers.Default`、不泄漏无限僵尸线程。
 */
internal object RegexTimeoutGuard {
    const val DEFAULT_TIMEOUT_MS: Long = 150L
    private const val MAX_WORKERS: Int = 4
    private const val MAX_TRIPPED_PATTERNS: Int = 128

    private val matcherReadsCharSequence: Boolean by lazy {
        var reads = false
        val probe = object : CharSequence {
            override val length: Int = 1
            override fun get(index: Int): Char {
                reads = true
                return 'a'
            }
            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = this
            override fun toString(): String = "a"
        }
        runCatching { Regex("a").replace(probe, "") }
        reads
    }

    private val trippedPatterns: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private val poolExecutor: ThreadPoolExecutor by lazy {
        val nextId = AtomicInteger(1)
        ThreadPoolExecutor(
            0,
            MAX_WORKERS,
            15L,
            TimeUnit.SECONDS,
            SynchronousQueue(),
        ) { runnable ->
            Thread(runnable, "regex-guard-${nextId.getAndIncrement()}").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
        }
    }

    fun replace(
        regex: Regex,
        content: String,
        replacement: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): String {
        val budgetMs = timeoutMs.coerceAtLeast(1L)
        return if (matcherReadsCharSequence) {
            replaceInline(regex, content, replacement, budgetMs)
        } else {
            replaceWithBoundedPool(regex, content, replacement, budgetMs, poolExecutor)
        }
    }

    private fun replaceInline(
        regex: Regex,
        content: String,
        replacement: String,
        budgetMs: Long,
    ): String {
        val deadline = System.nanoTime() + budgetMs * 1_000_000L
        return try {
            regex.replace(DeadlineCharSequence(content, deadline), replacement)
        } catch (_: RegexTimeoutException) {
            content
        } catch (_: Exception) {
            content
        }
    }

    internal fun replaceWithBoundedPool(
        regex: Regex,
        content: String,
        replacement: String,
        budgetMs: Long,
        executor: ThreadPoolExecutor = poolExecutor,
    ): String {
        val patternKey = "${regex.pattern}|${regex.options}"
        if (patternKey in trippedPatterns) return content

        val workerRef = AtomicReference<Thread?>(null)
        val future = try {
            executor.submit(
                Callable {
                    val current = Thread.currentThread()
                    workerRef.set(current)
                    try {
                        val innerDeadline = System.nanoTime() + (budgetMs + 150L) * 1_000_000L
                        regex.replace(DeadlineCharSequence(content, innerDeadline), replacement)
                    } catch (_: RegexTimeoutException) {
                        content
                    } catch (_: Exception) {
                        content
                    } finally {
                        workerRef.set(null)
                        runCatching {
                            if (current.priority != Thread.NORM_PRIORITY) current.priority = Thread.NORM_PRIORITY
                        }
                    }
                },
            )
        } catch (_: RejectedExecutionException) {
            return content
        }

        return try {
            future.get(budgetMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            tripPattern(patternKey)
            runCatching { workerRef.get()?.priority = Thread.MIN_PRIORITY }
            future.cancel(true)
            content
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            future.cancel(true)
            content
        } catch (_: Exception) {
            content
        }
    }

    private fun tripPattern(patternKey: String) {
        if (trippedPatterns.size >= MAX_TRIPPED_PATTERNS) trippedPatterns.clear()
        trippedPatterns.add(patternKey)
    }

    internal fun isPatternTrippedForTest(regex: Regex): Boolean =
        "${regex.pattern}|${regex.options}" in trippedPatterns

    internal fun resetForTest() {
        trippedPatterns.clear()
    }
}
