package com.situ.aichat.offline

import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.MessageKind

/**
 * 散场后 LLM 正式见面摘要尚未就绪前的过渡回忆半事实卡构造器（纯函数，零 DB/协程/时钟依赖）。
 * 基于惰性保留的 [inSceneRecap] 与本场最近 6 条剥 9 标签消息拼出尾部过渡卡，消除散场瞬间失忆与 `instant → llm` 双次前缀击穿。
 */
object PostMeetingBridgeMemory {

    const val BRIDGE_HEADER = "[刚结束的这次见面片段]"
    const val MAX_RECENT_MESSAGES = 6
    const val MAX_LINE_CHARS = 120
    const val MAX_TOTAL_CHARS = 900
    private const val MAX_RECAP_CHARS = 420

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val EXCLUDED_KINDS = setOf(
        MessageKind.OFFLINE_MARKER_START,
        MessageKind.OFFLINE_MARKER_END,
        MessageKind.OFFLINE_END_CARD,
        MessageKind.SYSTEM_HINT,
    )

    fun buildBridgeCard(
        inSceneRecap: String?,
        sessionMessages: List<MessageEntity>,
        userName: String,
        characterName: String,
    ): String? {
        val recapTrimmed = inSceneRecap?.trim().orEmpty().take(MAX_RECAP_CHARS)
        val userLabel = userName.trim().ifEmpty { "用户" }
        val charLabel = characterName.trim().ifEmpty { "角色" }

        val startPayload = sessionMessages
            .firstOrNull { MessageKind.fromRaw(it.messageKindRaw) == MessageKind.OFFLINE_MARKER_START }
            ?.let { OfflineMarkerStartPayload.parse(it.content) }
        val endPayload = sessionMessages
            .lastOrNull { MessageKind.fromRaw(it.messageKindRaw) == MessageKind.OFFLINE_MARKER_END }
            ?.let { OfflineMarkerEndPayload.parse(it.content) }

        val recentLines = sessionMessages
            .asSequence()
            .filter { MessageKind.fromRaw(it.messageKindRaw) !in EXCLUDED_KINDS }
            .mapNotNull { msg ->
                val cleaned = OfflineContentParser.stripAllTags(msg.content)
                    .replace(WHITESPACE_REGEX, " ")
                    .trim()
                if (cleaned.isEmpty()) return@mapNotNull null
                val clipped = if (cleaned.length > MAX_LINE_CHARS) cleaned.take(MAX_LINE_CHARS) + "…" else cleaned
                val speaker = if (msg.roleRaw == "user") userLabel else charLabel
                "- $speaker：$clipped"
            }
            .toList()
            .takeLast(MAX_RECENT_MESSAGES)

        if (recapTrimmed.isEmpty() && recentLines.isEmpty()) return null

        val metaDetail = formatMetaDetail(
            location = startPayload?.location?.trim().orEmpty(),
            activity = startPayload?.activity?.trim().orEmpty(),
            durationText = endPayload?.durationText?.trim().orEmpty(),
        )
        val sb = StringBuilder()
        sb.append(BRIDGE_HEADER)
        sb.append("\n你们刚刚结束了一次线下见面")
        sb.append(metaDetail)
        sb.append("（完整见面日记正在整理中，以下为刚发生的内容参考，聊到时自然延续，不要把方括号标题或格式原样复述进回复）：")
        if (recapTrimmed.isNotEmpty()) {
            sb.append("\n早段回顾：\n").append(recapTrimmed)
        }
        if (recentLines.isNotEmpty()) {
            sb.append("\n临别前最近的交流：\n").append(recentLines.joinToString("\n"))
        }

        val full = sb.toString()
        return if (full.length <= MAX_TOTAL_CHARS) full else full.take(MAX_TOTAL_CHARS - 1) + "…"
    }

    private fun formatMetaDetail(location: String, activity: String, durationText: String): String {
        val parts = ArrayList<String>(3)
        if (location.isNotEmpty()) parts.add("在$location")
        if (activity.isNotEmpty()) parts.add(activity)
        if (durationText.isNotEmpty()) parts.add(durationText)
        return if (parts.isEmpty()) "" else "（${parts.joinToString("·")}）"
    }
}
