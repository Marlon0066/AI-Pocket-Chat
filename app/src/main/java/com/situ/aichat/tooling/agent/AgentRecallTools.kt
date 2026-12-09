package com.situ.aichat.tooling.agent

import com.situ.aichat.data.remote.llm.FunctionDefinitionDto
import com.situ.aichat.data.remote.llm.FunctionParametersDto
import com.situ.aichat.data.remote.llm.ParameterPropertyDto
import com.situ.aichat.data.remote.llm.ToolDefinitionDto
import com.situ.aichat.tooling.ChatTool
import com.situ.aichat.tooling.ChatToolContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class AgentSearchScope(val raw: String) {
    ALL("all"), CHAT("chat"), MEETING("meeting"), MOMENTS("moments"), OUR_DAYS("our_days");
    companion object {
        fun fromRaw(raw: String?): AgentSearchScope =
            entries.firstOrNull { it.raw.equals(raw?.trim(), ignoreCase = true) } ?: ALL
    }
}

internal data class SearchPastChatArgs(
    val query: String,
    val scope: AgentSearchScope,
    val dateFrom: String?,
    val dateTo: String?,
    val limit: Int,
)

internal data class ViewImageArgs(
    val imageId: String?,
    val query: String?,
    val question: String,
)

internal enum class AgentLifeTopic(val raw: String) {
    SCHEDULE("schedule"),
    MOMENTS("moments"),
    PET("pet"),
    GIFTS("gifts"),
    ECONOMY("economy"),
    MEETING_DIARY("meeting_diary");

    companion object {
        fun fromRaw(raw: String?): AgentLifeTopic? =
            entries.firstOrNull { it.raw.equals(raw?.trim(), ignoreCase = true) }
    }
}

internal data class GetLifeContextArgs(
    val topic: AgentLifeTopic,
    val query: String? = null,
    val limit: Int = AgentRecallTools.DEFAULT_LIFE_ITEMS,
)

internal data class AgentRecallCapabilities(
    val canUseSearchPastChat: Boolean,
    val canUseViewImage: Boolean,
    val canUseLifeContext: Boolean = canUseSearchPastChat,
)

/**
 * 卷三 Agent 只读查阅启用门控单源纯函数（图纸 §3.1）。
 * - `canUseSearchPastChat` / `canUseLifeContext`：总开关开 && 模型支持完整工具 && 非语音通话（在线与线下见面均允许）。
 * - `canUseViewImage`：`canUseSearchPastChat` && 非线下见面 && 存在视觉模型。
 */
internal object AgentRecallGate {
    fun resolve(
        agentHistoryRecallEnabled: Boolean,
        effectiveToolCallingEnabled: Boolean,
        isVoiceCall: Boolean,
        isOfflineMode: Boolean,
        hasVisionModel: Boolean,
    ): AgentRecallCapabilities {
        val canSearch = agentHistoryRecallEnabled && effectiveToolCallingEnabled && !isVoiceCall
        return AgentRecallCapabilities(canSearch, canSearch && !isOfflineMode && hasVisionModel, canSearch)
    }
}

/** 卷三只读工具名常量、schema 定义与严格参数解析（零导入 `ui.*`）。 */
internal object AgentRecallTools {

    const val TOOL_SEARCH_PAST_CHAT = "search_past_chat"
    const val TOOL_VIEW_IMAGE = "view_image"
    const val TOOL_GET_LIFE_CONTEXT = "get_life_context"
    const val DEFAULT_RESULTS = 3
    const val MAX_RESULTS_CAP = 5
    const val DEFAULT_LIFE_ITEMS = 5
    const val MAX_LIFE_ITEMS_CAP = 10

    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    fun isReadOnlyAgentTool(name: String): Boolean =
        name == TOOL_SEARCH_PAST_CHAT || name == TOOL_VIEW_IMAGE || name == TOOL_GET_LIFE_CONTEXT

    val searchPastChatDefinition: ToolDefinitionDto = ToolDefinitionDto(
        type = "function",
        function = FunctionDefinitionDto(
            name = TOOL_SEARCH_PAST_CHAT,
            description = "Search this character's past chat history, offline meeting memories, moments, and 'our days' notes by keyword, topic, or date range. Use when the user mentions past conversations, dates, promises, or details not visible in recent messages.",
            parameters = FunctionParametersDto(
                type = "object",
                properties = linkedMapOf(
                    "query" to ParameterPropertyDto("string", "Keywords or topic to search for (e.g., 咖啡店, 上次吵架, 蓝色围巾)"),
                    "scope" to ParameterPropertyDto("string", "Where to search; defaults to all", listOf("all", "chat", "meeting", "moments", "our_days")),
                    "date_from" to ParameterPropertyDto("string", "Optional inclusive start date in YYYY-MM-DD"),
                    "date_to" to ParameterPropertyDto("string", "Optional inclusive end date in YYYY-MM-DD"),
                    "limit" to ParameterPropertyDto("integer", "Max matches to return (1 to 5, default 3)"),
                ),
                required = listOf("query"),
            ),
        ),
    )

    val viewImageDefinition: ToolDefinitionDto = ToolDefinitionDto(
        type = "function",
        function = FunctionDefinitionDto(
            name = TOOL_VIEW_IMAGE,
            description = "Inspect an earlier shared photo in high detail to answer a specific visual question (such as reading text, checking colors, objects, or facial details). Provide image_id (like #img_a1b2c3) if visible in context, or a keyword query to locate the photo.",
            parameters = FunctionParametersDto(
                type = "object",
                properties = linkedMapOf(
                    "image_id" to ParameterPropertyDto("string", "Short image ID from chat history, e.g. #img_a1b2c3"),
                    "query" to ParameterPropertyDto("string", "Fallback description or topic to find the photo when image_id is unknown"),
                    "question" to ParameterPropertyDto("string", "Specific visual detail you want to check in the original photo"),
                ),
                required = listOf("question"),
            ),
        ),
    )

    val getLifeContextDefinition: ToolDefinitionDto = ToolDefinitionDto(
        type = "function",
        function = FunctionDefinitionDto(
            name = TOOL_GET_LIFE_CONTEXT,
            description = "Read this character's live personal life details on demand: today's & recent 3-day schedule ('schedule'), recent 7-day Moments posts & interactions ('moments'), full co-raised pet status/gear/habits/other pets ('pet'), full gift history ('gifts'), recent 7-day spending notes without raw balances ('economy'), or full past offline meeting diary entries ('meeting_diary'). Call only when the conversation naturally touches that topic.",
            parameters = FunctionParametersDto(
                type = "object",
                properties = linkedMapOf(
                    "topic" to ParameterPropertyDto("string", "Which life context domain to inspect", listOf("schedule", "moments", "pet", "gifts", "economy", "meeting_diary")),
                    "query" to ParameterPropertyDto("string", "Optional keyword to filter or narrow results (useful for meeting_diary, moments, or gifts)"),
                    "limit" to ParameterPropertyDto("integer", "Optional max items to return for list domains (1 to 10, default 5)"),
                ),
                required = listOf("topic"),
            ),
        ),
    )

    fun parseSearchPastChatArgs(argumentsJson: String): SearchPastChatArgs? {
        val raw = runCatching { lenientJson.decodeFromString(RawSearchArgs.serializer(), argumentsJson) }
            .getOrNull() ?: return null
        val query = raw.query.trim()
        val dateFrom = raw.dateFrom?.trim()?.ifEmpty { null }
        val dateTo = raw.dateTo?.trim()?.ifEmpty { null }
        if (query.isEmpty() && AgentQueryTokenizer.parseIsoDate(dateFrom) == null && AgentQueryTokenizer.parseIsoDate(dateTo) == null) return null
        return SearchPastChatArgs(
            query = query,
            scope = AgentSearchScope.fromRaw(raw.scope),
            dateFrom = dateFrom,
            dateTo = dateTo,
            limit = (raw.limit ?: DEFAULT_RESULTS).coerceIn(1, MAX_RESULTS_CAP),
        )
    }

    fun parseViewImageArgs(argumentsJson: String): ViewImageArgs? {
        val raw = runCatching { lenientJson.decodeFromString(RawViewImageArgs.serializer(), argumentsJson) }
            .getOrNull() ?: return null
        val question = raw.question.trim()
        val imageId = raw.imageId?.trim()?.ifEmpty { null }
        val query = raw.query?.trim()?.ifEmpty { null }
        if (question.isEmpty() || (imageId == null && query == null)) return null
        return ViewImageArgs(imageId = imageId, query = query, question = question)
    }

    fun parseGetLifeContextArgs(argumentsJson: String): GetLifeContextArgs? {
        val raw = runCatching { lenientJson.decodeFromString(RawLifeContextArgs.serializer(), argumentsJson) }
            .getOrNull() ?: return null
        val topic = AgentLifeTopic.fromRaw(raw.topic) ?: return null
        val query = raw.query?.trim()?.ifEmpty { null }
        val limit = (raw.limit ?: DEFAULT_LIFE_ITEMS).coerceIn(1, MAX_LIFE_ITEMS_CAP)
        return GetLifeContextArgs(topic = topic, query = query, limit = limit)
    }

    @Serializable
    private data class RawLifeContextArgs(
        val topic: String = "",
        val query: String? = null,
        val limit: Int? = null,
    )

    @Serializable
    private data class RawSearchArgs(
        val query: String = "",
        val scope: String? = null,
        @SerialName("date_from") val dateFrom: String? = null,
        @SerialName("date_to") val dateTo: String? = null,
        val limit: Int? = null,
    )

    @Serializable
    private data class RawViewImageArgs(
        @SerialName("image_id") val imageId: String? = null,
        val query: String? = null,
        val question: String = "",
    )
}

/** 轻量 Agent 只读查阅工具盒子，挂入 `chatToolRegistry` 末尾。 */
internal object AgentRecallChatTool : ChatTool {

    override fun toolDefinitions(ctx: ChatToolContext): List<ToolDefinitionDto> {
        if (!ctx.toolCallingEnabled || !ctx.agentHistoryRecallEnabled || ctx.voiceCall) return emptyList()
        return if (!ctx.offlineMeeting && ctx.agentCanViewImage) {
            listOf(
                AgentRecallTools.searchPastChatDefinition,
                AgentRecallTools.viewImageDefinition,
                AgentRecallTools.getLifeContextDefinition,
            )
        } else {
            listOf(
                AgentRecallTools.searchPastChatDefinition,
                AgentRecallTools.getLifeContextDefinition,
            )
        }
    }

    override fun stepFiveGuardPrompt(ctx: ChatToolContext): String? =
        if (!ctx.toolCallingEnabled || !ctx.agentHistoryRecallEnabled || ctx.voiceCall) null
        else AgentRecallPrompt.guardPrompt(includeViewImage = !ctx.offlineMeeting && ctx.agentCanViewImage)
}
