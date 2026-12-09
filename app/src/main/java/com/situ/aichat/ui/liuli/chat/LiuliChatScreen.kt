package com.situ.aichat.ui.liuli.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.data.model.MessageKind
import com.situ.aichat.diagnostics.perf.FrameSceneObserver
import com.situ.aichat.diagnostics.perf.PerfScenes
import com.situ.aichat.ui.chat.ChatPetViewModel
import com.situ.aichat.ui.chat.ChatViewModel
import com.situ.aichat.ui.chat.ChatWallpaper
import com.situ.aichat.ui.chat.chatEntrySettleDelayMs
import com.situ.aichat.ui.chat.loadChatWallpaper
import com.situ.aichat.ui.chat.peekChatWallpaper
import com.situ.aichat.ui.chat.rememberDeferredChatWorldStatus
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.voicecall.VoiceCallPreflightViewModel
import com.situ.aichat.ui.voicecall.rememberPreflightVoiceCallStarter
import kotlinx.coroutines.delay

/**
 * 琉璃聊天屏根（第二张脸·图纸 2026-09-05 卷二A §2.1）。签名与暖陶 `ChatScreen` **逐字相同**——
 * 导航层只按 `LocalAppSkin` 选调哪一个（`AIChatApp.kt` 聊天路由·图纸 §2.2），实参一字不差。
 *
 * **一个大脑**：同一个 [ChatViewModel]（作用域仍是 NavBackStackEntry）+ 两个辅助 VM，全部状态机 / 纯函数
 * 与暖陶共用；本屏只负责「长什么样」。编排段落见 [rememberLiuliChatSession]，效应块见 [LiuliChatEffects]，
 * 排版见 [LiuliChatLayout]。
 */
@Composable
fun LiuliChatScreen(
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenStickerManagement: () -> Unit,
    onOpenVoiceCall: (String) -> Unit,
    onOpenCharacterVoiceSettings: (String) -> Unit,
    onOpenTtsConfig: () -> Unit,
    onOpenWorldAt: (String) -> Unit = {},
    onOpenPromises: (String) -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    FrameSceneObserver(PerfScenes.CHAT)
    val conversationWithWallpaper by viewModel.conversationWithWallpaper.collectAsStateWithLifecycle()
    val conversation = conversationWithWallpaper?.conversation
    val character by viewModel.character.collectAsStateWithLifecycle()
    val canStartCall by viewModel.canStartCall.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val typingSlot by viewModel.pendingAssistantSlot.collectAsStateWithLifecycle(null)
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val characterUuid = conversation?.characterUuid
    val offlineChrome = conversation?.isInOfflineMode == true

    // 卷一 §3.2 #5：非首屏流 300ms 延后门控；前 300ms 沿用列表首帧快照副标题、零 Room 查库抢池。
    val reduceMotion = rememberReduceMotion()
    var entrySettled by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(reduceMotion) {
        if (!reduceMotion) {
            val settleDelay = chatEntrySettleDelayMs(false)
            if (settleDelay > 0L) delay(settleDelay)
            entrySettled = true
        }
    }
    val scheduleStatus by if (entrySettled) {
        viewModel.currentScheduleStatus.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(viewModel.initialScheduleStatus) }
    }

    // W13：世界开关关闭时 0 VM 构造、0 DataStore 订阅、0 Room 查询；开启后 300ms 延后挂载并经 ON_RESUME 复刷。
    val (worldPill, onRefreshWorld) = rememberDeferredChatWorldStatus(
        active = appSettings.worldSystemEnabled && !offlineChrome && entrySettled,
        characterUuid = characterUuid,
    )

    // VU1 拨号门 + VU3 失败通话卡尾巴自愈：仅当会话存在通话卡且进页 300ms 稳态后才预检（拨号点击仍实时 check）。
    val preflightVm: VoiceCallPreflightViewModel = hiltViewModel()
    val voiceSetupNeed by preflightVm.setupNeed.collectAsStateWithLifecycle()
    val hasCallRecordCards = remember(messages) {
        messages.any { it.messageKindRaw == MessageKind.CALL_RECORD_CARD.raw }
    }
    LaunchedEffect(character?.uuid, entrySettled, hasCallRecordCards) {
        if (!entrySettled || !hasCallRecordCards) return@LaunchedEffect
        val uuid = character?.uuid ?: return@LaunchedEffect
        preflightVm.refresh(uuid)
    }

    val hasPetMessages = remember(messages) { messages.any { it.isPetMessage } }
    val chatPetVm: ChatPetViewModel? = if (entrySettled && hasPetMessages) hiltViewModel() else null
    val chatPet by chatPetVm?.pet?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(null) }
    LaunchedEffect(chatPetVm, characterUuid) {
        if (chatPetVm != null && characterUuid != null) chatPetVm.bindCharacter(characterUuid)
    }
    val startVoiceCall = rememberPreflightVoiceCallStarter(
        onCallStarted = onOpenVoiceCall,
        onOpenCharacterVoiceSettings = onOpenCharacterVoiceSettings,
        onOpenTtsConfig = onOpenTtsConfig,
        preflightVm = preflightVm,
    )

    // 过渡丝滑化·B3 + 图纸 2026-11-29 L3：暖缓存命中同步取出并跳过异步二次重载；琉璃不需 frosted。
    val chatWallpaperPath = conversationWithWallpaper?.chatWallpaperPath
    val peekedWallpaper = remember(chatWallpaperPath) {
        peekChatWallpaper(chatWallpaperPath, needFrosted = false)
    }
    val loadedWallpaper by produceState<ChatWallpaper?>(initialValue = peekedWallpaper, chatWallpaperPath) {
        if (peekedWallpaper != null) {
            value = peekedWallpaper
            return@produceState
        }
        value = chatWallpaperPath?.let { loadChatWallpaper(it, needFrosted = false) }
    }
    val chatWallpaper = if (chatWallpaperPath == null) null else (peekedWallpaper ?: loadedWallpaper)

    val session = rememberLiuliChatSession(
        viewModel = viewModel,
        preflightVm = preflightVm,
        characterUuid = character?.uuid,
        onOpenCharacterVoiceSettings = onOpenCharacterVoiceSettings,
        onOpenTtsConfig = onOpenTtsConfig,
    )
    LiuliChatEffects(
        session = session,
        viewModel = viewModel,
        onRefreshWorld = onRefreshWorld,
        preflightVm = preflightVm,
        characterUuid = characterUuid,
        characterUuidForVoice = character?.uuid,
        hasCallRecordCards = hasCallRecordCards,
        typingSlot = typingSlot,
        messages = messages,
        offlineChrome = offlineChrome,
        reduceMotion = reduceMotion,
    )
    LiuliChatSystemBars(chatWallpaper = chatWallpaper, offlineChrome = offlineChrome)

    LiuliChatLayout(
        viewModel = viewModel,
        session = session,
        conversation = conversation,
        character = character,
        messages = messages,
        typingSlot = typingSlot,
        worldPill = if (offlineChrome) null else worldPill,
        scheduleStatus = scheduleStatus,
        chatWallpaper = chatWallpaper,
        chatWallpaperPath = chatWallpaperPath,
        wallpaperPeeked = peekedWallpaper != null,
        voiceSetupNeeded = voiceSetupNeed != null,
        reduceMotion = reduceMotion,
        canStartCall = canStartCall,
        onStartCall = {
            val convo = conversation
            val charUuid = character?.uuid ?: convo?.characterUuid
            if (convo != null && charUuid != null) startVoiceCall(convo.uuid, charUuid)
        },
        onBack = onBack,
        onOpenProfile = { uuid ->
            character?.takeIf { it.uuid == uuid }?.let(com.situ.aichat.ui.character.CharacterProfileSnapshotCache::put)
            onOpenProfile(uuid)
        },
        onOpenPromises = onOpenPromises,
        onOpenStickerManagement = onOpenStickerManagement,
        onOpenWorldAt = onOpenWorldAt,
        pet = chatPet,
        onOpenPet = chatPetVm?.let { vm -> vm::openPetDetail },
        entrySettled = entrySettled,
    )
}
