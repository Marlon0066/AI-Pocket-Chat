package com.situ.aichat.prompt.memory

import android.content.Context
import android.util.Log
import com.situ.aichat.data.local.dao.UserProfileDao
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.StructuredMemoryMetadata
import com.situ.aichat.data.model.growthMetadata
import com.situ.aichat.data.model.relationshipQuality
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.CharacterRepository
import com.situ.aichat.data.repository.ConversationRepository
import com.situ.aichat.data.repository.MessageRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.prompt.growth.AnalysisPacing
import com.situ.aichat.prompt.growth.GrowthAnalysisCoordinator
import com.situ.aichat.prompt.growth.RelationshipAnalysisCoordinator
import com.situ.aichat.prompt.saver.HotSessionPolicy
import com.situ.aichat.ui.chat.RelationshipAnalysisTrigger
import com.situ.aichat.work.NotificationTemplateWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

enum class CompactionPhase { IDLE, MAP_CHUNKING, COMMITTING }

enum class CompactionOutcome { COMPLETED, SKIPPED_NOT_DUE, YIELDED, FAILED }

/** 阶段 2 写入线上 `memorySummary` 前检测到用户已回归活跃聊天，放弃覆写以保热缓存。 */
internal class CompactionYieldedException : Exception("Hot session compaction yielded before commit")

/**
 * 单会话两阶段 Map-Reduce 闲时无损消化服务（图纸 §3.5）。
 * 只负责单会话草稿双缓冲、分块笔记 + 约定对账、单次总合并写回与欠账结构化/成长分析补跑。
 */
@Singleton
class HotSessionCompactionService @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val conversationRepo: ConversationRepository,
    private val characterRepo: CharacterRepository,
    private val messageRepo: MessageRepository,
    private val settingsRepo: SettingsRepository,
    private val apiConfigRepo: ApiConfigRepository,
    private val userProfileDao: UserProfileDao,
    private val memoryService: MemoryService,
    private val digestCoordinator: MemoryDigestCoordinator,
    private val structuredCoordinator: StructuredMemoryCoordinator,
    private val growthCoordinator: GrowthAnalysisCoordinator,
    private val relationshipCoordinator: RelationshipAnalysisCoordinator,
    private val contextLog: ContextLogService,
) {
    suspend fun compactConversation(
        conversationUuid: String,
        nowMillis: Long = System.currentTimeMillis(),
        forceIgnoreIdleAndMinRounds: Boolean = false,
        shouldYield: () -> Boolean = { false },
        onPhaseChange: (CompactionPhase) -> Unit = {},
    ): CompactionOutcome {
        val conversation = conversationRepo.get(conversationUuid) ?: return CompactionOutcome.SKIPPED_NOT_DUE
        val character = characterRepo.get(conversation.characterUuid) ?: return CompactionOutcome.SKIPPED_NOT_DUE
        val settings = settingsRepo.getAppSettings()
        if (conversation.isInOfflineMode || !HotSessionPolicy.isEnabled(settings, isInOfflineMode = false)) return CompactionOutcome.SKIPPED_NOT_DUE
        val chatConfig = apiConfigRepo.resolveConfigValues(ApiFunction.CHAT)
        val memoryConfig = apiConfigRepo.resolveConfigValues(ApiFunction.MEMORY_SUMMARY) ?: chatConfig ?: return CompactionOutcome.SKIPPED_NOT_DUE
        if (!forceIgnoreIdleAndMinRounds) {
            val thresholdMs = HotSessionPolicy.idleThresholdMillis(chatConfig ?: memoryConfig)
            if (!HotSessionPolicy.isIdleEligible(conversation.lastMessageDate, nowMillis, thresholdMs)) return CompactionOutcome.SKIPPED_NOT_DUE
            val lastFailure = conversation.lastMemorySummaryFailureDate
            if (lastFailure != null && nowMillis >= lastFailure && (nowMillis - lastFailure) < FAILURE_COOLDOWN_MS) return CompactionOutcome.SKIPPED_NOT_DUE
        }

        val targetWindowCutoff = memoryService.shortTermWindowCutoffMillis(conversationUuid, settings.shortTermMemoryLength)
        if (targetWindowCutoff == null) {
            conversationRepo.clearWindowAnchorAndDraft(conversationUuid)
            return CompactionOutcome.COMPLETED
        }
        val allOutside = collectAllOutsideMessages(character.uuid, conversationUuid, conversation.lastSummarizedMessageDate, targetWindowCutoff)
        if (allOutside.isEmpty()) {
            conversationRepo.clearWindowAnchorAndDraft(conversationUuid)
            return CompactionOutcome.COMPLETED
        }
        val outsideRounds = MemoryService.countRounds(allOutside)
        if (!forceIgnoreIdleAndMinRounds && outsideRounds < settings.autoSummarizeInterval && conversation.compactionDraftNotes.isBlank()) {
            return CompactionOutcome.SKIPPED_NOT_DUE
        }

        val userName = userProfileDao.get()?.nickname.orEmpty()
        val hasValidDraft = conversation.compactionDraftNotes.isNotBlank() &&
            conversation.compactionDraftUntilMillis > (conversation.lastSummarizedMessageDate ?: Long.MIN_VALUE) &&
            conversation.compactionDraftUntilMillis < targetWindowCutoff
        val initialCursor = conversation.lastSummarizedMessageDate
        suspend fun cursorAdvancedExternally(): Boolean = conversationRepo.get(conversationUuid)?.let { it.lastSummarizedMessageDate != initialCursor } ?: true
        val abortWriteGate: (() -> Boolean)? = if (forceIgnoreIdleAndMinRounds) null else shouldYield
        var accumulatedNotes = ""
        var activePhase = CompactionPhase.IDLE
        fun emitPhase(next: CompactionPhase) { if (activePhase != next) { activePhase = next; onPhaseChange(next) } }

        return try {
            if (outsideRounds <= HotSessionPolicy.MAP_REDUCE_TRIGGER_ROUNDS && !hasValidDraft) {
                if (!forceIgnoreIdleAndMinRounds && shouldYield()) return CompactionOutcome.YIELDED
                emitPhase(CompactionPhase.COMMITTING)
                digestCoordinator.digestAndReconcile(
                    character, conversationUuid, allOutside, memoryConfig, settings, userName,
                    abortWriteIf = abortWriteGate,
                )
            } else {
                emitPhase(CompactionPhase.MAP_CHUNKING)
                accumulatedNotes = if (hasValidDraft) conversation.compactionDraftNotes else ""
                val remaining = if (hasValidDraft) allOutside.filter { it.timestamp > conversation.compactionDraftUntilMillis } else allOutside
                val windowBridge = HotSessionPolicy.extractWindowBridgeHead(
                    messageRepo.windowHeadOnlineMessages(conversationUuid, targetWindowCutoff, WINDOW_HEAD_FETCH_LIMIT),
                )
                val chunks = HotSessionPolicy.planMapReduceChunks(remaining)
                chunks.forEachIndexed { idx, chunk ->
                    if (!forceIgnoreIdleAndMinRounds && shouldYield()) return CompactionOutcome.YIELDED
                    val bridgeForChunk = if (idx == chunks.lastIndex) windowBridge else emptyList()
                    val notes = extractChunkNotes(character.name, userName, chunk, bridgeForChunk, memoryConfig)
                    if (cursorAdvancedExternally()) return CompactionOutcome.YIELDED
                    if (notes.isNotBlank()) accumulatedNotes = if (accumulatedNotes.isBlank()) notes else "$accumulatedNotes\n\n$notes"
                    digestCoordinator.reconcileChunk(character, conversationUuid, chunk.body, memoryConfig, userName)
                    if (accumulatedNotes.isNotBlank()) conversationRepo.updateCompactionDraft(conversationUuid, accumulatedNotes, chunk.untilTimestamp, targetWindowCutoff)
                    if (!forceIgnoreIdleAndMinRounds && shouldYield()) return CompactionOutcome.YIELDED
                }
                if ((!forceIgnoreIdleAndMinRounds && shouldYield()) || cursorAdvancedExternally()) return CompactionOutcome.YIELDED
                emitPhase(CompactionPhase.COMMITTING)
                digestCoordinator.digestAndReconcile(
                    character, conversationUuid, allOutside, memoryConfig, settings, userName,
                    preCondensedConversationText = accumulatedNotes.ifBlank { null }, skipReconcile = true, abortWriteIf = abortWriteGate,
                )
            }

            conversationRepo.recordMemorySummaryResult(conversationUuid, success = true, now = nowMillis)
            conversationRepo.clearWindowAnchorAndDraft(conversationUuid)
            // 摘要与锚点已原子落盘：立即解除 COMMITTING 相位，避免后续欠账分析期间阻塞用户发消息 1.5s。
            emitPhase(CompactionPhase.IDLE)
            Log.i(TAG, "闲时收口完成 conv=${conversationUuid.take(8)} rounds=$outsideRounds mapReduce=${accumulatedNotes.isNotBlank()}")

            if (!forceIgnoreIdleAndMinRounds && !shouldYield()) {
                runDeferredAnalysesIfDue(character, chatConfig, memoryConfig, settings, userName, accumulatedNotes, nowMillis, shouldYield)
            }
            CompactionOutcome.COMPLETED
        } catch (_: CompactionYieldedException) {
            CompactionOutcome.YIELDED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "闲时收口失败 conv=${conversationUuid.take(8)} err=${e.javaClass.simpleName}")
            conversationRepo.recordMemorySummaryResult(conversationUuid, success = false, now = nowMillis)
            CompactionOutcome.FAILED
        } finally {
            emitPhase(CompactionPhase.IDLE)
        }
    }

    private suspend fun collectAllOutsideMessages(characterUuid: String, currentConversationUuid: String, currentCursor: Long?, targetWindowCutoff: Long): List<MessageEntity> {
        val result = ArrayList<MessageEntity>()
        var cursor = currentCursor
        while (true) {
            val page = messageRepo.summarizableRange(currentConversationUuid, cursor, targetWindowCutoff, PAGE_LIMIT)
            if (page.isEmpty()) break
            val effective = (if (page.size == PAGE_LIMIT) MemoryService.dropTailTimestampTies(page, PAGE_LIMIT) else page).ifEmpty { page }
            result.addAll(effective)
            val nextCursor = effective.maxOf { it.timestamp }
            if (page.size < PAGE_LIMIT || (cursor != null && nextCursor <= cursor)) break
            cursor = nextCursor
        }
        for (other in conversationRepo.getByCharacter(characterUuid).filter { it.uuid != currentConversationUuid }) {
            val otherPage = messageRepo.summarizableRange(other.uuid, other.lastSummarizedMessageDate, targetWindowCutoff, PAGE_LIMIT)
            if (otherPage.isNotEmpty()) result.addAll(MemoryService.dropTailTimestampTies(otherPage, PAGE_LIMIT))
        }
        return result.sortedBy { it.timestamp }
    }

    private suspend fun extractChunkNotes(characterName: String, userName: String, chunk: HotSessionPolicy.CompactionChunk, windowBridge: List<MessageEntity>, config: ApiConfigValues): String {
        val safeChar = characterName.ifBlank { "角色" }
        val safeUser = userName.ifBlank { "用户" }
        val bodyText = MemoryService.formatMessages(chunk.body, safeUser, safeChar)
        if (bodyText.isBlank()) return ""
        val systemPrompt = MAP_CHUNK_SYSTEM_PROMPT.replace("{{char}}", safeChar).replace("{{user}}", safeUser)
        val sections = mutableListOf<String>()
        if (chunk.leadIn.isNotEmpty()) {
            MemoryService.formatMessages(chunk.leadIn, safeUser, safeChar).takeIf { it.isNotBlank() }?.let { sections += "【前情衔接（只读背景，勿重复记录）】\n$it" }
        }
        sections += "【本段待提炼对话】\n$bodyText"
        if (windowBridge.isNotEmpty()) {
            MemoryService.formatMessages(windowBridge, safeUser, safeChar).takeIf { it.isNotBlank() }?.let { sections += "【后续衔接（只读背景，勿重复记录）】\n$it" }
        }
        val messages = listOf(ChatMessageDto("system", systemPrompt), ChatMessageDto("user", sections.joinToString("\n\n")))
        for (attempt in 1..2) {
            var finishReason: String? = null
            val raw = contextLog.completion(
                source = LogSource.MEMORY_SUMMARY, characterName = characterName, config = config,
                messages = messages, temperature = MAP_CHUNK_TEMPERATURE, onFinishReason = { finishReason = it },
            )
            val candidate = MemoryService.strippingThinkingTags(raw).trim()
            if (!LlmClient.isLengthTruncated(finishReason) && candidate.isNotEmpty()) return candidate
            if (attempt < 2) delay(200)
        }
        throw MemorySummaryError.EmptyResponse
    }

    private suspend fun runDeferredAnalysesIfDue(
        character: CharacterEntity, chatConfig: ApiConfigValues?, memoryConfig: ApiConfigValues,
        settings: AppSettings, userName: String, accumulatedNotes: String, nowMillis: Long, shouldYield: () -> Boolean,
    ) {
        var ranRelationshipInThisCompaction = false
        if (settings.growthSystemEnabled && settings.structuredMemoryInterval > 0 && !shouldYield()) {
            try {
                val fresh = characterRepo.get(character.uuid)
                val meta = fresh?.let { StructuredMemoryMetadata.decode(it.structuredMemoryMetadataJSON) }
                if (meta != null && meta.roundsSinceLastExtraction >= AnalysisPacing.structuredInterval(meta.lastExtractionDate, settings.structuredMemoryInterval)) {
                    if (structuredCoordinator.extractAndPersist(character.uuid, memoryConfig, userName, extraContextNotes = accumulatedNotes)) {
                        NotificationTemplateWorker.enqueueForCharacter(appContext, character.uuid)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "闲时补跑结构化记忆失败: ${e.javaClass.simpleName}")
            }
        }
        if (settings.growthSystemEnabled && settings.growthAnalysisInterval > 0 && !shouldYield()) {
            try {
                val fresh = characterRepo.get(character.uuid)
                val meta = fresh?.growthMetadata
                val due = fresh != null && meta != null &&
                    meta.roundsSinceLastAnalysis >= AnalysisPacing.growthInterval(meta.totalAnalysisCount, settings.growthAnalysisInterval) &&
                    (meta.lastAnalysisDate == null || (nowMillis - meta.lastAnalysisDate) >= GROWTH_COOLDOWN_MS)
                if (due) {
                    val beforeQuality = fresh.relationshipQuality
                    val growthConfig = apiConfigRepo.resolveConfigValues(ApiFunction.GROWTH_ANALYSIS) ?: chatConfig ?: memoryConfig
                    val result = growthCoordinator.analyzeAndPersist(character.uuid, growthConfig, userName, settings)
                    if (settings.relationshipAutoAdvanceEnabled && !shouldYield()) {
                        val afterChar = characterRepo.get(character.uuid)
                        if (afterChar != null && RelationshipAnalysisTrigger.shouldChainRelationshipAnalysis(
                                result, beforeQuality, afterChar.relationshipQuality,
                                afterChar.relationshipMessageCount, afterChar.lastRelationshipAnalysisDate,
                            )
                        ) {
                            val relConfig = apiConfigRepo.resolveConfigValues(ApiFunction.RELATIONSHIP_ANALYSIS)
                            if (relConfig != null) {
                                relationshipCoordinator.analyzeAndPersist(character.uuid, relConfig, userName, "aiAutomatic")
                                ranRelationshipInThisCompaction = true
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "闲时补跑成长分析失败: ${e.javaClass.simpleName}")
            }
        }
        if (settings.relationshipAutoAdvanceEnabled && !ranRelationshipInThisCompaction && !shouldYield()) {
            try {
                val fresh = characterRepo.get(character.uuid)
                if (fresh != null && RelationshipAnalysisTrigger.shouldTriggerRelationshipFallback(
                        messageCount = fresh.relationshipMessageCount,
                        lastAnalysisDate = fresh.lastRelationshipAnalysisDate,
                        creationDate = fresh.creationDate,
                        now = nowMillis,
                    )
                ) {
                    val relConfig = apiConfigRepo.resolveConfigValues(ApiFunction.RELATIONSHIP_ANALYSIS)
                    if (relConfig != null) {
                        relationshipCoordinator.analyzeAndPersist(character.uuid, relConfig, userName, "aiAutomatic")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "闲时补跑保底关系评估失败: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        private const val TAG = "HotSessionCompaction"
        private const val PAGE_LIMIT = 500
        private const val WINDOW_HEAD_FETCH_LIMIT = 40
        private const val FAILURE_COOLDOWN_MS = 300_000L
        private const val GROWTH_COOLDOWN_MS = 3_600_000L
        internal const val MAP_CHUNK_TEMPERATURE = 0.2

        internal val MAP_CHUNK_SYSTEM_PROMPT: String = """
            你是{{char}}和{{user}}的长期记忆整理助手。现在需要把一段连续长聊的一个片段提炼为「高密度精简笔记」，供稍后一次性并入长期记忆使用。
            要求：
            1. 按时间顺序分条记录，每条带日期前缀（如 [YYYY-MM-DD]），禁止编造或脑补对话里没有的内容。
            2. 必须保留所有有长期价值的细节：具体日期/地点/人名/物品名、{{user}}的个人事实与偏好变化、双方约定与计划、重要情绪转折、新产生的称呼/内部梗/金句。
            3. 整段笔记严格控制在 450 字以内；纯日常琐碎闲聊（天气、外卖、通勤抱怨等无后续影响的随聊）直接跳过或合并成一句，不必逐轮核对记录。
            4. 若输入中出现【前情衔接】或【后续衔接】，它们仅供理解语境，不要重复记录衔接段里的内容，只提炼【本段待提炼对话】。
            5. 始终使用第三人称指名（写「{{char}}」和「{{user}}」），不要写「你/我」，不要输出任何开场白、解释或总结语。
        """.trimIndent()
    }
}
