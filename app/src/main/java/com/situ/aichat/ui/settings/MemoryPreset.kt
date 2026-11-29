package com.situ.aichat.ui.settings

import com.situ.aichat.data.model.AppSettings

/**
 * 记忆三档预设模型（卷二 §3.2 锁定数值）。
 *
 * 每一档同步决定 7 项核心记忆参数；用户展开微调抽屉改动任一项后 [detectOrNull] 返回 null（自定义态）。
 */
enum class MemoryPreset(
    val shortTermLength: Int,
    val autoSummarizeInterval: Int,
    val summaryMaxLength: Int,
    val structuredInterval: Int,
    val meetingInjectCount: Int,
    val meetingMaxLength: Int,
    val vectorThreshold: Int,
) {
    LITE(
        shortTermLength = 20,
        autoSummarizeInterval = 12,
        summaryMaxLength = 3000,
        structuredInterval = 40,
        meetingInjectCount = 2,
        meetingMaxLength = 800,
        vectorThreshold = 68,
    ),
    BALANCED(
        shortTermLength = 30,
        autoSummarizeInterval = 10,
        summaryMaxLength = 5000,
        structuredInterval = 30,
        meetingInjectCount = 3,
        meetingMaxLength = 1500,
        vectorThreshold = 65,
    ),
    DEEP(
        shortTermLength = 45,
        autoSummarizeInterval = 15,
        summaryMaxLength = 8000,
        structuredInterval = 25,
        meetingInjectCount = 5,
        meetingMaxLength = 2500,
        vectorThreshold = 62,
    );

    companion object {
        /** 7 项全部精确命中某一档则返回该档，否则返回 null（自定义态）。 */
        fun detectOrNull(s: AppSettings): MemoryPreset? = entries.firstOrNull { p ->
            s.shortTermMemoryLength == p.shortTermLength &&
                s.autoSummarizeInterval == p.autoSummarizeInterval &&
                s.memorySummaryMaxLength == p.summaryMaxLength &&
                s.structuredMemoryInterval == p.structuredInterval &&
                s.meetingMemoryInjectCount == p.meetingInjectCount &&
                s.meetingMemoryMaxLength == p.meetingMaxLength &&
                s.vectorSearchThreshold == p.vectorThreshold
        }
    }
}
