package com.situ.aichat.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * T1-4（卷二 §3.3）：验证 [DateFormatters.cachedFormatter] 同键复用、跨 Locale 独立缓存与并发安全。
 */
class DateFormattersCacheTest {

    @Test
    fun samePatternAndLocale_returnsSameCachedInstance() {
        val f1 = DateFormatters.cachedFormatter("yyyy-MM-dd", Locale.US)
        val f2 = DateFormatters.cachedFormatter("yyyy-MM-dd", Locale.US)
        assertSame("相同 pattern+locale 必须命中同一缓存实例", f1, f2)
    }

    @Test
    fun differentLocales_areCachedIndependently() {
        val zh = DateFormatters.cachedFormatter("MMM d", Locale.CHINA)
        val en = DateFormatters.cachedFormatter("MMM d", Locale.US)
        assertNotSame("不同 Locale 必须独立缓存", zh, en)
        val sample = Instant.parse("2026-08-05T12:00:00Z").atZone(ZoneOffset.UTC)
        assertEquals("Aug 5", en.format(sample))
    }

    @Test
    fun concurrentAccessAndCacheCapEviction_areThreadSafe() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..80).map { i ->
                Callable {
                    val pattern = "'p$i'-MM-dd"
                    val fmt = DateFormatters.cachedFormatter(pattern, Locale.ROOT)
                    fmt.format(Instant.parse("2026-12-09T00:00:00Z").atZone(ZoneOffset.UTC))
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            assertEquals("p1-12-09", results.first())
            assertEquals("p80-12-09", results.last())
        } finally {
            pool.shutdownNow()
        }
    }
}
