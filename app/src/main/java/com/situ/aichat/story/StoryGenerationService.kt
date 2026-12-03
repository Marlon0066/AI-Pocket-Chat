package com.situ.aichat.story

import android.util.Log
import com.situ.aichat.data.local.dao.StoryArchiveVectorDao
import com.situ.aichat.data.local.entity.StoryChapterEntity
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.remote.llm.ApiConfigValues
import com.situ.aichat.data.remote.llm.ChatMessageDto
import com.situ.aichat.data.remote.llm.LlmClient
import com.situ.aichat.data.remote.llm.LlmRequestCapture
import com.situ.aichat.data.remote.llm.OpenRouterCacheControlMode
import com.situ.aichat.data.remote.llm.StreamToken
import com.situ.aichat.data.remote.llm.UsageDto
import com.situ.aichat.data.repository.ApiConfigRepository
import com.situ.aichat.data.repository.SettingsRepository
import com.situ.aichat.data.repository.StoryRepository
import com.situ.aichat.diagnostics.ContextLogService
import com.situ.aichat.diagnostics.LogSource
import com.situ.aichat.prompt.TokenEstimator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 故事章节生成服务 v2（故事重构卷一 §3.2–§3.5）：
 * - 唯一槽位 `ApiFunction.STORY_CREATION`（已移除废弃的 `STORY_STRUCTURING`）；
 * - 绝对静止 `messages[0]` 底座（含蓝灯常驻世界书）+ 周期内多轮纯正文热缓存回放 + 动态尾针（含动态世界书与本地向量 Top 3 往事回捞）；
 * - 方案 A 平时写 1 章严格只调 1 次大模型，满 N 章 / 超模型族充裕热窗上限 / 400 缩窗后才后台跑 1 次总档 + 各章索引整理；
 * - 彻底移除聊天参考注入、大纲/弧线/节拍、章末选项与章末快评注入；保留 4 参外部签名 100% 兼容既有阅读器与任务管理器。
 */
@Singleton
class StoryGenerationService @Inject constructor(
    private val llmClient: LlmClient,
    private val contextLog: ContextLogService,
    private val storyRepository: StoryRepository,
    private val archiveDao: StoryArchiveVectorDao,
    private val apiConfigRepository: ApiConfigRepository,
    private val storyCharacterDataCollector: StoryCharacterDataCollector,
    private val storyChapterMaterializer: StoryChapterMaterializer,
    private val storyWorldInfoService: StoryWorldInfoService,
    private val storyChapterVectorService: StoryChapterVectorService,
    private val storyArchiveCoordinator: StoryArchiveCoordinator,
    private val settingsRepository: SettingsRepository,
) {

    /** 创作配置：唯一槽位 `ApiFunction.STORY_CREATION`（未分配时自动回落活跃配置）。 */
    suspend fun creationConfig(): ApiConfigValues? =
        apiConfigRepository.resolveConfigValues(ApiFunction.STORY_CREATION)

    /**
     * 流式纯正文创作请求：带 `sessionKey` 与 `cacheControlMode`，按 ~150ms 节流经 [onPreview] 透传清洗后全文与原始字符数。
     */
    internal suspend fun requestCreationStream(
        messages: List<ChatMessageDto>,
        config: ApiConfigValues,
        temperature: Double,
        maxTokens: Int,
        sessionKey: String,
        cacheControlMode: OpenRouterCacheControlMode,
        onPreview: ((String, Int) -> Unit)? = null,
        onFinishReason: ((String?) -> Unit)? = null,
    ): String {
        val buffer = StringBuilder()
        var lastPreviewFlush = System.nanoTime()
        val requestCapture = LlmRequestCapture()
        val turnStart = System.currentTimeMillis()
        var usage: UsageDto? = null

        try {
            withContext(requestCapture) {
                llmClient.streamChat(
                    messages = messages,
                    config = config,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    onUsage = { usage = it },
                    onFinishReason = { onFinishReason?.invoke(it) },
                    sessionKey = sessionKey,
                    cacheControlMode = cacheControlMode,
                ).collect { token ->
                    if (token is StreamToken.Content) buffer.append(token.text)
                    if (onPreview != null) {
                        val now = System.nanoTime()
                        if (now - lastPreviewFlush >= PREVIEW_INTERVAL_NANOS) {
                            lastPreviewFlush = now
                            val cleaned = StoryTextCleaning.cleanContentThinkingTags(buffer.toString())
                            if (cleaned.isNotEmpty()) onPreview(cleaned, buffer.length)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            contextLog.recordError(LogSource.STORY_GENERATION, "", config.modelName, messages, e, capture = requestCapture)
            throw e
        }

        if (onPreview != null) {
            val cleaned = StoryTextCleaning.cleanContentThinkingTags(buffer.toString())
            if (cleaned.isNotEmpty()) onPreview(cleaned, buffer.length)
        }

        contextLog.recordSuccess(
            LogSource.STORY_GENERATION,
            "",
            config.modelName,
            messages,
            buffer.toString(),
            System.currentTimeMillis() - turnStart,
            usage,
            capture = requestCapture,
        )
        val cleaned = StoryTextCleaning.cleanContentThinkingTags(buffer.toString())
        Log.d(TAG, "创作输出：${cleaned.length} 字")
        if (cleaned.isBlank()) throw StoryGenerationError.EmptyResponse
        return cleaned
    }

    /**
     * 准备重写最新章：先 `joinMaintenance` 等后台整理完成并重读故事，若重写撞整十章自动整理则原子回滚
     * 《故事总档》与水位线（快照缺失时回退至 `chapterNumber - 1` 安全自愈），再交 [StoryChapterMaterializer.prepareRewrite]。
     */
    internal suspend fun prepareRewrite(
        story: StoryEntity,
        latestChapter: StoryChapterEntity,
        instruction: String?,
        nowMillis: Long,
    ) {
        storyArchiveCoordinator.joinMaintenance(story.id)
        val fresh = storyRepository.getStory(story.id) ?: story
        // 先完成删章与重写态落库，成功后再回滚总档与消费内存快照，避免落库异常导致快照/总档提前丢失
        storyChapterMaterializer.prepareRewrite(fresh, latestChapter, instruction, nowMillis)
        val snapshot = storyArchiveCoordinator.popRollbackSnapshotForChapter(fresh.id, latestChapter.chapterNumber)
        if (snapshot != null) {
            archiveDao.updateMasterArchive(fresh.id, snapshot.previousArchive, snapshot.previousWatermark)
        } else if (fresh.lastArchiveChapter >= latestChapter.chapterNumber) {
            archiveDao.rollbackArchiveWatermark(fresh.id, (latestChapter.chapterNumber - 1).coerceAtLeast(0))
        }
    }

    /** 手动续写故事（已完结开续篇清 `finalEndingType`，行为保持不变）。 */
    internal suspend fun continueStory(story: StoryEntity, nowMillis: Long) {
        val newStatus = StoryGenerationPolicy.decideContinue(story.status)
        StoryStateTransitions.check(story.status, newStatus, "StoryGenerationService.continueStory")
        val nextFinalEndingType = if (story.status == StoryStatus.COMPLETED) null else story.finalEndingType
        storyRepository.updateContinueState(
            id = story.id,
            status = newStatus,
            maxChapters = story.maxChapters,
            autoExtendCount = story.autoExtendCount,
            finalEndingType = nextFinalEndingType,
            updatedAt = nowMillis,
        )
        Log.d(TAG, "续写故事：${story.status} → $newStatus")
    }

    /**
     * 重开故事：全量继承作者创作设定（含 `archiveIntervalOverride`），重置全部叙事进度
     * （含 `storyMasterArchive = null`、`lastArchiveChapter = 0`、`pendingRewriteDraftJson = null`），标题幂等加「·重开」。
     */
    internal suspend fun restartStory(story: StoryEntity, nowMillis: Long): StoryEntity {
        val restartTitle = if (story.title.endsWith(RESTART_SUFFIX)) story.title else "${story.title}$RESTART_SUFFIX"
        val copy = story.copy(
            id = UUID.randomUUID().toString(),
            title = restartTitle,
            status = StoryStatus.SERIALIZING,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            autoExtendCount = 0,
            storySummary = null,
            currentArc = null,
            characterStates = null,
            openThreads = null,
            storyBible = null,
            lastCompressedAtChapter = null,
            lastBibleCompressedAtChapter = null,
            storyOutline = null,
            pendingChapterBeats = null,
            pendingBeatsUserEdited = false,
            currentArcStartChapter = null,
            arcHistory = null,
            finaleEndingType = null,
            finaleEndingDetail = null,
            intimacyLedger = null,
            sceneState = null,
            sceneLedger = null,
            requestedEndingType = null,
            requestedEndingDetail = null,
            rewriteInstruction = null,
            pendingRewriteDraftJson = null,
            finalEndingType = null,
            cachedChapterCount = 0,
            cachedLatestChapterNumber = null,
            cachedLatestChapterTitle = null,
            cachedLatestChapterCreatedAt = null,
            cachedHasPendingChoice = false,
            storyMasterArchive = null,
            lastArchiveChapter = 0,
        )
        storyRepository.insertStory(copy)

        val roleCopies = storyRepository.getRoles(story.id).map { role ->
            StoryCharacterRoleEntity(
                storyId = copy.id,
                roleName = role.roleName,
                roleType = role.roleType,
                roleDescription = role.roleDescription,
                isUserRole = role.isUserRole,
                characterId = role.characterId,
                intimatePersona = role.intimatePersona,
            )
        }
        if (roleCopies.isNotEmpty()) storyRepository.insertRoles(roleCopies)
        Log.d(TAG, "重开故事：${story.id.take(8)} → ${copy.id.take(8)}（${roleCopies.size} 角色）")
        return copy
    }

    /** 生成第 1 章（场景 1：2 条消息 `[S, U]`，4 参签名与既有任务管理器 100% 兼容）。 */
    internal suspend fun generateFirstChapter(
        story: StoryEntity,
        nowMillis: Long,
        onPreview: ((String, Int) -> Unit)? = null,
        onPhase: ((StoryGenPhase) -> Unit)? = null,
    ): StoryChapterEntity {
        storyArchiveCoordinator.joinMaintenance(story.id)
        val fresh = storyRepository.getStory(story.id) ?: story
        val config = creationConfig() ?: throw StoryGenerationError.NoApiConfig
        val settings = settingsRepository.appSettings.first()
        val sortedRoles = sortedStoryRoles(storyRepository.getRoles(fresh.id))
        val characterData = storyCharacterDataCollector.collectCharacterData(sortedRoles, nowMillis)
        val voiceProfiles = StoryVoiceBibleBuilder.buildVoiceProfiles(
            sortedRoles,
            storyCharacterDataCollector.collectVoiceCharacterData(sortedRoles),
        )
        val (spectrum, quality) = storyCharacterDataCollector.collectProtagonistDynamicState(sortedRoles)
        val worldInfoSplit = storyWorldInfoService.buildSplitWorldInfo(fresh, sortedRoles, latestChapter = null, userDirection = null)

        val staticBase = StoryStaticBaseBuilder.build(
            story = fresh,
            sortedRoles = sortedRoles,
            characterData = characterData,
            voiceProfiles = voiceProfiles,
            staticWorldInfo = worldInfoSplit.staticConstant,
            globalBannedExpressions = settings.storyBannedExpressions,
            globalSceneBeats = settings.storySceneBeats,
            globalTasteProfile = settings.storyTasteProfile,
        )
        val tailPrompt = StoryTailDirectiveBuilder.buildFirstChapterTail(
            story = fresh,
            openingDirection = null,
            protagonistSpectrum = spectrum,
            protagonistQuality = quality,
            dynamicWorldInfo = worldInfoSplit.dynamicTriggered,
            rewriteInstruction = fresh.rewriteInstruction,
        )
        val messages = StoryPromptAssembler.assembleCreationMessages(staticBase, fresh, emptyList(), tailPrompt)
        val maxTokens = StoryContextBudgetPolicy.creationMaxTokens(
            chapterLength = fresh.chapterLengthPreference,
            isThinkingModel = config.isThinkingModel,
            userMaxOutputLength = config.maxOutputLength,
        )
        val cacheMode = StoryContextBudgetPolicy.resolveOpenRouterCacheMode(
            config = config,
            ttlSetting = settings.storyClaudeCacheTtl,
            lastChapterCreatedAt = fresh.cachedLatestChapterCreatedAt,
            nowMillis = nowMillis,
        )
        return generateChapterV2(
            story = fresh,
            chapterNumber = 1,
            staticBase = staticBase,
            hotWindowChapters = emptyList(),
            tailUserPrompt = tailPrompt,
            messages = messages,
            maxTokens = maxTokens,
            temperature = settings.sanitizedStoryCreationTemperature,
            cacheControlMode = cacheMode,
            creationConfig = config,
            nowMillis = nowMillis,
            onPreview = onPreview,
            onPhase = onPhase,
        )
    }

    /** 生成第 N 章（场景 2/3/4/5：热窗回放 + 冻结总档桥 + 双层世界书 + 本地向量 Top 3 往事回捞）。 */
    internal suspend fun generateNextChapter(
        story: StoryEntity,
        nowMillis: Long,
        onPreview: ((String, Int) -> Unit)? = null,
        onPhase: ((StoryGenPhase) -> Unit)? = null,
    ): StoryChapterEntity {
        storyArchiveCoordinator.joinMaintenance(story.id)
        val fresh = storyRepository.getStory(story.id) ?: story
        val config = creationConfig() ?: throw StoryGenerationError.NoApiConfig
        val settings = settingsRepository.appSettings.first()
        val chapterNumber = (fresh.cachedLatestChapterNumber ?: 0) + 1
        val sortedRoles = sortedStoryRoles(storyRepository.getRoles(fresh.id))
        val characterData = storyCharacterDataCollector.collectCharacterData(sortedRoles, nowMillis)
        val voiceProfiles = StoryVoiceBibleBuilder.buildVoiceProfiles(
            sortedRoles,
            storyCharacterDataCollector.collectVoiceCharacterData(sortedRoles),
        )

        val hotWindowStart = if (fresh.lastArchiveChapter > 0) fresh.lastArchiveChapter else 1
        val hotWindowChapters = archiveDao.getHotWindowChapters(fresh.id, hotWindowStart)
        val latestChapter = hotWindowChapters.lastOrNull() ?: storyRepository.getLatestChapter(fresh.id)
        val userDirection = StoryChoiceClassifier.freeformDirective(latestChapter)
            ?: StoryChoiceClassifier.presetChoiceForRecap(latestChapter)
        val worldInfoSplit = storyWorldInfoService.buildSplitWorldInfo(fresh, sortedRoles, latestChapter, userDirection)
        val latestTail = latestChapter?.let { StoryTextSanitizer.sanitize(it.content).takeLast(StoryChapterVectorService.RECALL_TAIL_CHARS) }
        val vectorHits = storyChapterVectorService.recallOutsideHotWindow(
            storyId = fresh.id,
            hotWindowStartChapter = hotWindowStart,
            userDirection = userDirection,
            latestChapterTail = latestTail,
            thresholdPercent = settings.vectorSearchThreshold,
        )

        val staticBase = StoryStaticBaseBuilder.build(
            story = fresh,
            sortedRoles = sortedRoles,
            characterData = characterData,
            voiceProfiles = voiceProfiles,
            staticWorldInfo = worldInfoSplit.staticConstant,
            globalBannedExpressions = settings.storyBannedExpressions,
            globalSceneBeats = settings.storySceneBeats,
            globalTasteProfile = settings.storyTasteProfile,
        )
        val tailPrompt = StoryTailDirectiveBuilder.buildNextChapterTail(
            story = fresh,
            chapterNumber = chapterNumber,
            userDirection = userDirection,
            dynamicWorldInfo = worldInfoSplit.dynamicTriggered,
            vectorHits = vectorHits,
            rewriteInstruction = fresh.rewriteInstruction,
        )
        val messages = StoryPromptAssembler.assembleCreationMessages(staticBase, fresh, hotWindowChapters, tailPrompt)
        val effectiveLength = StoryGenerationPolicy.effectiveChapterLength(fresh.chapterLengthPreference, fresh.requestedEndingType)
        val maxTokens = StoryContextBudgetPolicy.creationMaxTokens(
            chapterLength = effectiveLength,
            isThinkingModel = config.isThinkingModel,
            userMaxOutputLength = config.maxOutputLength,
        )
        val cacheMode = StoryContextBudgetPolicy.resolveOpenRouterCacheMode(
            config = config,
            ttlSetting = settings.storyClaudeCacheTtl,
            lastChapterCreatedAt = fresh.cachedLatestChapterCreatedAt,
            nowMillis = nowMillis,
        )
        return generateChapterV2(
            story = fresh,
            chapterNumber = chapterNumber,
            staticBase = staticBase,
            hotWindowChapters = hotWindowChapters,
            tailUserPrompt = tailPrompt,
            messages = messages,
            maxTokens = maxTokens,
            temperature = settings.sanitizedStoryCreationTemperature,
            cacheControlMode = cacheMode,
            creationConfig = config,
            nowMillis = nowMillis,
            onPreview = onPreview,
            onPhase = onPhase,
        )
    }

    /** v2 单章主生成管线：流式创作 → HTTP 400 半窗缩窗自愈 → 拒答闸 → 场景 6 热前缀续写 → 纯正文落库 → 方案 A 后台调度。 */
    @Suppress("LongParameterList")
    internal suspend fun generateChapterV2(
        story: StoryEntity,
        chapterNumber: Int,
        staticBase: String,
        hotWindowChapters: List<StoryChapterEntity>,
        tailUserPrompt: String,
        messages: List<ChatMessageDto>,
        maxTokens: Int,
        temperature: Double,
        cacheControlMode: OpenRouterCacheControlMode,
        creationConfig: ApiConfigValues,
        nowMillis: Long,
        onPreview: ((String, Int) -> Unit)? = null,
        onPhase: ((StoryGenPhase) -> Unit)? = null,
    ): StoryChapterEntity {
        val sessionKey = StoryContextBudgetPolicy.sessionKey(story.id)
        val startNanos = System.nanoTime()
        Log.d(TAG, "故事创作 v2：story=${story.id.take(8)} ch=$chapterNumber model=${creationConfig.modelName} msgs=${messages.size}")

        try {
            var activeMessages = messages
            var forcedArchiveAfterOverflow = false
            var creationFinishReason: String? = null

            val rawOutput = try {
                requestCreationStream(
                    messages = activeMessages,
                    config = creationConfig,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    sessionKey = sessionKey,
                    cacheControlMode = cacheControlMode,
                    onPreview = onPreview,
                    onFinishReason = { creationFinishReason = it },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (hotWindowChapters.size > 1 && StoryContextBudgetPolicy.isContextOverflowError(e)) {
                    val failedTokens = StoryContextBudgetPolicy.estimateMessagesTokens(activeMessages)
                    val targetBudget = StoryContextBudgetPolicy.shrunkOverflowBudget(failedTokens)
                    Log.w(TAG, "故事(${story.id.take(8)}) 遇上下文超长错，半窗缩窗重发 1 次（est=$failedTokens → target=$targetBudget）")
                    activeMessages = StoryPromptAssembler.assembleShrunkForOverflow(
                        staticBase = staticBase,
                        story = story,
                        hotWindowChapters = hotWindowChapters,
                        tailUserPrompt = tailUserPrompt,
                        targetBudgetTokens = targetBudget,
                    )
                    forcedArchiveAfterOverflow = true
                    creationFinishReason = null
                    requestCreationStream(
                        messages = activeMessages,
                        config = creationConfig,
                        temperature = temperature,
                        maxTokens = maxTokens,
                        sessionKey = sessionKey,
                        cacheControlMode = cacheControlMode,
                        onPreview = onPreview,
                        onFinishReason = { creationFinishReason = it },
                    )
                } else {
                    throw e
                }
            }

            if (StoryRefusalDetector.isLikelyRefusal(rawOutput)) {
                Log.w(TAG, "疑似拒答输出（${rawOutput.length} 字），不落库走失败路 story=${story.id.take(8)}")
                throw StoryGenerationError.RefusalDetected
            }

            onPhase?.invoke(StoryGenPhase.FINALIZING)
            var parsed = StoryStreamTitleParser.finalizeTitleAndBody(rawOutput, chapterNumber)

            // 场景 6：输出撞限截断或句末断句 → 热前缀多轮流式续写（最多 1 次；失败保首段正文落库）
            if (LlmClient.isLengthTruncated(creationFinishReason) || StoryTextCleaning.isContentTruncated(parsed.body)) {
                val contMessages = StoryPromptAssembler.assembleContinuationMessages(activeMessages, rawOutput)
                val continuation = try {
                    requestCreationStream(
                        messages = contMessages,
                        config = creationConfig,
                        temperature = temperature,
                        maxTokens = maxTokens,
                        sessionKey = sessionKey,
                        cacheControlMode = cacheControlMode,
                        onPreview = null,
                        onFinishReason = null,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "热前缀续写失败，保留首段正文落库 story=${story.id.take(8)} err=${e.javaClass.simpleName}")
                    ""
                }
                if (continuation.isNotBlank()) {
                    parsed = StoryStreamTitleParser.finalizeTitleAndBody(rawOutput + continuation, chapterNumber)
                }
            }

            val chapter = storyChapterMaterializer.materializePureProseChapter(
                rawTitle = parsed.title,
                rawBody = parsed.body,
                sentUserPrompt = tailUserPrompt,
                chapterNumber = chapterNumber,
                story = story,
                nowMillis = nowMillis,
            )
            onPhase?.invoke(StoryGenPhase.ARCHIVING)

            Log.d(TAG, "章节生成成功：story=${story.id.take(8)} ch=$chapterNumber 耗时 ${(System.nanoTime() - startNanos) / 1_000_000_000.0}s")

            // 方案 A 后台单轨调度：平时第 1..N-1 章空过 0 LLM 调用；满 N 章 / 超软上限 / 400 缩窗后才后台整理
            val hotWindowTokens = StoryContextBudgetPolicy.estimateMessagesTokens(activeMessages) +
                TokenEstimator.estimate(chapter.content)
            storyArchiveCoordinator.scheduleAfterChapter(
                story = story,
                currentChapter = chapterNumber,
                hotWindowTokens = hotWindowTokens,
                forceArchiveNow = forcedArchiveAfterOverflow,
                creationConfigProvider = this::creationConfig,
            )
            return chapter
        } catch (e: Exception) {
            Log.e(TAG, "章节生成失败：story=${story.id.take(8)} ch=$chapterNumber", e)
            throw e
        }
    }

    private companion object {
        const val TAG = "StoryGeneration"
        const val RESTART_SUFFIX = "·重开"
        const val PREVIEW_INTERVAL_NANOS = 150_000_000L
    }
}
