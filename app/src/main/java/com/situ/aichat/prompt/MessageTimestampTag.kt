package com.situ.aichat.prompt

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 历史消息不可变绝对时间戳尾标单源（时间感知重构卷二 §3.1）。
 *
 * 仅挂在在线聊天 `user`（及宠物）消息末尾，绝不碰 `assistant` 消息；使用绝对日期时间，跨午夜永不翻字、
 * 永不打碎历史前缀缓存。同时提供短绝对日期供 [PromptQuoteLine] 与 [MeetingTimelineAnnotation] 复用，
 * 以及回声剥离与上下文日志高亮共用的 [ECHO_STRIP_REGEX]。
 */
internal object MessageTimestampTag {
    const val TAG_OPEN = "<time>"
    const val TAG_CLOSE = "</time>"

    /** 用户连发合并阈值（锁定：5 分钟；< 5min 合并且只挂末条时间，>= 5min 拆分各自挂时间）。 */
    const val USER_MERGE_GAP_MS = 5L * 60 * 1000

    /** 助手连发分段阈值（锁定：30 分钟；>= 30min 或跨本地自然日拆分，绝不挂时间戳）。 */
    const val ASSISTANT_SPLIT_GAP_MS = 30L * 60 * 1000

    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val WEEKDAYS = listOf("日", "一", "二", "三", "四", "五", "六")

    /**
     * 完整尾标（锁定用户拍板格式 A）：`<time>2026-11-28 周六 11:05 上午</time>`。
     * 时段词复用同包 [scheduleTimeOfDayLabel]，不重复实现。
     */
    fun format(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val z = Instant.ofEpochMilli(millis).atZone(zone)
        val weekday = "周${WEEKDAYS[z.dayOfWeek.value % 7]}"
        val period = scheduleTimeOfDayLabel(z.hour)
        return "$TAG_OPEN${z.toLocalDate().format(DATE_FMT)} $weekday ${z.toLocalTime().format(TIME_FMT)} $period$TAG_CLOSE"
    }

    /** 短绝对日期时间（供 [PromptQuoteLine] / [MeetingTimelineAnnotation]）：`2026-11-28 周六 11:05`。 */
    fun formatShort(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val z = Instant.ofEpochMilli(millis).atZone(zone)
        val weekday = "周${WEEKDAYS[z.dayOfWeek.value % 7]}"
        return "${z.toLocalDate().format(DATE_FMT)} $weekday ${z.toLocalTime().format(TIME_FMT)}"
    }

    /**
     * 回声剥离与日志识别共用正则（ICU/JVM 双引擎安全：纯基础字符类、无 look-behind、无 \s）。
     * 与 [ReplyParser] 及 `ui/contextlog/model/LogSentModel` 单源互指。
     */
    val ECHO_STRIP_REGEX = Regex("""<time>[^<\n]{0,60}</time>""")
}
