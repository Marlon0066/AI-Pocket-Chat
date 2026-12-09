package com.situ.aichat.prompt

import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterDailyScheduleEntity
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.CustomStickerEntity
import com.situ.aichat.data.local.entity.MilestoneEntity
import com.situ.aichat.data.local.entity.ScheduleEventEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.CharacterEconomicChatState
import com.situ.aichat.data.model.MomentChatContext
import com.situ.aichat.data.model.StructuredMemory
import com.situ.aichat.pet.OtherPetInfo
import com.situ.aichat.prompt.ourdays.buildOurDaysContent
import com.situ.aichat.prompt.saver.CacheSaverLayout
import com.situ.aichat.tts.provider.MiniMaxVoiceTagsCapability
import java.time.Instant
import java.time.ZoneId

/**
 * 系统提示词装配（自 [PromptBuilder] 抽出 · 文件瘦身）：按 scene 过滤启用模块、按 sortOrder 排序、
 * 分前置/后置区逐模块取内容（经 [PromptBuilder] 的 buildModuleContent）拼成系统提示 + 后置条目列表；
 * 全模块禁用时给最小兜底；MiniMax 语气标签教学（前门 6 条件全满足才注入）追在 suffix 末尾。
 *
 * 后置区返回 [SuffixModuleEntry]（内容 + 模块引用），**发射顺序与上下文日志分段由 [PromptBuilder.buildMessages]
 * 在发射点决定**（布局审计第一招 2026-07-11：非线下时 timeAwareness/currentMoment 被钉到物理最末位）。
 *
 * 由 [PromptBuilder.buildMessages] 装配第 1 步调用（同包顶层函数·无需限定）；回调 [PromptBuilder] 的
 * promptMacros / buildModuleContent / buildMiniMaxVoiceTagsHint 及嵌套类型
 * BuildContext / AssistantDeliveryMode / ConversationTimeSnapshot 经 `PromptBuilder.` 限定。
 */

/** 前缀内的动态模块集合（热聊缓存冻结图纸 §3.3）：开启智能缓存优化且非线下时，前移的静态规则卡与反元守卫插到其之前（SCHEDULE_AWARENESS 已迁入 P4）。 */
private val DYNAMIC_PREFIX_MODULE_TYPES = setOf(
    SystemModuleType.CALENDAR_AWARENESS,
    SystemModuleType.MOMENTS_CONTEXT,
    SystemModuleType.PET_STATUS,
    SystemModuleType.GIFT_HISTORY,
    SystemModuleType.CHARACTER_ECONOMIC_STATE,
)

/**
 * 后置区条目：模块产出的内容 + 模块引用（[module] null = 非模块的追加教学，如 MiniMax 语气标签）。
 * 分段统计在发射点按需现算（见 [PromptBuilder.buildMessages]），避免无日志时白算 token 估算。
 */
data class SuffixModuleEntry(
    val content: String,
    val module: PromptModule?,
    val segmentName: String? = null,
) {
    val systemModuleType: SystemModuleType? get() = module?.systemModuleType
}

/** 系统提示词装配结果（四期·图纸二）：[savedBlock] = 省钱模式挪走的内容（关着 / 无可挪 = ""）。 */
data class SystemPromptAssembly(
    val systemPrompt: String,
    val suffixEntries: List<SuffixModuleEntry>,
    val savedBlock: String,
)

fun buildSystemPromptWithSuffixes(
    character: CharacterEntity,
    milestones: List<MilestoneEntity> = emptyList(),
    todaySchedule: CharacterDailyScheduleEntity? = null,
    todayScheduleEvents: List<ScheduleEventEntity> = emptyList(),
    /** 时间感知三期：透传进 [PromptBuilder.BuildContext.recentDaysScheduleEvents]（渲染在消费侧日程模块）。 */
    recentDaysScheduleEvents: List<ScheduleEventEntity> = emptyList(),
    calendarUpcomingEvents: String? = null,
    momentChatContext: MomentChatContext? = null,
    economicState: CharacterEconomicChatState? = null,
    giftHistory: String? = null,
    userProfile: UserProfileEntity?,
    appSettings: AppSettings,
    structuredMemory: StructuredMemory,
    retrievedMemorySnippets: List<String>,
    /** 线下见面【总结】注入文本（梦剧场 B 部·§3.6·透传进 [PromptBuilder.BuildContext] → {{见面记忆}} 宏，
     *  消费端经相框包装 [buildOfflineMeetingMemoryContent]·2026-07-11 前置改造）。默认 "" = 不注入。 */
    offlineMeetingMemoryText: String = "",
    /** W5 世界联动上下文（null=不注入·照 retrievedMemorySnippets 透传路径进 [PromptBuilder.BuildContext]）。 */
    worldContext: String? = null,
    /** 活人感一期 P2 该角色 open 惦记的事（空=不注入·透传进 [PromptBuilder.BuildContext]，注入选择/格式化在消费侧）。 */
    openLoops: List<com.situ.aichat.data.local.entity.OpenLoopEntity> = emptyList(),
    /** 记忆改造一期·部件① 该角色注入候选约定（空=不注入·透传进 [PromptBuilder.BuildContext]，选择/渲染在消费侧）。 */
    promises: List<com.situ.aichat.data.local.entity.PromiseEntity> = emptyList(),
    /** 「我们的日子」卷二（图纸 §3.3）：三者原样透传进 [PromptBuilder.BuildContext]（筛选 / 渲染在消费侧 `buildOurDaysContent`）。 */
    ourDays: List<com.situ.aichat.data.local.entity.OurDayEntity> = emptyList(),
    ourDaysTurnText: String = "",
    windowEarliestMillis: Long? = null,
    assistantDeliveryMode: PromptBuilder.AssistantDeliveryMode,
    /** 真在语音通话里（透传进 [PromptBuilder.BuildContext.voiceCall]；默认 false = 旧行为）。 */
    voiceCall: Boolean = false,
    toolCallingEnabled: Boolean,
    miniMaxVoiceTagsCapability: MiniMaxVoiceTagsCapability? = null,
    customStickers: List<CustomStickerEntity> = emptyList(),
    disabledStickers: Set<String> = emptySet(),
    pet: CharacterPetEntity? = null,
    otherPets: List<OtherPetInfo> = emptyList(),
    petRecentPurchaseNames: List<String> = emptyList(),
    timeSnapshot: PromptBuilder.ConversationTimeSnapshot,
    scene: PromptScene,
    /** 延迟生成路标记（进程恢复补生成=true）：时间锚间隔行退回中性措辞。 */
    delayedGeneration: Boolean = false,
    extraMacros: Map<String, String>,
    now: Instant,
    strings: PromptStrings,
    /** 批 D 上下文日志：非 null 时把各非空**前置**模块作为分段收进（后置分段改由调用方在发射点收集=物理序）。 */
    segmentSink: MutableList<ContextSegment>? = null,
    /** WB4 世界书「·前 / ·后」锚点文本（关闭智能缓存优化时用全量；空 = 无注入）。 */
    worldInfoBefore: String = "",
    worldInfoAfter: String = "",
    /** 卷二 §3.3 智能缓存优化拆分：常驻条目留前缀永久吃缓存，触发型条目进 P4 动态块。 */
    worldInfoConstantBefore: String = "",
    worldInfoConstantAfter: String = "",
    worldInfoDynamicBefore: String = "",
    worldInfoDynamicAfter: String = "",
    /** 卷三 D2：透传进 [PromptBuilder.BuildContext.recentCharacterLines]（空 = 无自述·旧行为）。 */
    recentCharacterLines: List<String> = emptyList(),
    /** 四期·图纸一 §3.5：透传进 [PromptBuilder.BuildContext.timeSense]（null = 现在卡不接新行·旧行为）。 */
    timeSense: com.situ.aichat.prompt.timesense.ChatTimeSense? = null,
    thinBaseMode: Boolean = false,
): SystemPromptAssembly {
    val modules = PromptModuleService.effectiveModules(
        characterUuid = character.uuid,
        globalJson = appSettings.promptModulesJSON,
        characterJson = appSettings.characterPromptModulesJSON,
    )
    // 方案 V2：按 scene 过滤（enabledScenes==null → 全场景）；在线情绪标签已退役，MOOD_EXPRESSION 运行时永不装配
    val enabledModules = modules
        .filter { it.isEnabled }
        .filterNot { it.systemModuleType == SystemModuleType.MOOD_EXPRESSION }
        .filter { (it.enabledScenes ?: PromptScene.entries.toSet()).contains(scene) }
        .sortedBy { it.sortOrder }

    val prefixModules = enabledModules.filter { it.position == PromptModulePosition.PREFIX }
    val suffixModules = enabledModules.filter { it.position == PromptModulePosition.SUFFIX }

    // 智能缓存优化（卷二 §3.3 + 卷一 §3.2）：P4 统一收口每轮易变前置内容（触发型/易变常驻世界书 / 约定 / 召回旧聊 / 世界近况 / 惦记 / 我们的日子 / 日程），
    // 稳定常驻世界书留前缀；非线下时自动前移 4 个静态规则模块 + 完整反元守卫进前缀吃缓存（MiniMax 语气教学恒留后置）。关开关 = 逐字节旧布局。
    val saver = appSettings.cacheSaverEnabled
    val hoistRules = saver && scene != PromptScene.OFFLINE_MEETING
    val memoryInPrefix = prefixModules.any { it.systemModuleType == SystemModuleType.CHARACTER_MEMORY }
    val movesPromises = saver && memoryInPrefix && promises.isNotEmpty()
    val movesMemory = saver && memoryInPrefix && retrievedMemorySnippets.isNotEmpty()
    val movesWorldContext = saver && memoryInPrefix && !worldContext.isNullOrBlank()
    val movesOpenLoops = saver && memoryInPrefix && openLoops.isNotEmpty()
    val movesOurDays = saver && ourDays.isNotEmpty() && prefixModules.any { it.systemModuleType == SystemModuleType.OUR_DAYS }
    val movesSchedule = saver && !thinBaseMode && prefixModules.any { it.systemModuleType == SystemModuleType.SCHEDULE_AWARENESS }

    val prefixWiBefore = if (saver) worldInfoConstantBefore else worldInfoBefore
    val prefixWiAfter = if (saver) worldInfoConstantAfter else worldInfoAfter
    val movedWiBefore = if (!saver) "" else if (worldInfoConstantBefore.isEmpty() && worldInfoDynamicBefore.isEmpty()) worldInfoBefore else worldInfoDynamicBefore
    val movedWiAfter = if (!saver) "" else if (worldInfoConstantAfter.isEmpty() && worldInfoDynamicAfter.isEmpty()) worldInfoAfter else worldInfoDynamicAfter

    val macros = PromptBuilder.promptMacros(character, userProfile, strings)
    val ctx = PromptBuilder.BuildContext(
        character = character,
        milestones = milestones,
        todaySchedule = todaySchedule,
        todayScheduleEvents = todayScheduleEvents,
        recentDaysScheduleEvents = recentDaysScheduleEvents,
        calendarUpcomingEvents = calendarUpcomingEvents,
        userProfile = userProfile,
        appSettings = appSettings,
        structuredMemory = structuredMemory,
        retrievedMemorySnippets = if (movesMemory) emptyList() else retrievedMemorySnippets,
        offlineMeetingMemoryText = offlineMeetingMemoryText,
        worldContext = if (movesWorldContext) null else worldContext,
        openLoops = if (movesOpenLoops) emptyList() else openLoops,
        promises = promises,
        suppressPromisesInMemory = movesPromises,
        ourDays = if (movesOurDays) emptyList() else ourDays,
        ourDaysTurnText = ourDaysTurnText,
        windowEarliestMillis = windowEarliestMillis,
        assistantDeliveryMode = assistantDeliveryMode,
        voiceCall = voiceCall,
        toolCallingEnabled = toolCallingEnabled,
        miniMaxVoiceTagsCapability = miniMaxVoiceTagsCapability,
        momentChatContext = momentChatContext,
        economicState = economicState,
        giftHistory = giftHistory,
        customStickers = customStickers,
        disabledStickers = disabledStickers,
        pet = pet,
        otherPets = otherPets,
        petRecentPurchaseNames = petRecentPurchaseNames,
        macros = macros,
        resolvedUserName = macros["{{user}}"] ?: strings.s(R.string.pb_user_fallback),
        resolvedCharacterName = macros["{{char}}"] ?: character.name,
        timeSnapshot = timeSnapshot,
        scene = scene,
        delayedGeneration = delayedGeneration,
        extraMacros = extraMacros,
        now = now,
        strings = strings,
        recentCharacterLines = recentCharacterLines,
        timeSense = timeSense,
        thinBaseMode = thinBaseMode,
    )

    val prefixParts = mutableListOf<String>()
    val moved = mutableListOf<String>()
    var worldInfoAnchored = false
    var firstDynamicPrefixPartIndex = -1
    var firstDynamicSegmentIndex = -1
    for (module in prefixModules) {
        val content = PromptBuilder.buildModuleContent(module, ctx)
        if (movesSchedule && module.systemModuleType == SystemModuleType.SCHEDULE_AWARENESS) {
            if (content.isNotEmpty()) moved += content
        } else if (content.isNotEmpty()) {
            val isIdentityAnchor = !worldInfoAnchored &&
                module.systemModuleType == SystemModuleType.CHARACTER_IDENTITY
            if (isIdentityAnchor) {
                if (prefixWiBefore.isNotBlank()) {
                    prefixParts.add(prefixWiBefore)
                    segmentSink?.add(PromptBuilder.worldInfoSegment("世界书（角色前）", prefixWiBefore, ContextSegment.POSITION_PREFIX))
                }
                if (movedWiBefore.isNotBlank()) moved.add(movedWiBefore)
            }
            if (firstDynamicPrefixPartIndex < 0 && module.systemModuleType in DYNAMIC_PREFIX_MODULE_TYPES) {
                firstDynamicPrefixPartIndex = prefixParts.size
                firstDynamicSegmentIndex = segmentSink?.size ?: -1
            }
            prefixParts.add(content)
            segmentSink?.add(PromptBuilder.moduleSegment(module, content, ContextSegment.POSITION_PREFIX))
            if (isIdentityAnchor) {
                if (prefixWiAfter.isNotBlank()) {
                    prefixParts.add(prefixWiAfter)
                    segmentSink?.add(PromptBuilder.worldInfoSegment("世界书（角色后）", prefixWiAfter, ContextSegment.POSITION_PREFIX))
                }
                if (movedWiAfter.isNotBlank()) moved.add(movedWiAfter)
                worldInfoAnchored = true
            }
        }
        // 模块内容可能因只剩动态层而为空（上面跳过），挪位段仍按原出现序照样加入。
        if (module.systemModuleType == SystemModuleType.CHARACTER_MEMORY) {
            if (movesPromises) {
                val promiseBlock = buildPromiseInjectionBlock(ctx)
                if (promiseBlock.isNotEmpty()) moved += promiseBlock
            }
            if (movesMemory) {
                val today = ctx.now.atZone(ZoneId.systemDefault()).toLocalDate()
                moved += memorySnippetSection(
                    retrievedMemorySnippets.map { CacheSaverLayout.narrate(it, ctx.resolvedCharacterName, today) },
                    strings,
                ).joinToString("\n")
            }
            if (movesWorldContext) moved += worldContext
            if (movesOpenLoops) {
                val loopBlock = buildOpenLoopInjectionBlock(ctx.copy(openLoops = openLoops))
                if (loopBlock.isNotEmpty()) moved += loopBlock
            }
        }
        if (movesOurDays && module.systemModuleType == SystemModuleType.OUR_DAYS) {
            val ourDaysBlock = buildOurDaysContent(ctx.copy(ourDays = ourDays))
            if (ourDaysBlock.isNotEmpty()) moved += ourDaysBlock
        }
    }
    if (!worldInfoAnchored) {
        if (prefixWiBefore.isNotBlank()) {
            prefixParts.add(0, prefixWiBefore)
            segmentSink?.add(0, PromptBuilder.worldInfoSegment("世界书（角色前）", prefixWiBefore, ContextSegment.POSITION_PREFIX))
            if (firstDynamicPrefixPartIndex >= 0) firstDynamicPrefixPartIndex += 1
            if (firstDynamicSegmentIndex >= 0) firstDynamicSegmentIndex += 1
        }
        if (prefixWiAfter.isNotBlank()) {
            prefixParts.add(prefixWiAfter)
            segmentSink?.add(PromptBuilder.worldInfoSegment("世界书（角色后）", prefixWiAfter, ContextSegment.POSITION_PREFIX))
        }
        if (movedWiBefore.isNotBlank()) moved.add(0, movedWiBefore)
        if (movedWiAfter.isNotBlank()) moved.add(movedWiAfter)
    }

    // 安全兜底：所有模块都禁用 → 最小提示词（挪位块非空不算全禁用）。
    if (prefixParts.isEmpty() && moved.isEmpty() && suffixModules.isEmpty()) {
        val fallback = "You are “${character.name}”. Reply in this character’s identity and tone, in the current app language."
        return SystemPromptAssembly(fallback, emptyList(), "")
    }

    val suffixEntries = mutableListOf<SuffixModuleEntry>()
    val hoistedParts = mutableListOf<String>()
    val hoistedSegments = mutableListOf<ContextSegment>()
    for (module in suffixModules) {
        val content = PromptBuilder.buildModuleContent(module, ctx)
        if (content.isEmpty()) continue
        if (hoistRules && module.systemModuleType in PromptBuilder.CACHEABLE_RULE_MODULE_TYPES) {
            hoistedParts.add(content)
            if (segmentSink != null) hoistedSegments.add(PromptBuilder.moduleSegment(module, content, ContextSegment.POSITION_PREFIX))
        } else {
            suffixEntries.add(SuffixModuleEntry(content, module))
        }
    }
    if (ctx.miniMaxVoiceTagsCapability?.shouldInjectTagsHint == true) {
        val hint = PromptBuilder.buildMiniMaxVoiceTagsHint(ctx.strings)
        val insertAt = suffixEntries.indexOfLast {
            it.systemModuleType != SystemModuleType.TIME_AWARENESS &&
                it.systemModuleType != SystemModuleType.CURRENT_MOMENT
        } + 1
        suffixEntries.add(insertAt, SuffixModuleEntry(hint, module = null, segmentName = "语气标签教学"))
    }
    if (hoistRules) {
        val antiMeta = buildAntiMetaCognitiveGuard(character.name, userProfile?.nickname)
        hoistedParts.add(antiMeta)
        if (segmentSink != null) hoistedSegments.add(PromptBuilder.worldInfoSegment(ANTI_META_SEGMENT_NAME, antiMeta, ContextSegment.POSITION_PREFIX))
    }
    if (hoistedParts.isNotEmpty()) {
        if (firstDynamicPrefixPartIndex >= 0) {
            prefixParts.addAll(firstDynamicPrefixPartIndex, hoistedParts)
            if (segmentSink != null && firstDynamicSegmentIndex >= 0) {
                segmentSink.addAll(firstDynamicSegmentIndex, hoistedSegments)
            }
        } else {
            prefixParts.addAll(hoistedParts)
            segmentSink?.addAll(hoistedSegments)
        }
    }

    return SystemPromptAssembly(prefixParts.joinToString("\n\n"), suffixEntries, moved.joinToString("\n\n"))
}
