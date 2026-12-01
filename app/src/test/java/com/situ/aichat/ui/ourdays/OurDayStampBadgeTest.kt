package com.situ.aichat.ui.ourdays

import com.situ.aichat.util.StampArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * T1-1（卷二图纸 §7 / E6）：锁定 [ourDayStampArt] 四象限真值表。
 * 纪念日优先于线下见面日；普通日常不盖章。
 */
class OurDayStampBadgeTest {

    @Test
    fun emphasizedAndMeeting_prefersWaxHeart() {
        assertEquals(StampArt.WAX_HEART, ourDayStampArt(emphasized = true, hasMeeting = true))
    }

    @Test
    fun emphasizedOnly_returnsWaxHeart() {
        assertEquals(StampArt.WAX_HEART, ourDayStampArt(emphasized = true, hasMeeting = false))
    }

    @Test
    fun meetingOnly_returnsBotanicalGold() {
        assertEquals(StampArt.BOTANICAL_GOLD, ourDayStampArt(emphasized = false, hasMeeting = true))
    }

    @Test
    fun ordinaryDay_returnsNull() {
        assertNull(ourDayStampArt(emphasized = false, hasMeeting = false))
    }
}
