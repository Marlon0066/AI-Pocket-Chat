package com.situ.aichat.prompt.growth

import com.situ.aichat.data.model.AffectField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * [AffectMoodBridge] 全边界独立反推单测（在线情绪标签卸载卷一 T1-1：E3 / E4 / E5 / E10 / E12）。
 */
class AffectMoodBridgeTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val t0: Long = 1_760_000_000_000L
    private val hourMs: Long = 3_600_000L

    @Test
    fun `E3_全新角色无场信号时全部映射安全回退`() {
        val fresh = AffectField(valence = -50, arousal = 80, updatedAt = 0L)
        assertFalse(AffectMoodBridge.hasSignal(fresh))
        assertFalse(AffectMoodBridge.isLowMood(fresh, t0, zone))
        assertNull(AffectMoodBridge.moodTone(fresh, t0, zone, growthEnabled = true))
        assertNull(AffectMoodBridge.summaryLabel(fresh, t0, zone))
        assertNull(AffectMoodBridge.moodTrendFallback(fresh, t0, zone))
        assertNull(AffectMoodBridge.meetingEndMood(fresh, t0, zone))
    }

    @Test
    fun `E10_成长系统总开关关闭时琉璃色族恒返回 null`() {
        val field = AffectField(valence = -45, arousal = 70, updatedAt = t0)
        assertTrue(AffectMoodBridge.hasSignal(field))
        assertNull(AffectMoodBridge.moodTone(field, t0, zone, growthEnabled = false))
    }

    @Test
    fun `E5_低落业务阈值与琉璃五色族全部闭区间临界点`() {
        // 业务低落阈值 -20 vs -19
        assertTrue(AffectMoodBridge.isLowMood(AffectField(valence = -20, updatedAt = t0), t0, zone))
        assertFalse(AffectMoodBridge.isLowMood(AffectField(valence = -19, updatedAt = t0), t0, zone))

        // 负效价高/低唤醒：-12 & 55 -> ANGER, -12 & 54 -> SAD
        assertEquals(
            AffectMoodTone.ANGER,
            AffectMoodBridge.moodTone(AffectField(valence = -12, arousal = 55, updatedAt = t0), t0, zone, true),
        )
        assertEquals(
            AffectMoodTone.SAD,
            AffectMoodBridge.moodTone(AffectField(valence = -12, arousal = 54, updatedAt = t0), t0, zone, true),
        )

        // 中性区间 -11..11 -> CALM（无论唤醒多高）
        assertEquals(
            AffectMoodTone.CALM,
            AffectMoodBridge.moodTone(AffectField(valence = -11, arousal = 90, updatedAt = t0), t0, zone, true),
        )
        assertEquals(
            AffectMoodTone.CALM,
            AffectMoodBridge.moodTone(AffectField(valence = 0, arousal = 30, updatedAt = t0), t0, zone, true),
        )
        assertEquals(
            AffectMoodTone.CALM,
            AffectMoodBridge.moodTone(AffectField(valence = 11, arousal = 90, updatedAt = t0), t0, zone, true),
        )

        // 正效价高/低唤醒：+12 & 45 -> JOY, +12 & 44 -> SHY
        assertEquals(
            AffectMoodTone.JOY,
            AffectMoodBridge.moodTone(AffectField(valence = 12, arousal = 45, updatedAt = t0), t0, zone, true),
        )
        assertEquals(
            AffectMoodTone.SHY,
            AffectMoodBridge.moodTone(AffectField(valence = 12, arousal = 44, updatedAt = t0), t0, zone, true),
        )
    }

    @Test
    fun `E4_负面事件落场 -24 在 24h 半衰期松弛至 -12 后退出业务低落但琉璃仍柔显 SAD`() {
        val field = AffectField(valence = -24, arousal = 30, updatedAt = t0)

        // 落场当下：低落且 SAD
        assertTrue(AffectMoodBridge.isLowMood(field, t0, zone))
        assertEquals(AffectMoodTone.SAD, AffectMoodBridge.moodTone(field, t0, zone, true))

        // 24h 后（效价半衰期 = 24h => -24 * 0.5 = -12）：退出 <= -20 业务低落，但仍 <= -12 保持 SAD
        val t24h = t0 + 24 * hourMs
        assertEquals(-12, AffectMoodBridge.read(field, t24h, zone).valence)
        assertFalse(AffectMoodBridge.isLowMood(field, t24h, zone))
        assertEquals(AffectMoodTone.SAD, AffectMoodBridge.moodTone(field, t24h, zone, true))

        // 36h 后（-24 * 0.5^1.5 ≈ -8.49 => -8）：继续松弛回 CALM
        val t36h = t0 + 36 * hourMs
        assertEquals(AffectMoodTone.CALM, AffectMoodBridge.moodTone(field, t36h, zone, true))
    }

    @Test
    fun `E12_时钟回拨 now 小于 updatedAt 时不崩溃且按原值读`() {
        val field = AffectField(valence = -25, arousal = 60, updatedAt = t0)
        val earlier = t0 - 2 * hourMs
        assertEquals(-25, AffectMoodBridge.read(field, earlier, zone).valence)
        assertTrue(AffectMoodBridge.isLowMood(field, earlier, zone))
        assertEquals(AffectMoodTone.ANGER, AffectMoodBridge.moodTone(field, earlier, zone, true))
        assertEquals("心情低落", AffectMoodBridge.summaryLabel(field, earlier, zone))
    }

    @Test
    fun `snapshotEntry_四档边界与锁定前缀文案`() {
        val red = AffectMoodBridge.snapshotEntry(AffectField(valence = -20, updatedAt = t0), t0)
        assertEquals("affect:$t0", red.id)
        assertEquals(t0, red.timestamp)
        assertEquals("😔", red.emoji)
        assertEquals("red", red.colorName)
        assertEquals("情绪低落", red.text)

        val yellowHi = AffectMoodBridge.snapshotEntry(AffectField(valence = -19, updatedAt = t0), t0)
        val yellowLo = AffectMoodBridge.snapshotEntry(AffectField(valence = -12, updatedAt = t0), t0)
        assertEquals("yellow", yellowHi.colorName)
        assertEquals("😕", yellowHi.emoji)
        assertEquals("有点闷", yellowHi.text)
        assertEquals("yellow", yellowLo.colorName)

        val calmNeg = AffectMoodBridge.snapshotEntry(AffectField(valence = -11, updatedAt = t0), t0)
        val calmPos = AffectMoodBridge.snapshotEntry(AffectField(valence = 11, updatedAt = t0), t0)
        assertEquals("green", calmNeg.colorName)
        assertEquals("😌", calmNeg.emoji)
        assertEquals("平静", calmNeg.text)
        assertEquals("平静", calmPos.text)

        val happy = AffectMoodBridge.snapshotEntry(AffectField(valence = 12, updatedAt = t0), t0)
        assertEquals("green", happy.colorName)
        assertEquals("😊", happy.emoji)
        assertEquals("心情不错", happy.text)
    }

    @Test
    fun `外围短语_summaryLabel_moodTrendFallback_meetingEndMood_全边界锁定`() {
        fun f(v: Int) = AffectField(valence = v, updatedAt = t0)

        // summaryLabel
        assertEquals("情绪很低落", AffectMoodBridge.summaryLabel(f(-40), t0, zone))
        assertEquals("心情低落", AffectMoodBridge.summaryLabel(f(-39), t0, zone))
        assertEquals("心情低落", AffectMoodBridge.summaryLabel(f(-20), t0, zone))
        assertEquals("有点低落", AffectMoodBridge.summaryLabel(f(-19), t0, zone))
        assertEquals("有点低落", AffectMoodBridge.summaryLabel(f(-12), t0, zone))
        assertEquals("平静", AffectMoodBridge.summaryLabel(f(-11), t0, zone))
        assertEquals("平静", AffectMoodBridge.summaryLabel(f(11), t0, zone))
        assertEquals("心情不错", AffectMoodBridge.summaryLabel(f(12), t0, zone))
        assertEquals("心情不错", AffectMoodBridge.summaryLabel(f(39), t0, zone))
        assertEquals("非常开心", AffectMoodBridge.summaryLabel(f(40), t0, zone))

        // moodTrendFallback
        assertEquals("最近心情走向：持续低落", AffectMoodBridge.moodTrendFallback(f(-20), t0, zone))
        assertEquals("最近心情走向：有些起伏", AffectMoodBridge.moodTrendFallback(f(-19), t0, zone))
        assertEquals("最近心情走向：有些起伏", AffectMoodBridge.moodTrendFallback(f(-12), t0, zone))
        assertNull(AffectMoodBridge.moodTrendFallback(f(-11), t0, zone))
        assertNull(AffectMoodBridge.moodTrendFallback(f(19), t0, zone))
        assertEquals("最近心情走向：不错", AffectMoodBridge.moodTrendFallback(f(20), t0, zone))

        // meetingEndMood
        assertEquals("😔" to "有些沉重", AffectMoodBridge.meetingEndMood(f(-20), t0, zone))
        assertEquals("😕" to "有点低落", AffectMoodBridge.meetingEndMood(f(-19), t0, zone))
        assertEquals("😕" to "有点低落", AffectMoodBridge.meetingEndMood(f(-12), t0, zone))
        assertNull(AffectMoodBridge.meetingEndMood(f(-11), t0, zone))
        assertNull(AffectMoodBridge.meetingEndMood(f(19), t0, zone))
        assertEquals("😊" to "开心", AffectMoodBridge.meetingEndMood(f(20), t0, zone))
    }
}
