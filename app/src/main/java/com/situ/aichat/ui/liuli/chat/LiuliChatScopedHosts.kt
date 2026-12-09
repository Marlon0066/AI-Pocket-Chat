package com.situ.aichat.ui.liuli.chat

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.chat.ChatRenderItem
import com.situ.aichat.ui.chat.ChatViewModel
import com.situ.aichat.ui.chat.SEND_FLIGHT_ENABLED
import com.situ.aichat.ui.chat.rememberQuoteTextOnlyHint
import com.situ.aichat.ui.chat.sendFlightGatesOpen
import com.situ.aichat.ui.offline.OfflineTheater
import com.situ.aichat.ui.offline.parseOfflineThemeColor

/**
 * 琉璃聊天屏顶部横幅与日期胶囊订阅壳（图纸 2026-11-29 §2.1）：
 * 将网络态、到点/倒数赴约、日历提示与约定记账 6 条流隔离在独立组合作用域内，
 * 任一状态发射绝不级联重组 [LiuliChatLayout]、[LiuliChatList] 或顶栏。
 */
@Composable
internal fun BoxScope.LiuliChatTopBannersHost(
    viewModel: ChatViewModel,
    session: LiuliChatSession,
    listItems: List<ChatRenderItem>,
    characterName: String,
    characterUuid: String?,
    statusBarTop: Dp,
    hasWorldPill: Boolean,
    reduceMotion: Boolean,
    onOpenPromises: (String) -> Unit,
    entrySettled: Boolean = true,
) {
    val networkConnected by viewModel.networkConnected.collectAsStateWithLifecycle()
    val networkStatusChanged by viewModel.networkStatusChanged.collectAsStateWithLifecycle()
    val arrivalAppt by if (entrySettled) {
        viewModel.arrivalAppointment.collectAsStateWithLifecycle()
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(null) }
    }
    val countdownAppt by if (entrySettled) {
        viewModel.nextCountdownAppointment.collectAsStateWithLifecycle()
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(null) }
    }
    val calendarToast by viewModel.calendarToast.collectAsStateWithLifecycle()
    val promiseHint by viewModel.promiseHint.collectAsStateWithLifecycle()

    val topBannerVisible = !networkConnected || networkStatusChanged == true ||
        arrivalAppt != null || countdownAppt != null || promiseHint != null
    val topPadding = LiuliChatGeometry.listTopPadding(statusBarTop, hasWorldPill)
    LiuliDatePill(
        listState = session.listState,
        listItems = listItems,
        topBannerVisible = topBannerVisible,
        topOffset = LiuliChatGeometry.datePillOffset(statusBarTop, hasWorldPill),
    )
    LiuliChatBanners(
        viewModel = viewModel,
        sheets = session.sheets,
        networkConnected = networkConnected,
        networkStatusChanged = networkStatusChanged,
        arrivalAppt = arrivalAppt,
        countdownAppt = countdownAppt,
        characterName = characterName,
        topPadding = topPadding,
        reduceMotion = reduceMotion,
        promiseHintVisible = promiseHint != null,
    )
    LiuliCalendarToast(
        text = calendarToast?.text,
        isDelete = calendarToast?.isDelete == true,
        reduceMotion = reduceMotion,
        topPadding = topPadding,
        onDismiss = { viewModel.dismissCalendarToast() },
    )
    LiuliPromiseHint(
        hint = promiseHint,
        topPadding = topPadding,
        reduceMotion = reduceMotion,
        onOpenLedger = { characterUuid?.let(onOpenPromises) },
        onUndo = viewModel::undoPromiseHint,
        onDismiss = viewModel::dismissPromiseHint,
    )
}

/**
 * 琉璃聊天屏底部输入与面板订阅壳（图纸 2026-11-29 §2.1）：
 * 将高频语音录音波形/时长、草稿、引用目标、日历待确认卡 7 条流隔离在独立组合作用域内，
 * 录音期 60Hz 电平发射绝不触发整屏或列表重组。
 */
@Composable
internal fun BoxScope.LiuliChatInputOverlayHost(
    viewModel: ChatViewModel,
    session: LiuliChatSession,
    character: CharacterEntity?,
    characterName: String,
    appSettings: AppSettings,
    offlineChrome: Boolean,
    playingVoiceId: String?,
    reduceMotion: Boolean,
    inputOverlayHeight: Dp,
    navBarBottom: Dp,
    topChromeClearancePx: Int,
    imeAboveNavPx: () -> Int,
    onInputOverlayHeightChanged: (Int) -> Unit,
) {
    val replyTarget by viewModel.replyTarget.collectAsStateWithLifecycle()
    val pendingCalendarActions by viewModel.pendingCalendarActions.collectAsStateWithLifecycle()
    val voiceDraft by viewModel.voiceDraft.collectAsStateWithLifecycle()
    val voiceRecording by viewModel.voiceRecording.collectAsStateWithLifecycle()
    val voiceRecordingLevel by viewModel.voiceRecordingLevel.collectAsStateWithLifecycle()
    val voiceRecordingDurationMs by viewModel.voiceRecordingDurationMs.collectAsStateWithLifecycle()
    val voiceRecordingCancelling by viewModel.voiceRecordingCancelling.collectAsStateWithLifecycle()
    val quoteHint = rememberQuoteTextOnlyHint(replyTarget)

    // 声明序（图纸 §4.1）：外部透明点击遮罩 → 输入栏 → 悬浮小窗（确保输入栏与小窗均在遮罩之上，小窗在最顶）。
    LiuliPlusPopoverScrim(plusMenu = session.plusMenu)
    LiuliInputBar(
        input = session.input,
        onInputChange = { session.input = it },
        onSend = { text ->
            liuliSendHandler(
                text = text,
                send = viewModel::send,
                gatesOpen = sendFlightGatesOpen(
                    enabled = SEND_FLIGHT_ENABLED,
                    reduceMotion = reduceMotion,
                    listAtBottom = !session.showScrollDown,
                    quoteReplyActive = replyTarget != null,
                    flightBusy = session.sendFlight.busy,
                ),
                sendFlight = session.sendFlight,
                commit = { session.input = "" },
                onAccepted = { session.sendTurn++ },
            )
        },
        panelOpen = session.plusMenu.open,
        onTogglePanel = { session.plusMenu.toggle() },
        onDismissPlusMenu = { session.plusMenu.dismiss() },
        inputFieldModifier = Modifier
            .focusRequester(session.inputFieldFocus)
            .onGloballyPositioned { session.sendFlight.inputBounds = it.boundsInWindow() },
        characterName = characterName,
        replyTarget = replyTarget,
        onClearReply = { viewModel.clearReplyTarget() },
        quoteHint = quoteHint,
        pendingCalendarAction = pendingCalendarActions.firstOrNull(),
        onConfirmCalendar = { viewModel.confirmPendingCalendarAction() },
        onCancelCalendar = { viewModel.cancelPendingCalendarAction() },
        voiceDraft = voiceDraft,
        draftPlaying = playingVoiceId != null && playingVoiceId == voiceDraft?.id,
        onPlayDraft = { viewModel.toggleVoiceDraftPlayback() },
        onCancelDraft = { viewModel.cancelVoiceDraft() },
        onSendDraft = { viewModel.sendVoiceDraft() },
        onRetryTranscription = { viewModel.retryVoiceTranscription() },
        micPermissionGranted = session.micPermission.granted,
        onRequestMicPermission = session.micPermission.request,
        onStartRecording = { viewModel.startVoiceRecording() },
        onRecordingDrag = { viewModel.updateVoiceRecordingDrag(it) },
        onFinishRecording = { viewModel.finishVoiceRecording() },
        voiceRecording = voiceRecording,
        voiceRecordingLevel = voiceRecordingLevel,
        voiceRecordingDurationMs = voiceRecordingDurationMs,
        voiceRecordingCancelling = voiceRecordingCancelling,
        offlineImmersiveInput = offlineChrome && appSettings.offlineImmersiveInputEnabled,
        offlineThemeColor = OfflineTheater.harmonize(parseOfflineThemeColor(character?.offlineThemeColorHex)),
        reduceMotion = reduceMotion,
        hidePlaceholder = session.sendFlight.busy,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .offset { IntOffset(0, -imeAboveNavPx()) }
            .onSizeChanged { onInputOverlayHeightChanged(it.height) },
    )
    LiuliPlusPopover(
        viewModel = viewModel,
        sheets = session.sheets,
        plusMenu = session.plusMenu,
        replyTarget = replyTarget,
        quoteHint = quoteHint,
        isOfflineMode = offlineChrome,
        reduceMotion = reduceMotion,
        anchorBottomPadding = inputOverlayHeight + LiuliChatGeometry.popoverAnchorGap + navBarBottom,
        topChromeClearancePx = topChromeClearancePx,
        imeAboveNavPx = imeAboveNavPx,
    )
}
