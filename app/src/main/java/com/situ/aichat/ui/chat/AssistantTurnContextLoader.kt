package com.situ.aichat.ui.chat

import android.content.Context
import com.situ.aichat.data.calendar.CalendarReader
import com.situ.aichat.data.local.dao.GiftDao
import com.situ.aichat.data.local.dao.ScheduleDao
import com.situ.aichat.data.local.entity.*
import com.situ.aichat.data.model.*
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.repository.*
import com.situ.aichat.economy.CharacterEconomicStateService
import com.situ.aichat.gift.GiftHistoryPromptService
import com.situ.aichat.meeting.MeetingAppointmentStore
import com.situ.aichat.moments.MomentChatContextService
import com.situ.aichat.offline.OfflineSummaryRetryCoordinator
import com.situ.aichat.offline.PostMeetingBridgeMemory
import com.situ.aichat.openloop.OpenLoopScanService
import com.situ.aichat.pet.*
import com.situ.aichat.prompt.memory.MemoryService
import com.situ.aichat.prompt.memory.VectorMemoryService
import com.situ.aichat.sticker.DisabledBuiltInStickerStore
import com.situ.aichat.tts.TtsConfigurationRepository
import com.situ.aichat.world.link.WorldChatContextProvider
import com.situ.aichat.worldbook.WorldBookPromptService
import com.situ.aichat.worldbook.WorldInfoActivationResult
import com.situ.aichat.worldbook.toWorldInfoSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/** 仅在非轻底座模式（`thinBaseMode == false` 或降级回退）才会被消费的 5 项重型上下文。 */
internal data class FullBaseExtras(
    val momentChatContext: MomentChatContext?, val giftHistory: String,
    val otherPets: List<OtherPetInfo>, val petRecentPurchaseNames: List<String>,
    val recentDaysScheduleEvents: List<ScheduleEventEntity>,
) {
    companion object { val EMPTY = FullBaseExtras(null, "", emptyList(), emptyList(), emptyList()) }
}

/** 单回合上下文并发加载产物：绝不跨回合缓存；轻底座下主路对 5 项重型上下文零查库，降级时按需并发补齐且同回合至多补查 1 次。 */
internal class LoadedTurnContext(
    val totalChatRounds: Int?, val quotedRefs: Map<String, QuotedMessageRef>,
    val audioAttachments: Map<String, String>, val imageAttachments: Map<String, String>,
    val visionBridge: TurnVisionBridge.VisionBridgeResult, val retrievedSnippets: List<String>,
    val worldInfo: WorldInfoActivationResult?, val worldContext: String?,
    val openLoopsForPrompt: List<OpenLoopEntity>, val revisitLoop: OpenLoopEntity?,
    val promises: List<PromiseEntity>, val ourDays: List<OurDayEntity>,
    val unsummarizedRounds: Int, val structuredMemory: StructuredMemory,
    val postMeetingBridgeCard: String?, val offlineMeetingMemoryText: String,
    val meetingRows: List<OfflineMeetingMemoryEntity>, val milestones: List<MilestoneEntity>,
    val todaySchedule: CharacterDailyScheduleEntity?, val todayScheduleEvents: List<ScheduleEventEntity>,
    val nextMeetingAppointment: MeetingAppointmentEntity?, val calendarUpcoming: CalendarReader.UpcomingEvents?,
    val customStickers: List<CustomStickerEntity>, val disabledStickers: Set<String>,
    val pet: CharacterPetEntity?, val economicState: CharacterEconomicChatState?,
    val voicePlan: VoicePlan, val hasAgentVision: Boolean,
    initialExtras: FullBaseExtras?, private val loadFullBaseExtras: suspend () -> FullBaseExtras,
) {
    private val extrasLock = Mutex()
    @Volatile private var fullBaseExtras: FullBaseExtras? = initialExtras

    suspend fun requireFullBaseExtras(): FullBaseExtras {
        fullBaseExtras?.let { return it }
        return extrasLock.withLock { fullBaseExtras ?: loadFullBaseExtras().also { fullBaseExtras = it } }
    }

    fun currentFullBaseExtrasOrEmpty(): FullBaseExtras = fullBaseExtras ?: FullBaseExtras.EMPTY
}

/**
 * 聊天单回合上下文并发加载器（从 [AssistantTurnEngine] 抽出，保持 Engine 构造签名零变更）。
 * 只做单回合只读并发查库与轻底座 5 项懒补齐；绝不写 [ChatCalendarActionHandler]、绝不调 LLM、绝不跨回合缓存。
 */
internal class AssistantTurnContextLoader(
    private val scope: CoroutineScope, private val appContext: Context, private val conversationUuid: String,
    private val messageRepo: MessageRepository, private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository, private val offlineMeetingMemoryRepository: OfflineMeetingMemoryRepository,
    private val scheduleDao: ScheduleDao, private val giftDao: GiftDao, private val apiConfigRepo: ApiConfigRepository,
    private val stickerRepo: StickerRepository, private val petRepo: PetRepository,
    private val petInventoryPromptService: PetInventoryPromptService, private val calendarReader: CalendarReader,
    private val vectorMemory: VectorMemoryService, private val worldBookPromptService: WorldBookPromptService,
    private val worldChatContextProvider: WorldChatContextProvider, private val memoryService: MemoryService,
    private val momentChatContextService: MomentChatContextService, private val economicStateService: CharacterEconomicStateService,
    private val ttsConfigRepo: TtsConfigurationRepository, private val openLoopRepository: OpenLoopRepository,
    private val promiseRepository: PromiseRepository, private val ourDayRepository: OurDayRepository,
    private val meetingAppointmentStore: MeetingAppointmentStore, private val turnVisionBridge: TurnVisionBridge?,
) {
    suspend fun load(
        convo: ConversationEntity, character: CharacterEntity, turnCharacter: CharacterEntity,
        history: List<MessageEntity>, pinnedWindowStartTs: Long?, config: ApiConfigValues, settings: AppSettings,
        userProfile: UserProfileEntity?, userName: String, resolvedUserName: String,
        turnUserMessageUuids: Set<String>, nowInstant: Instant, zone: ZoneId, todayStartMillis: Long,
        initialThinBaseMode: Boolean,
    ): LoadedTurnContext = coroutineScope {
        val nowMillis = nowInstant.toEpochMilli()
        val totalChatRoundsDef = async(Dispatchers.IO) {
            if (pinnedWindowStartTs == null && settings.cacheSaverEnabled && !convo.isInOfflineMode && history.size >= HISTORY_FETCH_LIMIT) {
                messageRepo.totalOnlineChatRounds(conversationUuid)
            } else null
        }
        val quotedRefsDef = async(Dispatchers.IO) { messageRepo.quotedRefs(history) }
        val mediaBundleDef = async(Dispatchers.IO) {
            TurnMediaAttachments.collectForTurn(history, turnUserMessageUuids, config, convo.isInOfflineMode, convo.currentOfflineSessionId)
        }
        val visionAndQueryDef = async(Dispatchers.IO) {
            val visionBridge = turnVisionBridge?.prepareForTurn(
                history, turnUserMessageUuids, config.visionEnabled, conversationUuid, character.uuid, turnCharacter.name,
                convo.isInOfflineMode, convo.currentOfflineSessionId,
            ) { uuid -> scope.launch { messageRepo.get(uuid)?.let { vectorMemory.embedImageMessageAfterSummary(it) } } }
                ?: TurnVisionBridge.VisionBridgeResult()
            val queryMessage = history.lastOrNull {
                val kind = MessageKind.fromRaw(it.messageKindRaw)
                it.roleRaw == "user" && kind != MessageKind.SYSTEM_HINT && !kind.isStructuredCard
            }
            val query = queryMessage?.let {
                val summary = it.mediaMemorySummary.ifBlank { visionBridge.imageDetails[it.messageUUID].orEmpty() }
                MemoryService.renderMemoryContent(it.content, summary, it.imageRelativePath != null)
            }.orEmpty()
            coroutineScope {
                val retrievedDef = async(Dispatchers.IO) {
                    if (settings.vectorSearchThreshold > 0 && query.isNotBlank()) {
                        vectorMemory.searchRelevantMemories(
                            query, character.uuid, conversationUuid, resolvedUserName, character.name,
                            settings.shortTermMemoryLength, settings.vectorSearchThreshold, windowCutoffOverrideMillis = pinnedWindowStartTs,
                        )
                    } else emptyList()
                }
                val worldCtxDef = async(Dispatchers.IO) { worldChatContextProvider.forTurn(turnCharacter, query, settings) }
                Triple(visionBridge, retrievedDef.await(), worldCtxDef.await())
            }
        }
        val worldInfoDef = async(Dispatchers.IO) {
            worldBookPromptService.activateForTurn(
                character.uuid, conversationUuid, history, character.name, resolvedUserName,
                settings.vectorSearchThreshold, settings.toWorldInfoSettings(), turnCharacter,
                userProfile?.bio.orEmpty(), convo.isInOfflineMode, convo.currentOfflineSessionId,
            )
        }
        val openLoopsDef = async(Dispatchers.IO) {
            val openLoops = openLoopRepository.openLoopsForChat(character.uuid)
            val revisitNow = System.currentTimeMillis()
            val revisitLoop = if (!convo.isInOfflineMode && openLoops.none { it.dueAt != null && it.dueAt <= revisitNow }) {
                OpenLoopScanService.selectRevisitLoop(openLoopRepository.revisitCandidates(character.uuid, revisitNow))
            } else null
            (if (revisitLoop != null) openLoops + revisitLoop else openLoops) to revisitLoop
        }
        val promisesDef = async(Dispatchers.IO) { promiseRepository.injectableForCharacter(character.uuid, System.currentTimeMillis()) }
        val ourDaysDef = async(Dispatchers.IO) { ourDayRepository.injectableForCharacter(character.uuid) }
        val unsummarizedDef = async(Dispatchers.IO) { memoryService.countUnsummarizedRoundsOutsideBaseWindow(convo, settings.shortTermMemoryLength) }
        val structuredMemoryDef = async(Dispatchers.Default) { StructuredMemory.decode(turnCharacter.structuredMemoryJSON) }
        val meetingBundleDef = async(Dispatchers.IO) {
            val pendingSummaryId = convo.pendingOfflineSummarySessionId?.takeIf { !convo.isInOfflineMode && it.isNotBlank() }
            coroutineScope {
                val bridgeAndTextDef = async(Dispatchers.IO) {
                    val bridgeCard = pendingSummaryId?.takeIf {
                        OfflineSummaryRetryCoordinator.summaryStillPending(offlineMeetingMemoryRepository.bySessionId(it))
                    }?.let { sid ->
                        PostMeetingBridgeMemory.buildBridgeCard(
                            convo.inSceneRecapText.takeIf { convo.inSceneRecapSessionKey == sid && it.isNotBlank() },
                            messageRepo.offlineSessionMessages(conversationUuid, sid), userName, turnCharacter.name,
                        )
                    }
                    bridgeCard to offlineMeetingMemoryRepository.renderedForInjection(character.uuid, pendingSummaryId.takeIf { bridgeCard != null })
                }
                val rowsDef = async(Dispatchers.IO) { offlineMeetingMemoryRepository.byCharacter(character.uuid) }
                val (bridgeCard, memText) = bridgeAndTextDef.await()
                Triple(bridgeCard, memText, rowsDef.await())
            }
        }
        val milestonesDef = async(Dispatchers.IO) { characterRepo.getMilestones(character.uuid) }
        val todayScheduleDef = async(Dispatchers.IO) {
            val sched = scheduleDao.scheduleFor(character.uuid, todayStartMillis)
            sched to (sched?.let { scheduleDao.eventsForSchedule(it.uuid) } ?: emptyList())
        }
        val nextMeetingDef = async(Dispatchers.IO) { meetingAppointmentStore.nextActiveOrArrivingForCharacter(character.uuid, nowMillis, zone) }
        val calendarUpcomingDef = async(Dispatchers.IO) {
            if (settings.calendarIntegrationEnabled) calendarReader.upcomingEvents(nowMillis, stableDailyWindow = settings.cacheSaverEnabled) else null
        }
        val customStickersDef = async(Dispatchers.IO) { stickerRepo.getAllForPrompt() }
        val disabledStickersDef = async(Dispatchers.IO) { DisabledBuiltInStickerStore.loadDisabledIds(appContext) }
        val petDef = async(Dispatchers.IO) { if (settings.petSystemEnabled) petRepo.getForCharacter(character.uuid) else null }
        val economicStateDef = async(Dispatchers.IO) { economicStateService.resolveChatState(character.uuid, nowMillis, alignToCalendarDay = settings.cacheSaverEnabled) }
        val voicePlanDef = async(Dispatchers.IO) { resolveVoicePlan(turnCharacter, convo, history, settings, conversationUuid, ttsConfigRepo, conversationRepo, appContext) }
        val hasAgentVisionDef = async(Dispatchers.IO) { config.visionEnabled || (apiConfigRepo.resolveConfigValues(ApiFunction.IMAGE_UNDERSTANDING)?.visionEnabled == true) }
        val initialExtrasDef = if (!initialThinBaseMode) {
            async(Dispatchers.IO) { fetchFullBaseExtras(character.uuid, turnCharacter, settings, resolvedUserName, nowMillis, todayStartMillis, zone) { petDef.await() } }
        } else null

        val mediaBundle = mediaBundleDef.await()
        val (visionBridge, retrievedSnippets, worldContext) = visionAndQueryDef.await()
        val (openLoopsForPrompt, revisitLoop) = openLoopsDef.await()
        val (postMeetingBridgeCard, offlineMeetingMemoryText, meetingRows) = meetingBundleDef.await()
        val (todaySchedule, todayScheduleEvents) = todayScheduleDef.await()
        val pet = petDef.await()
        LoadedTurnContext(
            totalChatRoundsDef.await(), quotedRefsDef.await(), mediaBundle.audioAttachments, mediaBundle.imageAttachments,
            visionBridge, retrievedSnippets, worldInfoDef.await(), worldContext, openLoopsForPrompt, revisitLoop,
            promisesDef.await(), ourDaysDef.await(), unsummarizedDef.await(), structuredMemoryDef.await(),
            postMeetingBridgeCard, offlineMeetingMemoryText, meetingRows, milestonesDef.await(),
            todaySchedule, todayScheduleEvents, nextMeetingDef.await(), calendarUpcomingDef.await(),
            customStickersDef.await(), disabledStickersDef.await(), pet, economicStateDef.await(),
            voicePlanDef.await(), hasAgentVisionDef.await(), initialExtrasDef?.await(),
        ) { fetchFullBaseExtras(character.uuid, turnCharacter, settings, resolvedUserName, nowMillis, todayStartMillis, zone) { pet } }
    }

    private suspend fun fetchFullBaseExtras(
        characterUuid: String, turnCharacter: CharacterEntity, settings: AppSettings, resolvedUserName: String,
        nowMillis: Long, todayStartMillis: Long, zone: ZoneId, resolvePet: suspend () -> CharacterPetEntity?,
    ): FullBaseExtras = coroutineScope {
        val recentDaysStartMillis = Instant.ofEpochMilli(todayStartMillis).atZone(zone).toLocalDate().minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
        val momentDef = async(Dispatchers.IO) {
            momentChatContextService.buildMomentContext(turnCharacter, resolvedUserName, settings.scheduleSystemEnabled, nowMillis, stableTimeLabels = settings.cacheSaverEnabled)
        }
        val giftDef = async(Dispatchers.IO) { GiftHistoryPromptService.buildContent(characterUuid, giftDao, nowMillis, resolvedUserName) }
        val recentDaysDef = async(Dispatchers.IO) { scheduleDao.eventsForCharacterSince(characterUuid, recentDaysStartMillis) }
        val petExtrasDef = async(Dispatchers.IO) {
            if (resolvePet() == null) return@async emptyList<OtherPetInfo>() to emptyList<String>()
            coroutineScope {
                val otherDef = async(Dispatchers.IO) { resolveOtherPets(characterUuid) }
                val shopDef = async(Dispatchers.IO) { petInventoryPromptService.recentPetShopItemNames(nowMillis, alignToCalendarDay = settings.cacheSaverEnabled) }
                otherDef.await() to shopDef.await()
            }
        }
        val (otherPets, petRecentPurchases) = petExtrasDef.await()
        FullBaseExtras(momentDef.await(), giftDef.await(), otherPets, petRecentPurchases, recentDaysDef.await())
    }

    /** 其他角色的宠物社交信息（前 5，经 3 列瘦投影单次批查，保序并静默跳过已删角色）。 */
    private suspend fun resolveOtherPets(currentCharacterUuid: String): List<OtherPetInfo> {
        val candidates = petRepo.getAll().filter { it.characterUuid != currentCharacterUuid }.take(5)
        if (candidates.isEmpty()) return emptyList()
        val identitiesByUuid = characterRepo.getIdentitiesByUuids(candidates.map { it.characterUuid }).associateBy { it.uuid }
        return candidates.mapNotNull { p -> identitiesByUuid[p.characterUuid]?.let { c -> OtherPetInfo(c.name, p.name, p.species, p.growthStage) } }
    }
}
