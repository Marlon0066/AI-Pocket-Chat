package com.situ.aichat.ui.settings

import androidx.annotation.StringRes
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.local.entity.detectedToolSupportLevel
import com.situ.aichat.data.local.entity.effectiveAudioInputEnabled
import com.situ.aichat.data.local.entity.effectiveIsThinkingModel
import com.situ.aichat.data.local.entity.effectiveVisionEnabled
import com.situ.aichat.data.model.APIModelOption
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.model.KnownModelCapabilityTable
import com.situ.aichat.data.model.ToolSupportLevel
import com.situ.aichat.data.remote.LocalNetworkPolicy
import com.situ.aichat.data.remote.llm.ApiBalanceResult

/** 余额低于此值走警示红标（DeepSeek CNY 余额 / OpenRouter 剩余额度，锁定与既往口径一致）。 */
internal const val LOW_BALANCE_THRESHOLD: Double = 10.0

/** 能力徽章展示数据；[isVision] 标记视觉能力以便两脸使用信息色区分。 */
internal data class ApiCapabilityTag(
    @param:StringRes val labelRes: Int,
    val isVision: Boolean,
)

/** 解析已保存配置的能力标签列表，严格按既往顺序：思考 → 视觉 → 音频输入 → 工具(完整/基础)。 */
internal fun ApiConfigEntity.resolvedCapabilityTags(): List<ApiCapabilityTag> = buildList {
    if (effectiveIsThinkingModel()) add(ApiCapabilityTag(R.string.api_capability_thinking, isVision = false))
    if (effectiveVisionEnabled()) add(ApiCapabilityTag(R.string.api_capability_vision, isVision = true))
    if (effectiveAudioInputEnabled()) add(ApiCapabilityTag(R.string.api_capability_audio, isVision = false))
    when (detectedToolSupportLevel) {
        ToolSupportLevel.FULL -> add(ApiCapabilityTag(R.string.api_capability_tool_full, isVision = false))
        ToolSupportLevel.BASIC -> add(ApiCapabilityTag(R.string.api_capability_tool_basic, isVision = false))
        else -> Unit
    }
}

/**
 * 查询静态已知模型能力表：
 * - 未命中返回 `null`（不渲染内联芯片行）；
 * - 命中但无特殊能力返回 `emptyList()`（渲染「已知模型，无特殊能力」）；
 * - 命中且有能力返回对应标签列表（视觉项 `isVision = true`）。
 */
internal fun knownCapabilityTags(model: String): List<ApiCapabilityTag>? {
    val known = KnownModelCapabilityTable.lookup(model) ?: return null
    return buildList {
        if (known.isThinking) add(ApiCapabilityTag(R.string.api_capability_thinking, isVision = false))
        if (known.hasVision) add(ApiCapabilityTag(R.string.api_capability_vision, isVision = true))
        if (known.hasAudioInput) add(ApiCapabilityTag(R.string.api_capability_audio, isVision = false))
        if (known.hasToolCalling) add(ApiCapabilityTag(R.string.api_capability_tool, isVision = false))
    }
}

/** 新建 API 配置表单草稿（两脸共用）。 */
internal data class ApiConfigFormDraft(
    val provider: ApiProviderType = ApiProviderType.DEEPSEEK,
    val baseUrl: String = ApiProviderType.DEEPSEEK.defaultBaseUrl,
    val model: String = ApiProviderType.DEEPSEEK.defaultModelName,
    val apiKey: String = "",
)

/** Base URL 非空且不符合准入规则（公网必须 https://，局域网/本机允许 http://）时判定不安全。 */
internal fun ApiConfigFormDraft.isUrlInsecure(): Boolean =
    baseUrl.isNotBlank() && !LocalNetworkPolicy.isAllowedApiBaseUrl(baseUrl)

/** Base URL 是否为合法的私有局域网或本机明文 http:// 地址（供表单展示温和提示）。 */
internal fun ApiConfigFormDraft.isLocalPlainHttp(): Boolean =
    LocalNetworkPolicy.isLocalPlainHttpUrl(baseUrl)

/** 按序返回新建配置缺失的必填项标签。 */
internal fun ApiConfigFormDraft.missingFieldLabels(modelLabel: String): List<String> = buildList {
    if (baseUrl.isBlank()) add("Base URL")
    if (model.isBlank()) add(modelLabel)
    if (apiKey.isBlank()) add("API Key")
}

/** 新建配置四条件守卫：三项非空且 Base URL 通过准入校验（公网 HTTPS 或局域网/本机 HTTP）。 */
internal fun ApiConfigFormDraft.canSave(): Boolean =
    baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank() && LocalNetworkPolicy.isAllowedApiBaseUrl(baseUrl)

/** 仅 DeepSeek 与 OpenRouter 支持只读账户余额查询与刷新。 */
internal fun ApiProviderType.supportsBalance(): Boolean =
    this == ApiProviderType.DEEPSEEK || this == ApiProviderType.OPENROUTER

/** 只读余额低阈值判红：DeepSeek `< 10`，OpenRouter `limitRemaining < 10`，其余恒 `false`。 */
internal fun ApiBalanceResult.isLowBalance(): Boolean = when (this) {
    is ApiBalanceResult.DeepSeek -> totalBalance < LOW_BALANCE_THRESHOLD
    is ApiBalanceResult.OpenRouter -> limitRemaining != null && limitRemaining < LOW_BALANCE_THRESHOLD
    ApiBalanceResult.Unsupported, ApiBalanceResult.Failed -> false
}

/** 底部模型选择弹层目标（仅存枚举，不存实体快照，渲染时从实时流解析）。 */
internal sealed interface ApiModelPickerTarget {
    data class Group(val group: ApiFunctionGroup) : ApiModelPickerTarget
    data class Function(val function: ApiFunction) : ApiModelPickerTarget
}

/** 新建配置单弹层内的双页切换态，避免嵌套双 ModalBottomSheet。 */
internal enum class ApiAddSheetPage { Form, Catalog }

/**
 * 过滤在线模型目录供可滚 LazyColumn 展示（不截断总数）：
 * - 忽略大小写匹配 `id`、`name` 或 `subtitle`；
 * - 若 [selectedModelId] 非空且在结果集中精确命中（忽略大小写），将其置顶。
 */
internal fun filterApiModelCatalog(
    query: String,
    items: List<APIModelOption>,
    selectedModelId: String = "",
): List<APIModelOption> {
    val q = query.trim()
    val filtered = if (q.isEmpty()) {
        items
    } else {
        items.filter { opt ->
            opt.id.contains(q, ignoreCase = true) ||
                opt.name.contains(q, ignoreCase = true) ||
                (opt.subtitle?.contains(q, ignoreCase = true) == true)
        }
    }
    val selected = selectedModelId.trim()
    if (selected.isEmpty() || filtered.size <= 1) return filtered
    val matchIdx = filtered.indexOfFirst { it.id.equals(selected, ignoreCase = true) }
    if (matchIdx <= 0) return filtered
    return buildList(filtered.size) {
        add(filtered[matchIdx])
        filtered.forEachIndexed { idx, item -> if (idx != matchIdx) add(item) }
    }
}
