package com.situ.aichat.ui.chat

import android.content.Context
import android.util.Log
import com.situ.aichat.data.calendar.CalendarAction
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.R
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.foreground.ForegroundActivity
import com.situ.aichat.foreground.LlmGenerationForegroundController
import com.situ.aichat.network.NetworkMonitor
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.moments.MomentGenerationService
import com.situ.aichat.offline.OfflineMeetingAction
import com.situ.aichat.meeting.MeetingAppointmentStore
import com.situ.aichat.offline.ToolCallActionExtractor
import com.situ.aichat.prompt.saver.ModelContextWindowResolver
import com.situ.aichat.notification.NotificationScheduler
import com.situ.aichat.data.local.dao.ScheduleDao
import java.time.Instant
import java.time.ZoneId
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.local.entity.UserProfileEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.MeetingCandidate
import com.situ.aichat.data.remote.llm.*
import com.situ.aichat.diagnostics.*
import com.situ.aichat.data.repository.*
import com.situ.aichat.prompt.ContextSegment
import com.situ.aichat.prompt.PromptBuilder
import com.situ.aichat.prompt.PromptBuilder.AssistantDeliveryMode
import com.situ.aichat.pet.PetCareService
import com.situ.aichat.pet.PetInventoryPromptService
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.promise.PromiseInjectionRenderer
import com.situ.aichat.prompt.PromptScene
import com.situ.aichat.prompt.PromptStrings
import com.situ.aichat.prompt.memory.InSceneRecapCoordinator
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * 助手回合编排引擎（刀8·从 ChatViewModel 抽出·只搬不改）：构建 prompt → 流式（工具调用降级 + 空响应重试 +
 * 媒体降级）→ 交投递层 [ChatReplyDeliverer] 分条递送 → 成功后逐回合维护（嵌入/宠物/记忆/成长/关系/通知/补帖）。
 * 被 VM 各发送入口与 runAssistantTurnForCurrentConversation 复用；引擎管线（assistantTurnJob/
 * launchSerializedTurn/打断）仍由 VM 持有，本引擎只跑「一回合」。打字/递送/错误/info 流由 VM 持有并注入。
 */
internal const val HISTORY_FETCH_LIMIT = 500


internal class AssistantTurnEngine(
    private val scope: CoroutineScope,
    private val appContext: Context,
    private val conversationUuid: String,
    private val messageRepo: MessageRepository,
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val offlineMeetingMemoryRepository: com.situ.aichat.data.repository.OfflineMeetingMemoryRepository,
    private val scheduleDao: ScheduleDao,
    private val giftDao: GiftDao,
    private val apiConfigRepo: ApiConfigRepository,
    private val stickerRepo: StickerRepository,
    private val petRepo: PetRepository,
    private val petWriteLock: PetWriteLock,
    private val petInventoryPromptService: PetInventoryPromptService,
    private val calendarReader: CalendarReader,
    private val llmClient: LlmClient,
    private val vectorMemory: VectorMemoryService,
    private val worldBookPromptService: com.situ.aichat.worldbook.WorldBookPromptService,
    private val worldChatContextProvider: com.situ.aichat.world.link.WorldChatContextProvider,
    private val memoryService: MemoryService,
    private val momentChatContextService: MomentChatContextService,
    private val economicStateService: CharacterEconomicStateService,
    private val ttsConfigRepo: TtsConfigurationRepository,
    private val llmForegroundController: LlmGenerationForegroundController,
    private val networkMonitor: NetworkMonitor,
    private val contextLog: ContextLogService,
    private val notificationScheduler: NotificationScheduler,
    private val momentGenerationService: MomentGenerationService,
    private val replyDeliverer: ChatReplyDeliverer,
    private val calendarHandler: ChatCalendarActionHandler,
    private val memoryAnalysisTrigger: MemoryAnalysisTrigger,
    private val inSceneRecapCoordinator: InSceneRecapCoordinator,
    private val relationshipAnalysisTrigger: RelationshipAnalysisTrigger,
    private val meetingDetectionTrigger: MeetingDetectionTrigger,
    private val openLoopDetectionTrigger: OpenLoopDetectionTrigger,
    private val openLoopRepository: com.situ.aichat.data.repository.OpenLoopRepository,
    private val promiseRepository: com.situ.aichat.data.repository.PromiseRepository,
    private val promiseToolHandler: ChatPromiseToolHandler,
    private val ourDayRepository: com.situ.aichat.data.repository.OurDayRepository,
    private val meetingAppointmentStore: MeetingAppointmentStore,
    private val errorFlow: MutableStateFlow<String?>,
    private val infoToastFlow: MutableStateFlow<String?>,
    private val isDelivering: MutableStateFlow<Boolean>,
    private val hotSessionTurnLoader: HotSessionTurnLoader? = null,
    private val hotSessionCoordinator: com.situ.aichat.prompt.memory.HotSessionCompactionCoordinator? = null,
    private val turnVisionBridge: TurnVisionBridge? = null,
    private val toolRejectionMemory: ToolRejectionMemory = ToolRejectionMemory(),
    private val agentTurnLoop: AgentTurnLoop? = null,
) {
    private val contextLoader = AssistantTurnContextLoader(
        scope, appContext, conversationUuid, messageRepo, conversationRepo, characterRepo, offlineMeetingMemoryRepository,
        scheduleDao, giftDao, apiConfigRepo, stickerRepo, petRepo, petInventoryPromptService, calendarReader,
        vectorMemory, worldBookPromptService, worldChatContextProvider, memoryService, momentChatContextService,
        economicStateService, ttsConfigRepo, openLoopRepository, promiseRepository, ourDayRepository,
        meetingAppointmentStore, turnVisionBridge,
    )

    /** 用户消息落库进 1.8s 合并窗时通知协调器：提前取消离屏定时并让 MAP_CHUNKING 让路，但不打断 COMMITTING。 */
    internal fun notifyUserMessageQueued() { hotSessionCoordinator?.notifyUserMessageQueued(conversationUuid) }

    /** 批4 4-8：异常 → 用户可读中文短句（LlmError 自带本地化；Http 文案剥 " - " 后的原始错误体）。 */
    private fun userFacingError(e: Exception): String = when (e) {
        is com.situ.aichat.data.remote.LocalNetworkPermissionDeniedException ->
            appContext.getString(R.string.local_net_perm_chat_error)
        is com.situ.aichat.data.remote.llm.LlmError.Http ->
            e.message?.substringBefore(" - ") ?: appContext.getString(R.string.chat_error_generic)
        is com.situ.aichat.data.remote.llm.LlmError ->
            e.message ?: appContext.getString(R.string.chat_error_generic)
        is java.net.SocketTimeoutException -> appContext.getString(R.string.chat_error_timeout)
        is java.io.IOException -> appContext.getString(R.string.chat_error_connection)
        else -> e.message ?: appContext.getString(R.string.chat_error_generic)
    }

    /**
     * 助手回合：构建 prompt → 流式（空响应重试）→ 分条打字延迟递送。被 send/regenerate 复用。
     * [userMessageForEmbed] 为本轮用户消息（regenerate 时为 null，仅嵌入助手消息）。
     */
    internal suspend fun runAssistantTurn(
        config: ApiConfigValues,
        character: CharacterEntity,
        settings: AppSettings,
        userProfile: UserProfileEntity?,
        userMessageForEmbed: MessageEntity?,
    ) {
        val userName = userProfile?.nickname ?: ""
        val initialConvo = conversationRepo.get(conversationUuid) ?: return
        // P0-2：离线快速失败（对齐 iOS prepareStreamContext 的 NetworkMonitor guard）。所有发送入口都汇于此，
        // 一处守卫覆盖 send/sticker/voice/gift/redpacket/regenerate/线下恢复。用户消息已落库，错误 toast 提示重试。
        if (!networkMonitor.isConnected.value) {
            errorFlow.value = appContext.getString(R.string.chat_no_network)
            return
        }
        val promptStrings = PromptStrings(appContext)
        val knownContextLength = ModelContextWindowResolver.resolve(config)
        val preLoadOverhead = ModelContextWindowResolver.estimatePreLoadOverheadTokens(character, settings, config)
        val loadedTurn = hotSessionTurnLoader?.loadForTurn(initialConvo, settings, config, HISTORY_FETCH_LIMIT, knownContextLength, preLoadOverhead)
        val convo = loadedTurn?.refreshedConversation ?: initialConvo
        val turnCharacter = if (loadedTurn?.stateRefreshed == true) characterRepo.get(character.uuid) ?: character else character
        val history = loadedTurn?.history ?: messageRepo.recentChronological(conversationUuid, HISTORY_FETCH_LIMIT)
        val pinnedWindowStartTs = loadedTurn?.pinnedWindowStartTs
        val hotSessionActive = loadedTurn?.hotSessionActive ?: false
        val nowInstant = Instant.now()
        val zone = ZoneId.systemDefault()
        val todayStartMillis = nowInstant.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val resolvedUserName = userName.ifEmpty { promptStrings.s(R.string.pb_user_fallback) }
        val turnUserMessageUuids = TurnMediaAttachments.turnUserMessageUuids(history)
        // S3b 结构化工具调用双轨 + Agent 轻底座前置判定：开启工具且开启 Agent 查阅时先跳过 5 项白查重型上下文，
        // 仅在降级回纯文本（HTTP 400 / 坏参数 / 媒体降级）时经 LoadedTurnContext.requireFullBaseExtras 无损补齐。
        val useToolCalling = config.toolCallingEnabled && !toolRejectionMemory.isRejected(config)
        val agentRecallOn = agentTurnLoop != null && settings.agentHistoryRecallEnabled
        val initialThinBaseMode = useToolCalling && agentRecallOn

        val ctx = contextLoader.load(
            convo = convo, character = character, turnCharacter = turnCharacter, history = history,
            pinnedWindowStartTs = pinnedWindowStartTs, config = config, settings = settings,
            userProfile = userProfile, userName = userName, resolvedUserName = resolvedUserName,
            turnUserMessageUuids = turnUserMessageUuids, nowInstant = nowInstant, zone = zone,
            todayStartMillis = todayStartMillis, initialThinBaseMode = initialThinBaseMode,
        )
        // 日历 #E{n} 映射与快照回写：在并发加载 await 回到主协程后再同步写回 calendarHandler，绝不与并发 IO 竞态。
        val calendarUpcomingEvents = if (settings.calendarIntegrationEnabled) {
            calendarHandler.calendarEventRefMap = ctx.calendarUpcoming?.eventRefMap ?: emptyMap()
            calendarHandler.calendarEventSnapshots = ctx.calendarUpcoming?.eventSnapshots ?: emptyMap()
            ctx.calendarUpcoming?.text
        } else {
            calendarHandler.calendarEventRefMap = emptyMap()
            calendarHandler.calendarEventSnapshots = emptyMap()
            null
        }
        val canInitiateOffline = settings.characterCanInitiateOfflineMeeting
        val allowEndMeeting = !convo.isInOfflineMode || convo.offlineEndHoldTurns <= 0 // 散场硬闸三层拦截（卷一 §3.3）：tools 恒发防破缓存，由提示词/提取层/派发层阻断结束卡
        // ② 执行失败回流：本轮装配前**一次性**消费该会话「未消费的日历真失败」（已 TTL 过滤）；工具/降级两版装配共用同一值。
        val calendarFailureNudge = calendarHandler.consumePendingFailure(nowInstant.toEpochMilli())
        // 同一上下文按 toolCallingEnabled 装配两版消息：tool 路用 useToolCalling 版；降级时用 false 版（纯文本标记）。
        var effectivePinnedWindowStartTs = pinnedWindowStartTs
        suspend fun assembleMessages(
            toolCallingEnabled: Boolean,
            withMedia: Boolean = true,
            segmentSink: MutableList<ContextSegment>? = null,
        ): List<ChatMessageDto> {
            val extras = if (toolCallingEnabled && agentRecallOn) ctx.currentFullBaseExtrasOrEmpty() else ctx.requireFullBaseExtras()
            val inSceneRecap = convo.inSceneRecapText.takeIf {
                convo.isInOfflineMode && convo.inSceneRecapSessionKey.isNotEmpty() &&
                    convo.inSceneRecapSessionKey == convo.currentOfflineSessionId && it.isNotBlank()
            }
            return withContext(Dispatchers.Default) {
                PromptBuilder.buildMessages(
                    character = turnCharacter, conversation = convo,
                    scene = if (convo.isInOfflineMode) PromptScene.OFFLINE_MEETING else PromptScene.ONLINE_CHAT,
                    sortedMessages = history, userProfile = userProfile, appSettings = settings, strings = promptStrings,
                    structuredMemory = ctx.structuredMemory, milestones = ctx.milestones,
                    todaySchedule = ctx.todaySchedule, todayScheduleEvents = ctx.todayScheduleEvents,
                    recentDaysScheduleEvents = extras.recentDaysScheduleEvents, calendarUpcomingEvents = calendarUpcomingEvents,
                    momentChatContext = extras.momentChatContext, economicState = ctx.economicState, giftHistory = extras.giftHistory,
                    customStickers = ctx.customStickers, disabledStickers = ctx.disabledStickers,
                    pet = ctx.pet, otherPets = extras.otherPets, petRecentPurchaseNames = extras.petRecentPurchaseNames,
                    retrievedMemorySnippets = ctx.retrievedSnippets, offlineMeetingMemoryText = ctx.offlineMeetingMemoryText,
                    worldContext = ctx.worldContext, openLoops = ctx.openLoopsForPrompt, promises = ctx.promises, ourDays = ctx.ourDays,
                    assistantDeliveryMode = if (ctx.voicePlan.plan.isVoice) AssistantDeliveryMode.VOICE else AssistantDeliveryMode.TEXT,
                    miniMaxVoiceTagsCapability = ctx.voicePlan.capability, toolCallingEnabled = toolCallingEnabled,
                    unsummarizedRoundsOutsideBaseWindow = ctx.unsummarizedRounds, totalChatRounds = ctx.totalChatRounds,
                    pinnedWindowStartTs = effectivePinnedWindowStartTs,
                    audioInputEnabled = config.audioInputEnabled && withMedia, audioAttachments = if (withMedia) ctx.audioAttachments else emptyMap(),
                    visionEnabled = config.visionEnabled && withMedia, imageAttachments = if (withMedia) ctx.imageAttachments else emptyMap(),
                    imageDetails = ctx.visionBridge.imageDetails, failedImageUuids = ctx.visionBridge.failedImageUuids,
                    pureTextVisionBridge = ctx.visionBridge.pureTextVisionBridge,
                    agentHistoryRecallEnabled = toolCallingEnabled && agentRecallOn,
                    agentCanViewImage = toolCallingEnabled && agentRecallOn && !convo.isInOfflineMode && ctx.hasAgentVision,
                    nextMeetingAppointment = ctx.nextMeetingAppointment, calendarFailure = calendarFailureNudge,
                    worldInfo = ctx.worldInfo, now = nowInstant, meetingTimeline = ctx.meetingRows, quotedRefs = ctx.quotedRefs,
                    inSceneRecap = inSceneRecap, segmentSink = segmentSink, postMeetingBridgeCard = ctx.postMeetingBridgeCard,
                )
            }
        }
        // 批 D 上下文日志：主装配顺带收一次结构化分段（聊天管线，1:1 iOS buildMessagesWithSegments）；
        // 后续 fallback/降级重装配不再收。每次流式尝试落一条日志（source=CHAT），用本表 + 末帧 usage。
        val chatSegments = mutableListOf<ContextSegment>()
        var chatMessages = assembleMessages(useToolCalling, segmentSink = chatSegments)
        val previewTools = if (useToolCalling) buildChatToolDefinitions(settings.calendarIntegrationEnabled, canInitiateOffline, allowEndMeeting, convo.isInOfflineMode, false, agentRecallOn, !convo.isInOfflineMode && ctx.hasAgentVision) else emptyList()
        if (effectivePinnedWindowStartTs != null &&
            withContext(Dispatchers.Default) { ModelContextWindowResolver.exceedsHardSafetyLimit(chatMessages, previewTools, knownContextLength) }
        ) {
            effectivePinnedWindowStartTs = null; chatSegments.clear()
            chatMessages = assembleMessages(useToolCalling, segmentSink = chatSegments)
        }
        val activeWindowUuids = AgentTurnLoop.resolveActiveWindowUuids(history, settings.shortTermMemoryLength, effectivePinnedWindowStartTs)
        var mediaStripped = false
        var mediaFellBackToText = false
        val logTrace = LogTrace.newTurn(conversationUuid, character.uuid, LogTrace.anchorOf(history, turnUserMessageUuids)) // 四期·图纸三：本轮日志关联

        val dotsAppearMillis = System.currentTimeMillis()
        replyDeliverer.openTypingSlot() // B1：打字点亮起即预分配首段 uuid + 发布渲染占位槽（dots 在流式生成期就显示）
        val sb = StringBuilder()
        var delivered = false
        var lastActionBridge: DefaultAgentTurnActionBridge? = null
        // 13.7b A7「切走不中断」：流式回合期间挂轻量 dataSync 前台服务保活，防 HyperOS 在用户切去别的 app 后秒杀进程导致
        // 回复断半截（= iOS beginBackgroundTask 的安卓加强版：iOS 仅 ~30s 宽限，安卓前台服务无时限）。纯进程保活锚点，
        // 不改本管线；release 在下方 finally，覆盖正常完成/异常/取消三路（acquire best-effort 不抛，须前台调用——发消息总在开 app 时）。
        llmForegroundController.acquire()
        llmForegroundController.setTyping(ForegroundActivity.Typing(character.name, character.avatarPath, conversationUuid))
        try {
            // M03/D5 空响应保护（P12.6 D5，对齐 iOS handleEmptyResponse）：以「清洗+分段后是否为空」判空，**而非原始流是否为空**——
            // 模型回的内容非空、但清洗后全被吃掉（整条都是 mood/无效表情/纯语气标签）时也算空响应（旧实现只判原始流空 → 这种会
            // 静默丢掉一轮：打字气泡闪一下消失、无消息无提示，且 embed/记忆/成长等逐回合维护照跑）。每次尝试经 streamOneTurn（tool 路
            // 收正文 + tool_calls，含降级链 + needsTextFollowUp）+ deliverAssistantReply（mood 落库 + 清洗 + 分段投递，**返回实际落库
            // 的消息**：清洗后为空则空表）。清洗后空且无结构化动作 → 自动重试一次（用户无感，iOS consecutiveEmptyResponses<=1）；仍空 →
            // 报可重试错误 + 不跑逐回合维护。结构化动作（日历/线下卡片）即「非空回合」（卡片即完整回复）→ 不重试、不报空（避免重试再生成重复卡片）。
            var result = TurnStreamResult.EMPTY
            var turn = DeliveredTurn.EMPTY
            var attempt = 0
            while (attempt < MAX_STREAM_ATTEMPTS) {
                attempt++
                // 批 D 上下文日志：每次流式尝试单独计时 + 捕获末帧 usage（onUsage 穿到本轮所有内部 streamChat/completion）。
                val turnStart = System.currentTimeMillis()
                var turnUsage: UsageDto? = null
                val requestCapture = LlmRequestCapture() // 四期·图纸三：本次尝试实际发出的请求
                val actionBridge = DefaultAgentTurnActionBridge(calendarHandler, calendarReader, promiseToolHandler, history, PromiseInjectionRenderer.numberedOpen(ctx.promises), character.uuid, convo.isInOfflineMode, settings.calendarIntegrationEnabled, settings.calendarActionConfirmation, nowInstant.toEpochMilli()).also { lastActionBridge = it }
                result = try {
                    // 去媒体降级后强制不发工具（1:1 iOS buildFallbackMessages：toolCallingEnabled=false，纯文本回合）。
                    withContext(requestCapture) { streamOneTurn(chatMessages, config, useToolCalling && !mediaStripped, canInitiateOffline, allowEndMeeting, convo.isInOfflineMode, settings.calendarIntegrationEnabled, settings.calendarActionConfirmation, agentRecallOn, ctx.hasAgentVision, character.uuid, resolvedUserName, turnCharacter.name, activeWindowUuids, sb, settings.sanitizedLlmTemperature, actionBridge, nowInstant.toEpochMilli(), onUsage = { turnUsage = AgentTurnLoop.mergeUsage(turnUsage, it) }) {
                        assembleMessages(false, withMedia = !mediaStripped)
                    } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 失败落库（本尝试真实发生过一次 LLM 调用，每 attempt 各记一条）；fire-and-forget 不阻塞 UI 流。
                    contextLog.recordError(LogSource.CHAT, character.name, config.modelName, chatMessages, e, chatSegments, trace = logTrace, capture = requestCapture)
                    // P13.4b 媒体降级重试（1:1 iOS retryStreamWithoutMedia）：本轮挂了音频段且流式失败 → 去音频 + 去工具
                    // 改纯文本（端侧转写当用户轮）重试一次；不消耗空响应重试额度。仍失败/无音频 → 上抛原异常。
                    if (MediaFallbackPolicy.shouldRetryWithoutMedia(e, chatMessages, mediaStripped)) {
                        mediaStripped = true
                        mediaFellBackToText = true
                        chatMessages = assembleMessages(false, withMedia = false)
                        attempt--
                        continue
                    }
                    throw e
                }
                // 成功落库（本尝试的消息 + 分段 + 末帧 usage·耗时；用 turnStart 而非 dotsAppearMillis=只算 LLM 调用时长）。
                contextLog.recordSuccess(
                    LogSource.CHAT, character.name, config.modelName, chatMessages, result.text,
                    System.currentTimeMillis() - turnStart, turnUsage, chatSegments,
                    toolInfo = result.toolInfo, trace = logTrace, capture = requestCapture,
                )
                turn = replyDeliverer.deliverAssistantReply(
                    result.text, character, settings, dotsAppearMillis, immediate = false, voicePlan = ctx.voicePlan,
                    toolCalendarActions = result.calendarActions,
                    toolOfflineActions = result.offlineActions,
                    hasOfflineMeetingToolCall = result.hasOfflineMeetingToolCall,
                    hasPet = ctx.pet != null,
                )
                // 「非空回合」= 落库了文字消息，或本次投递了结构化动作（日历/线下卡片，**含文本标记来源**）。
                // 用 turn.deliveredStructuredAction（覆盖 tool-call + 文本标记两来源，而非仅 tool-call 来源）兜住「线下邀约/结束卡
                // 文本标记 + 空正文」——否则会被误判为空响应而重试、重复插一张卡（对齐 iOS 空分支的 !mergedOfflineActions.isEmpty 豁免）。
                // 未来约定见面候选（工具/暗号·8d-3b）也算「非空回合」——否则纯 tool-call 提案（正文空）会被误判空响应而重试。
                if (turn.messages.isNotEmpty() || turn.deliveredStructuredAction ||
                    result.meetingToolCandidates.isNotEmpty() || turn.meetingMarkerCandidates.isNotEmpty() ||
                    result.executedSilentActionCount > 0
                ) {
                    break
                }
            }

            // 未来约定见面快路候选（工具 + 文本暗号·8d-3b）：合并两来源；非空则本回合即便正文空也算「有产出」（将冒确认卡），不报失败。
            val meetingFastCandidates = result.meetingToolCandidates + turn.meetingMarkerCandidates
            if (turn.messages.isEmpty() && !turn.deliveredStructuredAction && meetingFastCandidates.isEmpty() && result.executedSilentActionCount == 0) {
                // 重试后清洗仍空 → 错误提示；不跑 embed/记忆/成长/通知等逐回合维护（对齐 iOS 仅成功投递才跑）。
                // 批4 4-8：文案挪资源 + 不再指向不存在的重试按钮（2-2 重试入口随输入排重构另落）。
                errorFlow.value = appContext.getString(R.string.chat_error_empty_reply)
            } else {
                delivered = true
                // 第 4 记账点（🔵-1）：挂在 Engine 的「非空回合」四判据上=全项目对「算不算产出」的权威定义，
                // 覆盖 Deliverer 三处盖不到的纯「未来见面候选」回合（正文空 + 无卡片，将冒确认卡）。无条件写=幂等。
                replyDeliverer.lastOutputJob = coroutineContext[Job]
                // P13.4b：媒体降级重试成功投递 → 提示用户语音已转文字发送（1:1 iOS showToast(.audioInputFallback)，仅成功路径）。
                if (mediaFellBackToText) {
                    when (MediaFallbackPolicy.resolveFallbackToast(ctx.imageAttachments.keys, ctx.audioAttachments.keys, turnUserMessageUuids)) {
                        MediaFallbackPolicy.ToastKind.IMAGE -> infoToastFlow.value = appContext.getString(R.string.chat_image_input_fallback)
                        MediaFallbackPolicy.ToastKind.AUDIO -> infoToastFlow.value = appContext.getString(R.string.voice_audio_input_fallback)
                        MediaFallbackPolicy.ToastKind.NONE -> Unit
                    }
                }
                // M05：为本轮消息生成嵌入（后台，不阻塞输入与下一轮）
                embedTurnInBackground(userMessageForEmbed, turn.messages)
                // M11 宠物：聊天互动加成（+1 成长 + lastInteractionDate，1:1 iOS ChatViewModel+PostProcess:337）。
                // D1d：锁内重读最新宠物再写——pet 快照在本轮 LLM 流式开始前读出，整轮数秒内用户可能喂养/
                // 小组件/回前台维护写同一宠物，直接整行写回会用陈旧快照覆盖。与详情页/维护同款 fresh-read-in-lock。
                val turnPet = ctx.pet
                if (turnPet != null) {
                    petWriteLock.withPetLock(turnPet.uuid) {
                        val fresh = petRepo.getByUuid(turnPet.uuid) ?: return@withPetLock
                        petRepo.upsert(PetCareService.chatInteraction(fresh, settings))
                    }
                }
                // M05 记忆层：回复完成后触发滚动 LLM 摘要 + 结构化记忆抽取（背景、各自带触发判定）。
                // 记忆功能可单独分配 API 配置（APIFunctionRouter，未分配则回退当前激活配置 = config）。
                val memoryConfig = apiConfigRepo.resolveConfigValues(ApiFunction.MEMORY_SUMMARY) ?: config
                memoryAnalysisTrigger.checkAndTriggerMemorySummary(character.uuid, memoryConfig, settings, userName, trace = logTrace, deferPrefixWrite = hotSessionActive)
                memoryAnalysisTrigger.incrementStructuredMemoryRoundAndCheck(character.uuid, memoryConfig, settings, userName, trace = logTrace, deferPrefixWrite = hotSessionActive)
                // 场内滚动压缩·前情提要（记忆改造二期·部件⑤·§3.2-B）：见面回合尾后台把本场早期被丢弃部分压缩成前情提要
                // （内部守卫仅见面中生效·单飞 + 冷却）。fire-and-forget 不阻塞回合后段（随既有触发段调度惯例）。
                scope.launch(logTrace) { inSceneRecapCoordinator.checkMeetingRecap(conversationUuid) }
                // M14 成长分析（功能可单独分配 API；未分配回退当前激活 = config）
                val growthConfig = apiConfigRepo.resolveConfigValues(ApiFunction.GROWTH_ANALYSIS) ?: config
                relationshipAnalysisTrigger.incrementGrowthRoundAndCheck(character.uuid, growthConfig, settings, userName, // 卷四层 ①：本轮文本
                    userText = userMessageForEmbed?.content.orEmpty(), trace = logTrace, deferPrefixWrite = hotSessionActive)
                // M14 关系评估：每轮递增 relationshipMessageCount + 保底触发判定（链式触发在成长分析完成后）
                relationshipAnalysisTrigger.incrementRelationshipRoundAndCheck(character.uuid, settings, userName, trace = logTrace, deferPrefixWrite = hotSessionActive)
                // 约定账本工具路（图纸 2026-09-06 / Agent 卷二）：合并循环内已落库 + 终步暂挂 + 文本暗号，统一落库并合发 1 条提示。
                lastActionBridge?.finalizePromisesAfterReply(result.text, result.promiseToolActions + turn.promiseMarkerActions, System.currentTimeMillis())
                // 未来约定见面·快路（工具/文本暗号·8d-3b）：当场识别的候选即时入库冒确认卡（不过扫描节奏）。
                meetingDetectionTrigger.ingestFastPath(meetingFastCandidates, character)
                // 未来约定见面识别（骨干路·8d-3a）：按节奏后台扫最近对话识别约定 → coordinator 入库（NEW 过确认卡）。
                meetingDetectionTrigger.checkAndTrigger(character, config, userName, trace = logTrace)
                // 承诺回连（活人感一期 P2·骨干路）：按节奏后台扫最近对话提取「惦记的事」→ 落库 + 排到期 worker。
                openLoopDetectionTrigger.checkAndTrigger(character, config, userName, trace = logTrace)
                // 长线回访（活人感二期 M2·§3.2）：本轮确实带了回访项 → 置终态 revisited（一次为限·E12）；resolvedAt 原值保留（E8）。
                // 回合失败/被打断走不到此处 → 不标记 → 下回合重新候选（E6）。
                ctx.revisitLoop?.let { openLoopRepository.markRevisited(it, System.currentTimeMillis()) }
                conversationRepo.consumeOfflineEndHold(conversationUuid) // 散场硬闸递减（§3.E）：只在成功回合尾消耗一次，SQL 自带 > 0 守卫
                // P6.1c：发完消息后重排该角色主动消息通知（对齐 iOS ChatViewModel+Send 发消息后 scheduleNotifications；
                // 内部 shouldRebuild 守卫，状态未变则不重排、不烧 LLM）。
                notificationScheduler.schedule(character)
                // P7.2.5：回完消息顺手补发欠帖（角色发帖时在睡→记欠帖，醒后聊天触发，延迟 40~80s）。
                // 无欠帖即 no-op；先清后排唯一任务，不会重复补发（对齐 iOS triggerCatchUpPostIfNeeded）。
                momentGenerationService.triggerCatchUpPostIfNeeded(character.uuid)
            }
        } catch (e: Exception) {
            // 健康线 2-5（停止钮退役后取消语义统一=丢弃）：CancellationException 直接上抛（下面 rethrow）——
            // 流式半截 sb **不再持久化**（旧 M03「取消保存部分正文」的唯一正当受益场景=停止钮想留住已说的话，
            // 随停止钮退役废止）。已递送段的保留/预览翻转在递送层取消路径完成；零段已插=保未答态由恢复系统补整条。
            if (e is CancellationException) throw e
            // 批4 4-8：异常按类型映射中文短句——不再把 OkHttp 英文原文（"Failed to connect to <host>"）
            // 或原始错误体 JSON 直出 Snackbar；LlmError 自带本地化文案（Http 剥掉附带的原始 body 段）。
            errorFlow.value = userFacingError(e)
        } finally {
            if (!delivered) lastActionBridge?.showInLoopPromiseHintIfAny()
            hotSessionCoordinator?.notifyTurnFinished(conversationUuid)
            isDelivering.value = false
            replyDeliverer.closeTypingSlot() // B1：回合终态统一清打字占位槽（覆盖完成/异常/取消/空响应；末段已 dedup 此处仅清预留）
            // 13.7b A7：流式回合结束（完成/异常/取消）即撤前台保活；引用计数让并发回合/故事生成共享同一锚点。
            llmForegroundController.clearTyping() // 灵动岛卷一：药丸管等待、消息通知管结果——回合一终结即撤（E13）
            llmForegroundController.release()
        }
    }

    /** 一次流式回合的结果（S3b）：可见正文 + 结构化日历/线下动作 + 未来约定候选（tool call 解析）+ 工具遥测。 */
    private data class TurnStreamResult(
        val text: String,
        val calendarActions: List<CalendarAction>,
        val offlineActions: List<OfflineMeetingAction>,
        val hasOfflineMeetingToolCall: Boolean,
        val meetingToolCandidates: List<MeetingCandidate> = emptyList(),
        /** 约定记账工具动作（图纸 2026-09-06）；唯一消费点 = 回合尾 promiseToolHandler.applyAndShow。 */
        val promiseToolActions: List<com.situ.aichat.promise.PromiseToolAction> = emptyList(),
        /** 工具遥测（上下文日志工具可见性·随 recordSuccess 落库；装配逻辑在 [LogToolInfo] 工厂）。 */
        val toolInfo: LogToolInfo? = null,
        val executedSilentActionCount: Int = 0,
    ) {
        companion object {
            val EMPTY = TurnStreamResult("", emptyList(), emptyList(), false)
        }
    }

    /**
     * 跑一次流式回合（1:1 iOS streamResponse 的接收 + 解析段）：
     * - useToolCalling=false → 纯文本流，只收正文。
     * - useToolCalling=true → 发 tools（日历 + 线下，按可主动邀约开关过滤），收正文 + 累积 tool_calls：
     *   ① 流抛异常 → 清空正文 + 降级纯文本重发 + 提示；② tool 参数解析失败（parsingFailed）→ 同一条降级链路；
     *   ③ needsTextFollowUp（有动作且非「只有线下动作」且正文空）→ 发工具结果取文字回复。
     * 取消异常一律上抛给 runAssistantTurn 的取消处理（保存部分正文）。
     */
    private suspend fun streamOneTurn(
        toolMessages: List<ChatMessageDto>,
        config: ApiConfigValues,
        useToolCalling: Boolean,
        canInitiateOffline: Boolean,
        allowEndMeeting: Boolean,
        inOfflineMode: Boolean,
        includeCalendarTool: Boolean,
        calendarNeedsConfirmation: Boolean,
        agentRecallOn: Boolean,
        hasAgentVision: Boolean,
        characterUuid: String,
        resolvedUserName: String,
        characterName: String,
        activeWindowUuids: Set<String>,
        sb: StringBuilder,
        temperature: Double,
        actionBridge: DefaultAgentTurnActionBridge,
        nowMillis: Long = System.currentTimeMillis(),
        // 批 D 上下文日志：末帧 usage 回调，穿到本轮所有内部 streamChat（tool/plain/fallback）。follow-up completion 不穿（= iOS）。
        onUsage: ((UsageDto) -> Unit)? = null,
        buildFallback: suspend () -> List<ChatMessageDto>,
    ): TurnStreamResult {
        sb.setLength(0)
        if (!useToolCalling) {
            streamPlainContent(toolMessages, config, sb, temperature, onUsage)
            return TurnStreamResult(sb.toString(), emptyList(), emptyList(), false, toolInfo = LogToolInfo.marker())
        }

        val agentCaps = com.situ.aichat.tooling.agent.AgentRecallGate.resolve(agentRecallOn, true, false, inOfflineMode, hasAgentVision)
        val tools = buildChatToolDefinitions(includeCalendarTool, canInitiateOffline, allowEndMeeting, inOfflineMode, false, agentCaps.canUseSearchPastChat, agentCaps.canUseViewImage)
        val loop = agentTurnLoop ?: AgentTurnLoop(llmClient, toolRejectionMemory)
        val outcome = loop.run(
            AgentTurnLoop.Request(toolMessages, config, tools, temperature, conversationUuid, characterUuid, resolvedUserName, characterName, activeWindowUuids, calendarNeedsConfirmation, inOfflineMode, buildFallback, allowEndMeeting, actionBridge, nowMillis),
            onUsage = onUsage,
            onToolFallback = { infoToastFlow.value = appContext.getString(R.string.tool_call_fallback_notice) },
            onFollowUpFailed = { infoToastFlow.value = appContext.getString(R.string.tool_call_follow_up_failed) },
        )
        if (outcome.fellBackToPlainText) {
            return TurnStreamResult(outcome.text, emptyList(), emptyList(), false, toolInfo = LogToolInfo.toolTurn(tools.map { it.function.name }, emptyList(), fellBackToPlainText = true))
        }

        val calRes = ToolCallActionExtractor.parseCalendarActions(outcome.writeCalls)
        val offRes = ToolCallActionExtractor.parseOfflineActions(outcome.writeCalls, canInitiateOffline, allowEndMeeting)
        val meetingCandidates = ToolCallActionExtractor.parseFutureMeetingActions(outcome.writeCalls)
        val promiseActs = ToolCallActionExtractor.parsePromiseActions(outcome.writeCalls)
        val callsForLog = outcome.allObservedCalls.map { it.name to it.arguments }
        if (outcome.agentLookupSteps == 0 && !actionBridge.hasExecutedAnyAction && ToolCallActionExtractor.shouldFallBackToText(calRes, offRes, meetingCandidates, promiseActs)) {
            sb.setLength(0)
            streamPlainContent(buildFallback(), config, sb, temperature, onUsage)
            infoToastFlow.value = appContext.getString(R.string.tool_call_fallback_notice)
            return TurnStreamResult(sb.toString(), emptyList(), emptyList(), false, toolInfo = LogToolInfo.toolTurn(tools.map { it.function.name }, callsForLog, fellBackToPlainText = true))
        }

        var text = outcome.text
        val hasHeldEndCall = !allowEndMeeting && outcome.lastCompletedCalls.any { it.name == "end_offline_meeting" }
        val needFollowUp = !outcome.usedTextFollowUp && outcome.lastCompletedCalls.isNotEmpty() &&
            (hasHeldEndCall || AssistantResponsePreprocessor.needsTextFollowUp(calRes.actions, offRes.actions, promiseActs, meetingCandidates)) &&
            !AssistantResponsePreprocessor.hasVisibleProse(text, inOfflineMode)
        if (needFollowUp) {
            text = fetchToolCallFollowUp(outcome.lastStepMessages, outcome.lastCompletedCalls, outcome.lastReasoningContent, outcome.lastReasoningDetails, tools, config, temperature, calendarNeedsConfirmation, onUsage, allowEndMeeting)
        }
        return TurnStreamResult(
            text, calRes.actions, offRes.actions, offRes.actions.isNotEmpty(), meetingCandidates, promiseActs,
            toolInfo = LogToolInfo.toolTurn(
                tools.map { it.function.name }, callsForLog,
                calRes.actions.size + actionBridge.executedCalendarCallsCount, offRes.actions.size, meetingCandidates.size, promiseActs.size + actionBridge.handledPromiseCallsCount,
                usedTextFollowUp = outcome.usedTextFollowUp || needFollowUp,
                agentLookupSteps = outcome.agentLookupSteps,
            ),
            executedSilentActionCount = actionBridge.executedSilentActionCount,
        )
    }

    /** 纯文本流式接收：只累积可见正文（<think> 已在 LlmClient 实时剥离）。 */
    private suspend fun streamPlainContent(
        messages: List<ChatMessageDto>,
        config: ApiConfigValues,
        sb: StringBuilder,
        temperature: Double,
        onUsage: ((UsageDto) -> Unit)? = null,
    ) {
        llmClient.streamChat(messages = messages, config = config, temperature = temperature, onUsage = onUsage, sessionKey = conversationUuid).collect { token ->
            if (token is StreamToken.Content) sb.append(token.text)
        }
    }

    /**
     * 模型只返回 tool_calls 没文本时，回传工具调用 + 工具结果，取一段文字回复（1:1 iOS fetchToolCallFollowUp）。
     * 消息装配在 [buildToolCallFollowUpMessages]（含同轮 reasoning_content 回传·DeepSeek 思考模式缺了必 400）；
     * 网络失败回用户友好提示（非内部元数据）。
     */
    private suspend fun fetchToolCallFollowUp(
        originalMessages: List<ChatMessageDto>,
        completedCalls: List<CompletedToolCall>,
        reasoningContent: String?,
        reasoningDetails: kotlinx.serialization.json.JsonElement?,
        tools: List<ToolDefinitionDto>,
        config: ApiConfigValues,
        temperature: Double,
        calendarNeedsConfirmation: Boolean,
        onUsage: ((UsageDto) -> Unit)?,
        allowEndMeeting: Boolean = true,
    ): String {
        val followUp = DeepSeekReasoningPlaceholder.fill(buildToolCallFollowUpMessages(originalMessages, completedCalls, calendarNeedsConfirmation, reasoningContent, reasoningDetails, allowEndMeeting), config)
        return try {
            val raw = llmClient.completion(messages = followUp, config = config, temperature = temperature, onUsage = onUsage, sessionKey = conversationUuid, tools = tools, toolChoice = "none")
            com.situ.aichat.util.ThinkTagStripper.strip(raw).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            infoToastFlow.value = appContext.getString(R.string.tool_call_follow_up_failed)
            ""
        }
    }

    /** 为本轮消息生成语义嵌入（fire-and-forget；嵌入器不可用时静默跳过）。regenerate 时 userMessage 为 null。 */
    private fun embedTurnInBackground(userMessage: MessageEntity?, assistantMessages: List<MessageEntity>) {
        scope.launch {
            runCatching {
                userMessage?.let { vectorMemory.embedMessageIfNeeded(it) }
                assistantMessages.forEach { vectorMemory.embedMessageIfNeeded(it) }
            }.onFailure { Log.w(TAG, "embed turn 失败(不影响主流程): ${it.message}") }
        }
    }

    private companion object {
        private const val TAG = "AssistantTurnEngine"

        /** 空响应最大流式尝试次数（对齐 iOS：首次空 → 自动重试 1 次 → 共 2 次）。 */
        const val MAX_STREAM_ATTEMPTS = 2
    }
}
