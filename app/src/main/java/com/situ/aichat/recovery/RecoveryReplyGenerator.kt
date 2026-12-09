package com.situ.aichat.recovery

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.situ.aichat.R
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.AppDatabase
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.content.ContentFilterService
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.StructuredMemory
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.diagnostics.LogTrace
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StickerRepository
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.gift.GiftHistoryPromptService
import com.situ.aichat.meeting.FutureMeetingTool
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.offline.outgoingOfflineSessionId
import com.situ.aichat.promise.PromiseChatTool
import com.situ.aichat.prompt.AssistantOutputGate
import com.situ.aichat.prompt.MessageKindInference
import com.situ.aichat.prompt.MessageSplitter
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.prompt.PromptScene
import com.situ.aichat.prompt.PromptStrings
import com.situ.aichat.prompt.ReplyParser
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.prompt.saver.HotSessionPolicy
import com.situ.aichat.prompt.saver.ModelContextWindowResolver
import com.situ.aichat.sticker.DisabledBuiltInStickerStore
import com.situ.aichat.sticker.StickerService
import com.situ.aichat.sticker.StickerTagParser
import com.situ.aichat.world.link.WorldChatContextProvider
import com.situ.aichat.worldbook.WorldBookPromptService
import com.situ.aichat.worldbook.toWorldInfoSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 未答恢复的**无头**回复生成器（10.2g）。iOS 用一个 `isViewVisible=false` 的 ChatViewModel 驱动恢复；安卓
 * ChatViewModel 是 @HiltViewModel 绑定屏幕、无法后台实例化，故这里复刻 [com.situ.aichat.busyreply.BusyReplyService].
 * generateBusyReply 的「无头」装配-生成-落库链路（与 ChatViewModel.runAssistantTurn 同源的上下文 fan-out），为最后一条
 * 是用户消息的对话生成并**立即落库**一条常规回复（不打字动画、不暂扣）。
 *
 * **与正常聊天回复的有意偏离（后台恢复，已知且可接受）**：
 *  - **无打字动画 / 分段时延**：直接插入消息（对齐 iOS isViewVisible=false 跳过打字）。
 *  - **纯文字、不走语音**：后台无人听（同 BusyReplyService 不重导语音）。
 *  - **不发工具（日历/线下）**：线下已被恢复扫描过滤；日历需确认卡 UI，后台无从呈现 → 仅出纯文字回复。
 *    暗号规则照注（装配与主路径同源），模型附的日历 / 线下 / 约见面 / 约定标记一律剥掉、动作丢弃，绝不落库。
 *  - **不触发逐回合维护**（记忆摘要/成长/关系/节拍/通知重排/补帖）：由下次前台回合或既有周期 Worker 兜账，
 *    后台触发会与活跃 VM 的 characterMetaMutex 争用并多烧 LLM。
 *  - 但**保留 mood 解析+落库**（顶栏情绪与正常回复一致）+ 表情包归一 + 向量记忆/日程/日历/朋友圈/经济/礼物上下文。
 */
@Singleton
class RecoveryReplyGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val offlineMeetingMemoryRepository: com.situ.aichat.data.repository.OfflineMeetingMemoryRepository,
    private val apiConfigRepo: ApiConfigRepository,
    private val settingsRepo: SettingsRepository,
    private val userProfileDao: UserProfileDao,
    private val messageRepo: MessageRepository,
    private val vectorMemory: VectorMemoryService,
    private val memoryService: MemoryService,
    private val scheduleDao: ScheduleDao,
    private val calendarReader: CalendarReader,
    private val momentChatContextService: MomentChatContextService,
    private val stickerRepo: StickerRepository,
    private val economicStateService: CharacterEconomicStateService,
    private val giftDao: GiftDao,
    private val contextLog: ContextLogService,
    private val db: AppDatabase,
    private val worldBookPromptService: WorldBookPromptService,
    private val hotSessionCoordinator: com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator,
    private val worldChatContextProvider: WorldChatContextProvider,
) {

    /**
     * 为 [conversationUuid] 生成并立即落库一条助手回复。成功（产出非空回复并落库）返回 true；配置/角色缺失、
     * LLM 空响应 → 不落任何消息、返回 false（防写空助手消息把 lastMessageRole 翻成 assistant、永久隐藏待恢复对话）。
     */
    suspend fun generateAndPersist(conversationUuid: String): Boolean {
        val initialConvo = conversationRepo.get(conversationUuid) ?: run {
            Log.w(TAG, "补回复跳过·会话/角色缺失 会话缺失 conv=$conversationUuid")
            return false
        }
        val config = apiConfigRepo.resolveConfigValues(ApiFunction.CHAT) ?: run {
            Log.w(TAG, "补回复跳过·未配置 API conv=$conversationUuid")
            return false
        }
        val settings = settingsRepo.getAppSettings()
        val hotEnabled = com.situ.aichat.prompt.saver.HotSessionPolicy.isEnabled(settings, initialConvo.isInOfflineMode)
        if (hotEnabled) {
            if (hotSessionCoordinator.currentPhase(conversationUuid) == com.situ.aichat.prompt.memory.CompactionPhase.COMMITTING) {
                hotSessionCoordinator.awaitCommittingIfNeeded(conversationUuid, com.situ.aichat.prompt.saver.HotSessionPolicy.FINALIZING_YIELD_WAIT_MS)
            }
            hotSessionCoordinator.notifyUserTurnStarting(conversationUuid)
        }
        return try {
            generateAndPersistAfterHotGuard(conversationUuid, initialConvo, config, settings, hotEnabled)
        } finally {
            if (hotEnabled) hotSessionCoordinator.notifyTurnFinished(conversationUuid)
        }
    }

    private suspend fun generateAndPersistAfterHotGuard(
        conversationUuid: String,
        initialConvo: com.situ.aichat.data.local.entity.ConversationEntity,
        config: com.situ.aichat.data.remote.llm.ApiConfigValues,
        settings: com.situ.aichat.data.model.AppSettings,
        hotEnabled: Boolean,
    ): Boolean {
        val convo = conversationRepo.get(conversationUuid) ?: initialConvo
        val character = characterRepo.get(convo.characterUuid) ?: run {
            Log.w(TAG, "补回复跳过·会话/角色缺失 角色缺失 conv=$conversationUuid char=${convo.characterUuid}")
            return false
        }
        val userProfile = userProfileDao.get()

        val nowInstant = Instant.now()
        val zone = ZoneId.systemDefault()
        val todayStart = nowInstant.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val rawPinnedTs = convo.pinnedWindowStartTs.takeIf { hotEnabled }
        val history = if (rawPinnedTs != null) {
            messageRepo.recentSinceChronological(conversationUuid, rawPinnedTs, com.situ.aichat.prompt.saver.HotSessionPolicy.MAX_HOT_SESSION_MESSAGES)
        } else {
            messageRepo.recentChronological(conversationUuid, HISTORY_FETCH_LIMIT)
        }
        val knownContextLength = ModelContextWindowResolver.resolve(config)
        val overheadTokens = ModelContextWindowResolver.estimatePreLoadOverheadTokens(character, settings, config, history)
        val pinnedWindowStartTs = if (rawPinnedTs != null && HotSessionPolicy.isOverBudget(history, config, knownContextLength, overheadTokens)) null else rawPinnedTs
        val totalChatRounds = if (pinnedWindowStartTs == null && settings.cacheSaverEnabled && !convo.isInOfflineMode && history.size >= HISTORY_FETCH_LIMIT) {
            messageRepo.totalOnlineChatRounds(conversationUuid)
        } else {
            null
        }
        // 引用一期：与主引擎同一跳——被引用消息的时间戳 + 原始正文预取一次，进程死亡恢复补生成的引用行
        // 才与主聊天路一致（有时间锚、被引用的表情带语义）。图纸 §3.1 / B17。
        val quotedRefs = messageRepo.quotedRefs(history)
        // 向量检索查询 = 待回复的最后一条【真实】用户消息（与主引擎批3 3-6 同口径：跳耳语/结构化卡·渲染同源）。
        val queryMessage = history.lastOrNull {
            val kind = com.situ.aichat.data.model.MessageKind.fromRaw(it.messageKindRaw)
            it.roleRaw == "user" && kind != com.situ.aichat.data.model.MessageKind.SYSTEM_HINT && !kind.isStructuredCard
        }
        val query = queryMessage?.let {
            MemoryService.renderMemoryContent(it.content, it.mediaMemorySummary, it.imageRelativePath != null)
        }.orEmpty()
        val retrievedSnippets = if (settings.vectorSearchThreshold > 0 && query.isNotBlank()) {
            vectorMemory.searchRelevantMemories(
                query = query,
                characterUuid = character.uuid,
                currentConversationUuid = conversationUuid,
                userName = (userProfile?.nickname ?: "").ifEmpty { context.getString(R.string.pb_user_fallback) },
                characterName = character.name,
                shortTermLength = settings.shortTermMemoryLength,
                thresholdPercent = settings.vectorSearchThreshold,
                windowCutoffOverrideMillis = pinnedWindowStartTs,
            )
        } else {
            emptyList()
        }
        val unsummarizedRounds = memoryService.countUnsummarizedRoundsOutsideBaseWindow(
            currentConversation = convo,
            baseShortTermLength = settings.shortTermMemoryLength,
        )
        val structuredMemory = StructuredMemory.decode(character.structuredMemoryJSON)
        val offlineMeetingMemoryText = offlineMeetingMemoryRepository.renderedForInjection(character.uuid)
        val milestones = characterRepo.getMilestones(character.uuid)
        val todaySchedule = scheduleDao.scheduleFor(character.uuid, todayStart)
        val todayScheduleEvents = todaySchedule?.let { scheduleDao.eventsForSchedule(it.uuid) } ?: emptyList()
        // 时间感知三期：今天之前 3 天的日程事件 → 【你最近几天的日子】（与主引擎同口径·日期算术起点）。
        val recentDaysStartMillis = Instant.ofEpochMilli(todayStart).atZone(zone)
            .toLocalDate().minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
        val recentDaysScheduleEvents = scheduleDao.eventsForCharacterSince(character.uuid, recentDaysStartMillis)
        val calendarUpcoming = if (settings.calendarIntegrationEnabled) {
            calendarReader.upcomingEvents(nowInstant.toEpochMilli(), stableDailyWindow = settings.cacheSaverEnabled)?.text
        } else {
            null
        }
        val momentChatContext = momentChatContextService.buildMomentContext(
            character = character,
            userNickname = (userProfile?.nickname ?: "").ifEmpty { context.getString(R.string.pb_user_fallback) },
            scheduleSystemEnabled = settings.scheduleSystemEnabled,
            nowMillis = nowInstant.toEpochMilli(),
            stableTimeLabels = settings.cacheSaverEnabled,
        )
        val customStickers = stickerRepo.getAllForPrompt()
        val disabledStickers = DisabledBuiltInStickerStore.disabledIds(context)
        val economicState = economicStateService.resolveChatState(character.uuid, nowInstant.toEpochMilli(), zone, alignToCalendarDay = settings.cacheSaverEnabled)
        val giftHistory = GiftHistoryPromptService.buildContent(character.uuid, giftDao, nowInstant.toEpochMilli(), (userProfile?.nickname ?: "").ifEmpty { context.getString(R.string.pb_user_fallback) })
        val worldContext = worldChatContextProvider.forTurn(character, query, settings)

        // 批W W-3：断线恢复管道接世界书（与主引擎同激活口径·每次生成激活一次）。重设定角色的补答不再「失忆」。
        val worldInfo = worldBookPromptService.activateForTurn(
            characterUuid = character.uuid,
            conversationUuid = conversationUuid,
            sortedMessages = history,
            characterName = character.name,
            userName = (userProfile?.nickname ?: "").ifEmpty { context.getString(R.string.pb_user_fallback) },
            vectorThresholdPercent = settings.vectorSearchThreshold,
            settings = settings.toWorldInfoSettings(),
            character = character,
            userBio = userProfile?.bio.orEmpty(),
            isOfflineMode = convo.isInOfflineMode,
            currentOfflineSessionId = convo.currentOfflineSessionId,
        )
        val messages = withContext(Dispatchers.Default) {
            PromptBuilder.buildMessages(
                character = character,
                // 延迟生成路：间隔是系统欠的,时间锚间隔行用中性措辞(T5 复核🟡④·2026-07-11 修)。
                delayedGeneration = true,
                conversation = convo,
                sortedMessages = history,
                userProfile = userProfile,
                appSettings = settings,
                strings = PromptStrings(context),
                structuredMemory = structuredMemory,
                milestones = milestones,
                todaySchedule = todaySchedule,
                todayScheduleEvents = todayScheduleEvents,
                recentDaysScheduleEvents = recentDaysScheduleEvents,
                calendarUpcomingEvents = calendarUpcoming,
                momentChatContext = momentChatContext,
                economicState = economicState,
                giftHistory = giftHistory,
                customStickers = customStickers,
                disabledStickers = disabledStickers,
                retrievedMemorySnippets = retrievedSnippets,
                offlineMeetingMemoryText = offlineMeetingMemoryText,
                worldContext = worldContext,
                unsummarizedRoundsOutsideBaseWindow = unsummarizedRounds,
                totalChatRounds = totalChatRounds,
                pinnedWindowStartTs = pinnedWindowStartTs,
                scene = PromptScene.ONLINE_CHAT,
                worldInfo = worldInfo,
                now = nowInstant,
                quotedRefs = quotedRefs,
                inSceneRecap = convo.inSceneRecapText.takeIf {
                    convo.isInOfflineMode && convo.inSceneRecapSessionKey.isNotEmpty() &&
                        convo.inSceneRecapSessionKey == convo.currentOfflineSessionId && it.isNotBlank()
                },
            )
        }

        val rawReply = withContext(LogTrace.newTurn(conversationUuid, character.uuid, anchorMessageUuid = null)) { contextLog.completion( // 四期·图纸三：补回复自成一轮
            source = LogSource.RECOVERY_REPLY,
            characterName = character.name,
            config = config,
            messages = messages,
        ) }
        // 与正常回复同序：剥暗号 → parseMood → sanitize → 表情包归一（语音标签一律不保留，后台恢复纯文字）。
        // 卷一 A2c：**见面中**须保留线下叙事标签（[叙述]/[对话]/[场景：…]）——本管线也服务「见面期间的
        // 列表快捷回复 / 通知直接回复」，剥掉标签会让这条回复在沉浸剧场里缺席渲染结构（与主路径
        // ChatReplyDeliverer 的 preserveOfflineTags = isOffline 同源）。非见面照旧全剥。
        val inMeeting = convo.isInOfflineMode
        // 暗号标记补剥（2026-09-18 提示词册核对 A 条）：本路 buildMessages 走暗号模式、非通话 → 守卫卡照注
        // [future_meeting]{…} / [promise]{…} 两条规则，但本路没有主路径的 AssistantResponsePreprocessor，模型照规则
        // 附了标记就会原样落库。与主路径同序剥（约见面 → 约定 → 宠物发言），动作一律丢弃——与本路不执行日历 / 线下
        // 动作同理（见类注释）；约定由记忆摘要时的攒批对账、约见面由下次前台回合的识别扫描从对话里再认一遍。
        val (stickerNormalized, droppedMeetingsCount, droppedPromisesCount) = withContext(Dispatchers.Default) {
            val (afterMeeting, droppedMeetings) = FutureMeetingTool.parseProposalMarkers(rawReply)
            val (afterPromise, droppedPromises) = PromiseChatTool.parseMarkers(afterMeeting)
            val (markerFree, _) = ReplyParser.extractPetSpeech(afterPromise)
            val sysRecordFree = OfflineMeetingAction.stripSystemRecordEchoes(markerFree)
            val mood = ReplyParser.parseMood(sysRecordFree, preserveOfflineTags = inMeeting, preserveMiniMaxVoiceTags = false)
            val sanitized = ReplyParser.sanitizeAssistantResponse(
                mood.cleanText, characterName = character.name, preserveOfflineTags = inMeeting, preserveMiniMaxVoiceTags = false,
            )
            val filtered = ContentFilterService.applyFilters(
                sanitized, ContentFilterService.loadRules(settings.contentFilterRulesJSON),
            )
            val normalized = StickerService.normalizeAssistantStickerTags(
                filtered, customStickers, settings.characterCanSendStickersEnabled,
            )
            Triple(normalized, droppedMeetings.size, droppedPromises.size)
        }
        if (droppedMeetingsCount > 0 || droppedPromisesCount > 0) {
            Log.i(TAG, "未答恢复剥掉暗号动作 约见面=$droppedMeetingsCount 约定=$droppedPromisesCount conv=$conversationUuid")
        }
        if (stickerNormalized.isEmpty()) {
            Log.d(TAG, "未答恢复 LLM 返回空，跳过 conv=$conversationUuid")
            return false
        }

        // 在线情绪标签已退役（卷一）：上方 parseMood 仅作被动剥离清洗；不再写旧 mood 列/历史，emotionTag 恒 null。
        val emotionTag: String? = null

        // 分段（<50 字不拆，对齐忙碌/正常回复阈值）→ 立即落库（不暂扣），时间戳严格递增。
        // 批4 4-2：与前台/忙碌路同口径吃用户「回复分条」设置。
        val segmentRange = settings.sanitizedReplySegmentRange
        val split = if (inMeeting) {
            // 卷一 A2c：见面期 = 单段投递（整条叙事不拆句），与主路径 ChatReplyDeliverer.deliverTextReply 同源——
            // 剧场按内容块渲染，拆句会把一段叙事切成互不相干的碎片。
            listOf(stickerNormalized)
        } else if (stickerNormalized.length < 50) {
            listOf(stickerNormalized)
        } else {
            MessageSplitter.split(stickerNormalized, maxSegments = segmentRange.last, minSegments = segmentRange.first)
                .ifEmpty { listOf(stickerNormalized) }
        }
        val baseTs = System.currentTimeMillis()
        // 见面期间触达（列表快捷回复 / 通知直接回复经本无头管线，目标会话正在见面中）须随会话打线下标记，与助手投递
        // deliverTextReply 同源——否则 AI 回复漏进普通聊天 + 缺席沉浸剧场。后台未答恢复扫描已过滤线下会话→此处恒 null·不受影响。
        val offlineSessionId = outgoingOfflineSessionId(convo.isInOfflineMode, convo.currentOfflineSessionId)
        // 落库前置闸（图纸 2026-09-01 件①）：判脏的段丢弃不落库；kind 与下方事务内 upsert 同口径。
        // 整轮全脏 → 放弃本次补回复（会话仍是待答态，下次扫描会重来一轮），绝不落半份脏内容。
        val segments = AssistantOutputGate.filterSegments(split, isOfflineMode = offlineSessionId != null, source = "recovery")
        if (segments.isEmpty()) {
            Log.d(TAG, "未答恢复输出整轮判脏，放弃 conv=$conversationUuid")
            return false
        }
        // 批3 3-2：分段落库 + 快照翻转包进**同一事务**——旧实现逐段 upsert 后才翻 lastMessageRole，中途进程死亡
        // = 半截回复已在库但会话仍是待答态 → 下次扫描再生成一轮 → 半截旧回复+完整新回复叠加双答。无头路径本就
        // 无打字节奏需求，原子写无副作用。（遵 CurrencyService 契约：事务内仅 suspend DAO 调用、不切调度器。）
        val lastTs = baseTs + segments.size - 1
        db.withTransaction {
            segments.forEachIndexed { index, segment ->
                messageRepo.upsert(
                    MessageEntity(
                        messageUUID = UUID.randomUUID().toString(),
                        conversationUuid = conversationUuid,
                        roleRaw = "assistant",
                        content = segment,
                        messageKindRaw = MessageKindInference.forAssistantText(segment, isOfflineMode = offlineSessionId != null).raw,
                        timestamp = baseTs + index,
                        emotionTag = emotionTag,
                        isOfflineMode = offlineSessionId != null,
                        offlineSessionId = offlineSessionId,
                    ),
                )
            }
            if (offlineSessionId != null) {
                // 见面期回复：与 finalizeDelivery 同源——见面正文绝不写进会话列表预览（方案 A·OfflineChatVisibility），也不 +1 未读
                //（消息归沉浸剧场·非日常未读）；仅刷新「最后活动时间」保鲜排序，预览保持入场标记直到见面收尾覆写。
                conversationRepo.touchLastMessageDate(conversationUuid, lastTs)
            } else {
                // 会话末条信息 + 未读 +1（后台恢复＝非活跃对话，markReadNow=false；活跃对话由聊天页 autoRecover 处理）。
                conversationRepo.applyMaterialization(
                    conversationUuid = conversationUuid,
                    preview = StickerTagParser.replaceStickerTagsForDisplay(segments.last()).take(60),
                    timestamp = lastTs,
                    markReadNow = false,
                )
            }
        }
        // 批4 4-3：当场嵌入（旧=等下次冷启回填才可语义检索）。
        runCatching {
            messageRepo.recentChronological(conversationUuid, segments.size).forEach { vectorMemory.embedMessageIfNeeded(it) }
        }
        Log.i(TAG, "未答恢复已生成 ${segments.size} 段 conv=$conversationUuid")
        return true
    }

    private companion object {
        private const val TAG = "UnansweredRecovery"
        private const val HISTORY_FETCH_LIMIT = 500
    }
}
