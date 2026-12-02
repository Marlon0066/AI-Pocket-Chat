package com.situ.aichat.ui.chat

import com.situ.aichat.ui.navigation.BackCardSpec

/** 聊天进页非视觉杂务的落定延迟（锁定 = 横滑推入时长 300ms）。 */
internal const val CHAT_ENTRY_SETTLE_DELAY_MS: Long = BackCardSpec.PUSH_MS.toLong()

/** 纯函数（锁定·T1）：常规态等进页推入落定再执行写库/预检，减弱动效（无推入动画）立即执行。 */
internal fun chatEntrySettleDelayMs(reduceMotion: Boolean): Long =
    if (reduceMotion) 0L else CHAT_ENTRY_SETTLE_DELAY_MS
