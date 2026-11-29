package com.situ.aichat.prompt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * T1-1（卷二 §3.1 / §7）：[MessageTimestampTag] 纯函数与锁定常量/正则单测。
 * 断言全部按图纸 §3.1 / §9 独立反推逐字手写。
 */
class MessageTimestampTagTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun format_matchesLockedPlanAVerbatim() {
        // 2026-11-28 = 周六，11:05 = 上午
        assertEquals(
            "<time>2026-11-28 周六 11:05 上午</time>",
            MessageTimestampTag.format(ms(2026, 11, 28, 11, 5), zone),
        )
        // 2026-09-26 = 周六，21:36 = 晚上
        assertEquals(
            "<time>2026-09-26 周六 21:36 晚上</time>",
            MessageTimestampTag.format(ms(2026, 9, 26, 21, 36), zone),
        )
        // 2026-11-29 = 周日，02:05 = 深夜；06:30 = 清晨；12:30 = 中午；15:45 = 下午
        assertEquals("<time>2026-11-29 周日 02:05 深夜</time>", MessageTimestampTag.format(ms(2026, 11, 29, 2, 5), zone))
        assertEquals("<time>2026-11-29 周日 06:30 清晨</time>", MessageTimestampTag.format(ms(2026, 11, 29, 6, 30), zone))
        assertEquals("<time>2026-11-29 周日 12:30 中午</time>", MessageTimestampTag.format(ms(2026, 11, 29, 12, 30), zone))
        assertEquals("<time>2026-11-29 周日 15:45 下午</time>", MessageTimestampTag.format(ms(2026, 11, 29, 15, 45), zone))
    }

    @Test
    fun formatShort_matchesLockedShortDateFormat() {
        assertEquals(
            "2026-11-28 周六 11:05",
            MessageTimestampTag.formatShort(ms(2026, 11, 28, 11, 5), zone),
        )
        assertEquals(
            "2026-08-17 周一 09:12",
            MessageTimestampTag.formatShort(ms(2026, 8, 17, 9, 12), zone),
        )
    }

    @Test
    fun lockedThresholds_matchBlueprint() {
        assertEquals(300_000L, MessageTimestampTag.USER_MERGE_GAP_MS)
        assertEquals(1_800_000L, MessageTimestampTag.ASSISTANT_SPLIT_GAP_MS)
        assertEquals("<time>", MessageTimestampTag.TAG_OPEN)
        assertEquals("</time>", MessageTimestampTag.TAG_CLOSE)
    }

    @Test
    fun echoStripRegex_matchesValidTagAndIgnoresNormalAngleBrackets() {
        val tag = "<time>2026-11-28 周六 11:05 上午</time>"
        assertTrue(MessageTimestampTag.ECHO_STRIP_REGEX.containsMatchIn(tag))
        assertEquals("你好", MessageTimestampTag.ECHO_STRIP_REGEX.replace("$tag 你好", "").trim())
        // 跨行不误吞正文
        assertFalse(MessageTimestampTag.ECHO_STRIP_REGEX.containsMatchIn("<time>2026-11-28\n你好</time>"))
        // 普通尖括号不误伤
        assertFalse(MessageTimestampTag.ECHO_STRIP_REGEX.containsMatchIn("a < b && c > d"))
        assertFalse(MessageTimestampTag.ECHO_STRIP_REGEX.containsMatchIn("<span>hello</span>"))
    }
}
