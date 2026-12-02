package com.situ.aichat.ui.chat

import com.situ.aichat.ui.navigation.BackCardSpec
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T1-4：聊天进页非视觉杂务落定延迟单源纯函数锁定（图纸 2026-12-02 §3.4 / §5 E11 / §7）。
 */
class ChatEntryTimingTest {

    @Test
    fun settleDelayConstantMatchesBackCardPushDuration() {
        assertEquals(300L, CHAT_ENTRY_SETTLE_DELAY_MS)
        assertEquals(BackCardSpec.PUSH_MS.toLong(), CHAT_ENTRY_SETTLE_DELAY_MS)
    }

    @Test
    fun chatEntrySettleDelayMs_respectsReduceMotion() {
        assertEquals(300L, chatEntrySettleDelayMs(reduceMotion = false))
        assertEquals(0L, chatEntrySettleDelayMs(reduceMotion = true))
    }
}
