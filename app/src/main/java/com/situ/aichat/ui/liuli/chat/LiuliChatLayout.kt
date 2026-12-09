package com.situ.aichat.ui.liuli.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.data.local.entity.ConversationEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.data.model.affectField
import com.situ.aichat.prompt.growth.AffectMoodBridge
import com.situ.aichat.prompt.growth.AffectMoodTone
import com.situ.aichat.ui.chat.ChatImeMotionState
import com.situ.aichat.ui.chat.MessagePreviewText
import com.situ.aichat.ui.chat.ChatViewModel
import com.situ.aichat.ui.chat.ChatWallpaper
import com.situ.aichat.ui.chat.LocalBubbleStampTone
import com.situ.aichat.ui.chat.ChatWorldPill
import com.situ.aichat.ui.chat.TypingSlot
import com.situ.aichat.ui.chat.buildChatRenderItems
import com.situ.aichat.ui.chat.rememberChatImeMotionState
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.liuli.glass.ProvideLiuliGlassMotion
import com.situ.aichat.ui.offline.OfflineBackgroundView
import com.situ.aichat.ui.offline.OfflineModeView
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * 琉璃聊天屏布局（图纸 2026-09-05 卷二A §3.1 通路图）：
 * [LiuliGlassHost] `content` = 背景（柔光底 / 壁纸）+ 见面舞台 + 列表区 + 面板区；`overlay` = 顶部模糊带 / 顶栏 / 世界胶囊
 * / 回底钮 / 输入区（玻璃片必须在 overlay，否则取景取到自己·琉璃 2.0 卷一 `LiuliGlassHost` KDoc）。
 *
 * **C1 过渡态**：列表区暂借暖陶 `ChatMessageList`、输入区暂借 `ChatBottomBar`（图纸 §8 明写「本 chunk 内临时」），
 * C2 / C3 分别替换成 `LiuliChatList` / `LiuliInputBar`。
 */
@Composable
internal fun LiuliChatLayout(
    viewModel: ChatViewModel,
    session: LiuliChatSession,
    conversation: ConversationEntity?,
    character: CharacterEntity?,
    messages: List<MessageEntity>,
    typingSlot: TypingSlot?,
    worldPill: ChatWorldPill?,
    scheduleStatus: String?,
    chatWallpaper: ChatWallpaper?,
    chatWallpaperPath: String?,
    wallpaperPeeked: Boolean,
    voiceSetupNeeded: Boolean,
    reduceMotion: Boolean,
    canStartCall: Boolean,
    onStartCall: () -> Unit,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenPromises: (String) -> Unit = {},
    onOpenStickerManagement: () -> Unit,
    onOpenWorldAt: (String) -> Unit,
    pet: CharacterPetEntity? = null,
    onOpenPet: (() -> Unit)? = null,
    entrySettled: Boolean = true,
) {
    val characterName = character?.name?.takeIf { it.isNotBlank() }
        ?: conversation?.title?.takeIf { it.isNotBlank() }
        ?: viewModel.initialHeaderName
    val avatarPath = character?.avatarPath ?: if (character == null) viewModel.initialHeaderAvatarPath else null
    // B2 照抄：会话与角色都未就绪 = 加载中（conversation 非空即可判定）。
    val headerLoading = conversation == null && character == null
    val characterUuid = conversation?.characterUuid
    val offlineChrome = conversation?.isInOfflineMode == true
    val moodEmoji = conversation?.moodEmoji.orEmpty()
    val tones = liuliChatChromeTones(AppTheme.colors.isDark, chatWallpaper, offlineChrome) // 卷三 §0.2-8：玻璃件深浅 / 加厚
    val stampTone = liuliBubbleStampTone(chatWallpaper) // 卷四 §0.2-7

    val messagesLoaded by viewModel.messagesLoaded.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    // 审计 P3 照抄：播放态只持句柄不整读——progress 以 lambda 下传。
    val playbackState = viewModel.playbackState.collectAsStateWithLifecycle()
    val playingVoiceId by remember {
        derivedStateOf { playbackState.value.let { if (it.isPlaying) it.playingId else null } }
    }
    val voiceProgressProvider = remember { { playbackState.value.progress } }

    // A-6：副标「此刻」与情绪场色族共享单一 60 秒心跳协程（VM 零改 / 数据零新增）。
    var minuteTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L); minuteTick++ } }
    val innerStateLine = rememberLiuliInnerStateLine(
        character = character,
        userNickname = userProfile?.nickname,
        growthEnabled = appSettings.growthSystemEnabled,
        minuteTick = minuteTick,
    )
    val affectTone = rememberLiuliAffectTone(
        character = character,
        growthEnabled = appSettings.growthSystemEnabled,
        minuteTick = minuteTick,
    )
    val userName = userProfile?.nickname.orEmpty()
    val userAvatarPath = userProfile?.avatarPath

    // B1 照抄：渲染列表 = Room 消息流 + 打字占位槽合并（同 key 原地变身的承重点）。
    val renderItems = remember(messages, typingSlot) {
        buildChatRenderItems(messages, typingSlot, System.currentTimeMillis())
    }
    val listItems = remember(renderItems) { renderItems.asReversed() }

    // 排版几何（§4.7）：列表区自窗口顶起（edge-to-edge）→ 顶留白要含状态栏 inset；底留白另加导航栏 inset。
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasWorldPill = worldPill != null && !offlineChrome
    // 图纸 2026-11-29 §3.2：零重排 GPU 输入法动画句柄（组合期绝不读 ime，零 ExcludeInsets 分配）。
    val density = LocalDensity.current
    val imeMotion = rememberChatImeMotionState(session.listState)
    val imeAboveNavPx: () -> Int = remember(imeMotion, density) { { imeMotion.imeAboveNavPx(density) } }
    // 复核 R1 🔴-1：输入区是 overlay 浮件，不占列表区高度——它长高（引用条 / 日历卡 / 草稿条 / 多行输入）时
    // 列表底留白、回底钮、snackbar 必须一起让位，否则盖住最新一条气泡。实测高（不含导航栏）经 onSizeChanged 回流，
    // 首帧初值按子件各自取整求和（460dpi 下 44dp+12dp = 127+35 = 162px，避免合成 56dp=161px 的 1px 抖动）。
    var inputOverlayHeightPx by remember {
        mutableIntStateOf(with(density) { LiuliChatGeometry.inputPieceSize.roundToPx() + LiuliChatGeometry.inputBottom.roundToPx() })
    }
    val inputOverlayHeight = with(density) { inputOverlayHeightPx.toDp() }
    val listBottomPadding = LiuliChatGeometry.listBottomPadding(inputOverlayHeight) + navBarBottom
    val topChromeClearancePx = with(density) { LiuliChatGeometry.chromeBottom(statusBarTop, hasWorldPill).roundToPx() }

    Box(Modifier.fillMaxSize()) {
        ChatImeGlassMotionHost(imeMotion) {
        LiuliGlassHost(
            modifier = Modifier.fillMaxSize(),
            state = session.glassHost,
            content = {
                if (!offlineChrome) {
                    LiuliChatBackground(
                        moodEmoji = moodEmoji,
                        sendTurn = session.sendTurn,
                        wallpaper = chatWallpaper,
                        peeked = wallpaperPeeked,
                        modifier = Modifier.fillMaxSize(),
                        affectTone = affectTone,
                        moodReady = character != null || (conversation != null && (!appSettings.growthSystemEnabled || entrySettled)),
                    )
                }
                // 卷三 V1 照抄：旗标翻 false 后幕布多活 450ms（delay 250）渐掀；进入方向 None。
                AnimatedVisibility(
                    visible = offlineChrome,
                    enter = EnterTransition.None,
                    exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(450, delayMillis = 250, easing = AppMotion.EaseOut)),
                ) {
                    OfflineBackgroundView(
                        backgroundStyle = appSettings.offlineBackgroundStyleRaw,
                        particleStyle = appSettings.offlineParticleStyleRaw,
                        backgroundColor = appSettings.offlineBackgroundColor,
                        themeColorHex = character?.offlineThemeColorHex,
                        chatWallpaperPath = chatWallpaperPath,
                    )
                }
                // 图纸 2026-11-29 §3.2：撤掉逐帧改约束的 windowInsetsPadding(ime.exclude(nav))，
                // 列表由 ChatImeMotionState 以冻结 settledIme + graphicsLayer.translationY 零重排跟随键盘。
                Box(Modifier.fillMaxSize()) {
                        // 审计 Y1 照抄：读屏播报节点（1dp 视觉无感）。
                        if (!offlineChrome) {
                            val latestAssistant = messages.lastOrNull { it.roleRaw == "assistant" }
                            val announce = if (typingSlot != null) {
                                stringResource(R.string.a11y_ai_typing, characterName)
                            } else {
                                latestAssistant?.let {
                                    stringResource(R.string.a11y_ai_replied, characterName, MessagePreviewText.forMessage(it))
                                } ?: ""
                            }
                            Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = announce })
                        }
                        AnimatedContent(
                            targetState = offlineChrome,
                            transitionSpec = {
                                if (initialState && !targetState && !reduceMotion) {
                                    val curtainFall = fadeOut(tween(350, easing = AppMotion.EaseOut)) +
                                        scaleOut(targetScale = 0.98f, animationSpec = tween(350, easing = AppMotion.EaseOut))
                                    fadeIn(tween(450, delayMillis = 250, easing = AppMotion.EaseOut)) togetherWith curtainFall
                                } else {
                                    EnterTransition.None togetherWith ExitTransition.None
                                }.using(SizeTransform(clip = false))
                            },
                            label = "liuliOfflineExitTransition",
                        ) { inOffline ->
                            if (inOffline) {
                                val offlineMessages by viewModel.offlineSessionMessages.collectAsStateWithLifecycle()
                                val settledImeDp = with(density) { imeMotion.settledImePxState.value.toDp() }
                                OfflineModeView(
                                    offlineMessages = offlineMessages,
                                    isWaitingForContent = typingSlot != null || isSending,
                                    characterName = characterName,
                                    characterAvatarPath = avatarPath,
                                    userName = userName,
                                    userAvatarPath = userAvatarPath,
                                    themeColorHex = character?.offlineThemeColorHex,
                                    chatWallpaperPath = chatWallpaperPath,
                                    entryAnimationsEnabled = true,
                                    playingVoiceId = playingVoiceId,
                                    voiceProgress = voiceProgressProvider,
                                    onVoiceToggle = { viewModel.toggleVoicePlayback(it) },
                                    onEndMeeting = { viewModel.exitOfflineMode() },
                                    onContinueMeeting = { viewModel.continueOfflineMeeting(it) },
                                    modifier = Modifier.fillMaxSize(),
                                    chromeInsets = LiuliChatGeometry.offlineTheaterChromeInsets(
                                        statusBarTop,
                                        inputOverlayHeight,
                                        navBarBottom + settledImeDp,
                                    ),
                                )
                            } else if (messagesLoaded && messages.isEmpty() && typingSlot == null) {
                                val settledImeDp = with(density) { imeMotion.settledImePxState.value.toDp() }
                                LiuliEmptyHint(
                                    characterName = characterName,
                                    avatarPath = avatarPath,
                                    persona = character?.personalityDescription.orEmpty(),
                                    // 心情圈与顶栏同源（同源 affectTone + fallback moodEmoji·A-18）。
                                    moodEmoji = moodEmoji,
                                    onStarter = { viewModel.send(it) },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = LiuliChatGeometry.listHorizontal)
                                        .padding(bottom = settledImeDp),
                                    affectTone = affectTone,
                                )
                            } else {
                                val hasStickerMessages = remember(messages) {
                                    messages.any { com.situ.aichat.sticker.StickerTagParser.containsStickerTag(it.content) }
                                }
                                val customStickers by if (hasStickerMessages) {
                                    viewModel.customStickers.collectAsStateWithLifecycle()
                                } else {
                                    remember { androidx.compose.runtime.mutableStateOf(emptyList()) }
                                }
                                CompositionLocalProvider(LocalBubbleStampTone provides stampTone) {
                                    LiuliChatList(
                                        listState = session.listState,
                                        listItems = listItems,
                                        messages = messages,
                                        dismissKeyboardOnDrag = session.dismissKeyboardOnDrag,
                                        playingVoiceId = playingVoiceId,
                                        voiceProgress = voiceProgressProvider,
                                        reduceMotion = reduceMotion,
                                        emotionAnimationEnabled = false,
                                        animateArrivalsSinceMillis = session.animateArrivalsSinceMillis,
                                        entryScalePlayed = session.entryScalePlayed,
                                        emotionPlayed = session.emotionPlayed,
                                        emotionHiddenIntervals = session.emotionHiddenIntervals,
                                        actions = session.actions,
                                        userScrollEnabled = !session.immersiveMenu.isOpen,
                                        deleteArm = session.deleteArm,
                                        sendFlight = session.sendFlight,
                                        reaction = session.reaction,
                                        fold = session.fold,
                                        characterName = characterName,
                                        avatarPath = avatarPath,
                                        userName = userName,
                                        userAvatarPath = userAvatarPath,
                                        customStickers = customStickers,
                                        isSending = isSending,
                                        contentTopPadding = LiuliChatGeometry.listTopPadding(statusBarTop, hasWorldPill),
                                        contentBottomPadding = listBottomPadding,
                                        voiceSetupNeeded = voiceSetupNeeded,
                                        imeMotion = imeMotion,
                                        pet = pet,
                                        onOpenPet = onOpenPet,
                                    )
                                }
                            }
                        }
                        // 横幅族 + 日期胶囊：细粒度订阅拆壳（图纸 2026-11-29 §2.1），隔离 6 条非列表流。
                        LiuliChatTopBannersHost(
                            viewModel = viewModel,
                            session = session,
                            listItems = listItems,
                            characterName = characterName,
                            characterUuid = character?.uuid,
                            statusBarTop = statusBarTop,
                            hasWorldPill = hasWorldPill,
                            reduceMotion = reduceMotion,
                            onOpenPromises = onOpenPromises,
                            entrySettled = entrySettled,
                        )
                }
            },
            overlay = {
                LiuliChromeTone(tones.topDark, tones.thick) {
                    LiuliChatScrollEdge(statusBarTop)
                    Column(
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(LiuliChatGeometry.worldPillTop),
                    ) {
                        LiuliChatTopBar(
                            characterName = characterName,
                            loading = headerLoading,
                            avatarPath = avatarPath,
                            innerStateLine = innerStateLine,
                            scheduleStatus = scheduleStatus,
                            moodEmoji = moodEmoji,
                            moodText = conversation?.moodText.orEmpty(),
                            isInOfflineMode = offlineChrome,
                            characterUuid = characterUuid,
                            onBack = onBack,
                            onOpenProfile = onOpenProfile,
                            onEndMeeting = { viewModel.exitOfflineMode() },
                            canStartCall = canStartCall,
                            onStartCall = onStartCall,
                            affectTone = affectTone,
                        )
                        LiuliWorldPill(
                            pill = worldPill,
                            offline = offlineChrome,
                            onOpenWorldAt = onOpenWorldAt,
                        )
                    }
                }
                // 声明序即层级（图纸 2026-11-29 §4.1）：回底钮 → 外部点击遮罩 → 输入栏 → 悬浮小窗（小窗永在最顶）。
                LiuliChromeTone(tones.bottomDark, tones.thick) {
                    LiuliScrollToBottom(
                        visible = session.showScrollDown,
                        reduceMotion = reduceMotion,
                        // 底缘 = 输入区实测顶 + 12dp（与列表底留白同一个数·见该件 KDoc）。
                        bottomPadding = listBottomPadding,
                        liftPx = imeAboveNavPx,
                        onClick = { if (listItems.isNotEmpty()) session.scrollCoordinator.stickToBottom(animate = !reduceMotion) },
                    )
                    LiuliChatInputOverlayHost(
                        viewModel = viewModel,
                        session = session,
                        character = character,
                        characterName = characterName,
                        appSettings = appSettings,
                        offlineChrome = offlineChrome,
                        playingVoiceId = playingVoiceId,
                        reduceMotion = reduceMotion,
                        inputOverlayHeight = inputOverlayHeight,
                        navBarBottom = navBarBottom,
                        topChromeClearancePx = topChromeClearancePx,
                        imeAboveNavPx = imeAboveNavPx,
                        onInputOverlayHeightChanged = { inputOverlayHeightPx = it },
                    )
                }
            },
        )
        }

        CompositionLocalProvider(
            com.situ.aichat.ui.liuli.glass.LocalLiuliWindowGlassSource provides session.glassHost, // 卷三 O-1
            LocalBubbleStampTone provides stampTone, // 卷四：飞入覆盖层的时间戳读它
        ) {
            LiuliChatBorrowedOverlays(
                viewModel = viewModel,
                session = session,
                character = character,
                characterName = characterName,
                userName = userName,
                userAvatarPath = userAvatarPath,
                avatarPath = avatarPath,
                appSettings = appSettings,
                chatWallpaperPath = chatWallpaperPath,
                onOpenStickerManagement = onOpenStickerManagement,
                inputOverlayHeight = inputOverlayHeight,
                inputRegionPx = imeAboveNavPx,
                reduceMotion = reduceMotion,
                tones = tones,
            )
        }
    }
}

/** 隔离 imeMotion.isAnimatingState.value 读取，避免键盘升降触发整棵 LiuliChatLayout 重组。 */
@Composable
private fun ChatImeGlassMotionHost(
    imeMotion: ChatImeMotionState,
    content: @Composable () -> Unit,
) {
    ProvideLiuliGlassMotion(inMotion = imeMotion.isAnimatingState.value, content = content)
}

/** 琉璃心情环/柔光背景的实时情绪场色族（纯派生·与 rememberLiuliInnerStateLine 共享外层 60s 心跳，VM 零改）。 */
@Composable
private fun rememberLiuliAffectTone(
    character: CharacterEntity?,
    growthEnabled: Boolean,
    minuteTick: Int,
): AffectMoodTone? = remember(character, growthEnabled, minuteTick) {
    character?.let { AffectMoodBridge.moodTone(it.affectField, System.currentTimeMillis(), ZoneId.systemDefault(), growthEnabled) }
}
