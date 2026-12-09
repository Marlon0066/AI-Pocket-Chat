package com.situ.aichat.prompt.saver

import java.time.Instant
import java.time.ZoneId

/** 全仓自然日零点对齐滑窗单源：同一本地自然日内返回恒定 epoch 毫秒，消除滚动毫秒边界引发的缓存击穿。 */
object CacheDayWindow {
    fun startOfCalendarDaysAgo(
        nowMillis: Long,
        daysAgo: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val safeDays = daysAgo.coerceAtLeast(0L)
        return Instant.ofEpochMilli(nowMillis)
            .atZone(zone)
            .toLocalDate()
            .minusDays(safeDays)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    }
}
