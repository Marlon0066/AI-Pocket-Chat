package com.situ.aichat.ui.chat

import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.CompletedToolCall
import com.situ.aichat.data.remote.llm.RequestToolCallDto
import com.situ.aichat.data.remote.llm.RequestToolCallFunctionDto
import kotlinx.serialization.json.JsonElement

/**
 * 工具回喂请求的消息装配（纯函数）：原消息 + 一条 assistant(tool_calls) + 每个 call 一条 role=tool 结果。
 * - `assistantMsg.content` 固定为 `""`（兼容严格网关，与双探针一致）；
 * - 原样透传 `reasoningContent`、`reasoningDetails`（OpenRouter）及每条调用的 `extraContent`（Gemini）；
 * - 仅对 `call.name == "calendar_action"` 解析日历动作，自然跳过约定/未来约定/线下与未知工具。
 */
internal fun buildToolCallFollowUpMessages(
    originalMessages: List<ChatMessageDto>,
    completedCalls: List<CompletedToolCall>,
    calendarNeedsConfirmation: Boolean,
    reasoningContent: String?,
    reasoningDetails: JsonElement? = null,
    allowEndMeeting: Boolean = true,
): List<ChatMessageDto> {
    val assistantMsg = ChatMessageDto(
        role = "assistant",
        content = "",
        reasoningContent = reasoningContent,
        toolCalls = completedCalls.map {
            RequestToolCallDto(
                id = it.id,
                type = "function",
                function = RequestToolCallFunctionDto(it.name, it.arguments),
                extraContent = it.extraContent,
            )
        },
        reasoningDetails = reasoningDetails,
    )

    val followUp = ArrayList<ChatMessageDto>(originalMessages.size + completedCalls.size + 1)
    followUp.addAll(originalMessages)
    followUp.add(assistantMsg)
    for (call in completedCalls) {
        val calendarAction = if (call.name == "calendar_action") {
            runCatching { CalendarAction.fromToolCallArguments(call.arguments) }.getOrNull()
        } else {
            null
        }
        val resultText = truncateToolResultText(
            toolFollowUpResultText(calendarAction, call.name, calendarNeedsConfirmation, allowEndMeeting),
        )
        followUp.add(ChatMessageDto(role = "tool", content = resultText, toolCallId = call.id))
    }
    return followUp
}
