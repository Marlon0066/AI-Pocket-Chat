package com.situ.aichat.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.calendar.PendingCalendarItem
import com.situ.aichat.data.local.entity.CustomStickerEntity
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppIconButton
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.GlassBackdrop
import com.situ.aichat.ui.designsystem.GlassDivider
import com.situ.aichat.ui.designsystem.OnGlass
import com.situ.aichat.ui.offline.OfflineImmersiveInputView
import com.situ.aichat.ui.offline.OfflineTheater
import com.situ.aichat.ui.offline.parseOfflineThemeColor

/** C3·P2 右键变身时长（毫秒·契约 §2 动效分解表：140ms 交叉缩放·效果轴 tween 无过冲）。 */
private const val PRIMARY_MORPH_MS = 140

/** C4·P1 底对齐 2dp 视觉校正（输入排契约 §2）：44dp 胶囊在 48dp 高的 Bottom 行内上移 2dp——单行与改前逐像素一致、多行圆底正对胶囊底缘。 */
private val InputCapsuleBottomNudge = (-2).dp

/** C7·P4 「+」裸图标视觉尺寸（契约 §2 方案 A：去 40dp 底后自默认 24dp 微升平衡分量·触达区仍 48dp）。 */
private val PlusBareIconSize = 26.dp

/**
 * 暖陶聊天输入托盘 + 弹层管家调用（图纸 2026-11-29 §2.2）：
 * 旧底部网格面板宿主与 `ChatInputPanelState` 已退役，改由 [ChatPlusPopoverLayer] 悬浮在输入栏正上方；
 * 本托盘经 Placement 相位 `.offset` 随键盘平滑上浮，并经 [onBarHeightChanged] 回报含导航栏的实测总高。
 */
@Composable
internal fun ChatBottomBar(
    viewModel: ChatViewModel,
    sheets: ChatSheetsState,
    plusMenu: ChatPlusMenuState,
    quoteHint: QuoteTextOnlyHintState,
    micPermission: MicPermissionState,
    inputFieldFocus: FocusRequester,
    imeAboveNavPx: () -> Int,
    onBarHeightChanged: (Int) -> Unit,
    input: String,
    onInputChange: (String) -> Unit,
    sendFlight: ChatSendFlightState,
    sendFlightGates: () -> Boolean,
    chatWallpaper: ChatWallpaper?,
    pendingCalendarActions: List<PendingCalendarItem>,
    characterName: String,
    avatarPath: String?,
    customStickers: List<CustomStickerEntity>,
    isOfflineMode: Boolean,
    offlineImmersiveInputEnabled: Boolean,
    offlineThemeColorHex: String?,
    replyTarget: MessageEntity?,
    playingVoiceId: String?,
    offlineRecoveryVisible: Boolean,
    onOpenStickerManagement: () -> Unit,
    reduceMotion: Boolean,
) {
    val haptics = LocalAppHaptics.current
    val voiceDraft by viewModel.voiceDraft.collectAsStateWithLifecycle()
    val voiceRecording by viewModel.voiceRecording.collectAsStateWithLifecycle()
    val voiceRecordingCancelling by viewModel.voiceRecordingCancelling.collectAsStateWithLifecycle()
    Column(
        Modifier
            .offset { IntOffset(0, -imeAboveNavPx()) }
            .onSizeChanged { onBarHeightChanged(it.height) }
            .navigationBarsPadding(),
    ) {
        // chunk3 底部玻璃（契约 §4）：有壁纸→托盘透明、控件悬浮玻璃，按底部那块壁纸亮度自适应；无壁纸→原样。
        // A4 剧场态 chrome（§4.8·2026-07-06 全屏恒暗舞台修订）：见面态 chrome 恒深玻璃——玻璃源**恒取**舞台源
        // （不再优先亮壁纸磨砂：舞台已铺满托盘背后，亮磨砂与暗幕布割裂）、底部强制深向；非见面态逐字不动。
        val offlineStageBackdrop = OfflineTheater.rememberStageBackdrop()
        val wpFrosted = if (isOfflineMode) offlineStageBackdrop else chatWallpaper?.frosted
        val wpBottomDark = if (isOfflineMode) true else (chatWallpaper?.bottomDark == true)
        val onGlassBottom = if (wpBottomDark) OnGlass.PrimaryOnDark else OnGlass.SecondaryOnLightBottom // 审计 T1：换单源（值逐位同）
        // P5.3b 日历操作确认卡片（队首），在输入栏上方弹出。
        pendingCalendarActions.firstOrNull()?.let { item ->
            CalendarConfirmCard(
                characterName = characterName,
                item = item,
                onConfirm = { viewModel.confirmPendingCalendarAction() },
                onCancel = { viewModel.cancelPendingCalendarAction() },
            )
        }
        if (isOfflineMode && offlineImmersiveInputEnabled) {
            // M16 沉浸输入：见面中且已开启 → 四步标签输入替换普通输入栏（发送走常规 send → 用户行为块）。
            // §4.8 沉浸输入玻璃托盘：外包深玻璃（无壁纸也有 stageBackdrop 玻璃源→恒玻璃 chrome）·顶缘迎光描边与消息区分隔。
            GlassBackdrop(
                blurred = wpFrosted,
                dark = wpBottomDark,
                shape = AppShapes.inputTray,
                divider = GlassDivider.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    replyTarget?.let { target ->
                        ReplyPreview(
                            senderLabel = if (target.roleRaw == "user") "你" else characterName,
                            content = target.content,
                            onClear = { viewModel.clearReplyTarget() },
                        )
                    }
                    OfflineImmersiveInputView(
                        onSend = {
                            plusMenu.dismiss()
                            viewModel.send(it)
                        },
                        // §4.1/§4.6：传舞台调和色（与 OfflineModeView 同口径·屏内用彩一律 harmonize）。
                        themeColor = OfflineTheater.harmonize(parseOfflineThemeColor(offlineThemeColorHex)),
                    )
                }
            }
        } else {
            // Fable-5 输入托盘（契约 §3.3）：悬浮 raised 托盘（顶角 28dp·浅档极浅投影/深档顶缘 1px 描边）承载
            // 引用预览 + [+ 圆钮 · 无边框 sunken 胶囊输入区 · 44dp 陶土玫渐变主行动钮]；草稿/录音态在同托盘内换中段。
            Surface(
                color = if (wpFrosted != null) Color.Transparent else AppTheme.colors.surface.raised,
                shape = AppShapes.inputTray,
                shadowElevation = if (wpFrosted != null || AppTheme.colors.isDark) 0.dp else 3.dp,
            ) {
                Column {
                    if (wpFrosted == null && AppTheme.colors.isDark) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(AppTheme.colors.surface.stroke))
                    }
                    // D-5：提示条挂引用卡**正上方**（两条同 padding 上下贴合成一组）。
                    QuoteTextOnlyHint(
                        visible = quoteHint.visible,
                        reduceMotion = reduceMotion,
                        wallpaperFrosted = wpFrosted,
                        wallpaperDark = wpBottomDark,
                    )
                    replyTarget?.let { target ->
                        MaybeTrayGlass(wpFrosted, wpBottomDark) {
                            ReplyPreview(
                                senderLabel = if (target.roleRaw == "user") "你" else characterName,
                                content = target.content,
                                onClear = { viewModel.clearReplyTarget() },
                            )
                        }
                    }
                    val draft = voiceDraft
                    if (draft != null) {
                        // P13.4b 录好待发 → 草稿条替换输入栏（▶试听 / 取消 / 发送）。录制已结束、无活动手势，可整条替换。
                        MaybeTrayGlass(wpFrosted, wpBottomDark) {
                            VoiceDraftBar(
                                draft = draft,
                                isPlaying = playingVoiceId == draft.id,
                                onPlay = { viewModel.toggleVoiceDraftPlayback() },
                                onCancel = { viewModel.cancelVoiceDraft() },
                                onSend = {
                                    plusMenu.dismiss()
                                    haptics.light() // 发送=light（契约 §2）
                                    viewModel.sendVoiceDraft()
                                },
                                onRetryTranscription = { viewModel.retryVoiceTranscription() },
                            )
                        }
                    } else {
                        // C4·P1 底对齐（输入排契约 §2）：外层/内层 Row 均 Bottom——胶囊长到多行时两侧钮贴住
                        // 胶囊底缘「站住不漂」（对照微信/Telegram）。2dp 视觉校正落在胶囊侧（见 ChatInputField
                        // 调用处 offset）：单行时内层 Row 被 48dp「+」钮撑高、44dp 胶囊沉底比现状低 2dp，
                        // 上移 2dp 后单行与改前逐像素一致、多行 44dp 圆底缘正对胶囊底缘。
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            // P13.4b 录音中：只换**中段**（+菜单+输入框 ↔ 录音浮层），右侧语音键放在 Row 固定末位、跨录音态不卸载——
                            // 否则手势 owner 随 voiceRecording 翻真被重组销毁，松手/上滑取消都收不到（致命：只能录到 60s 上限）。
                            // C5：录音浮层收齐 44dp 与胶囊同高——录音态同吃 C4 的 2dp 底对齐校正（几何与胶囊完全一致）。
                            Box(Modifier.weight(1f).offset { IntOffset(0, if (voiceRecording) InputCapsuleBottomNudge.roundToPx() else 0) }) {
                                // 录音键盘钉位（2026-07-08·Telegram 同款）：录音时输入行**保持组合只隐身**（alpha 0）——
                                // 旧法把 ChatInputField 换出组合会丢焦点 → IME 自收 → 整条托盘（含手指正按着的麦克风键）
                                // 掉到屏底。焦点不丢=键盘原地不动，录音浮层叠画在胶囊位置上（几何同 C5）。
                                Row(
                                    verticalAlignment = Alignment.Bottom, // C4 底对齐（同外层 Row·注释见上）
                                    modifier = Modifier.alpha(if (voiceRecording) 0f else 1f),
                                ) {
                                    // chat「+」：开/关悬浮玻璃小窗（图纸 2026-11-29 方案 A）。小窗开时「+」转 45°成「×」，不强收键盘。
                                    val plusRotation by animateFloatAsState(
                                        targetValue = if (plusMenu.open) 45f else 0f,
                                        animationSpec = if (reduceMotion) snap() else tween(220),
                                        label = "plusRotation",
                                    )
                                    AppIconButton(
                                        icon = AppTopBarIcons.Add,
                                        contentDescription = if (plusMenu.open) stringResource(R.string.a11y_close_panel) else stringResource(R.string.a11y_open_panel),
                                        onClick = { plusMenu.toggle() },
                                        tint = when {
                                            wpFrosted != null -> onGlassBottom
                                            plusMenu.open -> AppTheme.colors.accent.text
                                            else -> AppTheme.colors.text.secondary
                                        },
                                        iconSize = PlusBareIconSize,
                                        iconModifier = Modifier.rotate(plusRotation),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    ChatInputField(
                                        value = input,
                                        onValueChange = onInputChange,
                                        modifier = Modifier
                                            .weight(1f)
                                            .offset(y = InputCapsuleBottomNudge) // C4 底对齐 2dp 校正（注释见外层 Row）
                                            .focusRequester(inputFieldFocus)
                                            .pointerInput(plusMenu.open) {
                                                if (!plusMenu.open) return@pointerInput
                                                awaitEachGesture {
                                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                                    plusMenu.dismiss()
                                                }
                                            }
                                            // M3b ④飞行起点：输入胶囊实时窗口边界（普通字段写入·零订阅开销）。
                                            .onGloballyPositioned { sendFlight.inputBounds = it.boundsInWindow() },
                                        wallpaperFrosted = wpFrosted,
                                        wallpaperDark = wpBottomDark,
                                        hidePlaceholder = sendFlight.busy,
                                        reduceMotion = reduceMotion, // C8 聚焦微提亮门控
                                    )
                                } // end 中段内层 Row（+菜单 + 输入框·录音时隐身不卸载）
                                if (voiceRecording) {
                                    // 浮层底对齐=胶囊位置（几何同 C5）；空点击拦截防误触底下隐身的「+」/输入框。
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = {},
                                            ),
                                    ) {
                                        MaybeTrayGlass(wpFrosted, wpBottomDark, InputCapsuleCorner) { // T2：与输入胶囊同源
                                            VoiceRecordingLiveOverlay(
                                                viewModel = viewModel,
                                                cancelling = voiceRecordingCancelling,
                                            )
                                        }
                                    }
                                }
                            } // end 中段 weight Box（录音浮层叠画于输入区上）
                            Spacer(Modifier.width(8.dp))
                            // C3 右键两态（输入排契约 §3.3/§3.2-9·「停止」形态整体退役=想换说法直接说话打断[C1 行为]）：
                            // 有字=发送、空=麦克风（iOS showsSendButton 本义：empty→waveform, text→arrow）。
                            // 手势 owner 铁律不破：录音只能从空输入的麦克风态开始、录音期间 input 不变 →
                            // targetState 恒 false，AnimatedContent 绝不换装卸载 VoiceRecordButton。
                            // P2 变身：140ms 交叉缩放（效果轴 tween 无过冲·只动本钮绘制层）；reduceMotion 直切。
                            AnimatedContent(
                                targetState = input.isNotBlank(),
                                transitionSpec = {
                                    if (reduceMotion) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        (fadeIn(tween(PRIMARY_MORPH_MS)) + scaleIn(tween(PRIMARY_MORPH_MS), initialScale = 0.7f)) togetherWith
                                            (fadeOut(tween(PRIMARY_MORPH_MS)) + scaleOut(tween(PRIMARY_MORPH_MS), targetScale = 0.7f))
                                    }
                                },
                                label = "chatPrimaryActionMorph",
                            ) { showSend ->
                                if (showSend) {
                                    ChatPrimaryActionButton(
                                        icon = AppActionIcons.Send,
                                        contentDescription = stringResource(R.string.a11y_send),
                                        onClick = {
                                            plusMenu.dismiss()
                                            // 复核修（LOW）：仅发送被接受才清输入框——空文本拒绝时保留现状。
                                            // M3a ④押后清空握手（D7·契约 §4.3）：发送被受理后——闸链全开=清空押到
                                            // 目标气泡就位/200ms 超时（无缝感灵魂）；任一闸关=tryBegin 立即 commit（=现状）。
                                            val text = input
                                            if (viewModel.send(text)) {
                                                haptics.light() // chat-ui-8：发送轻触觉（≈ iOS light）
                                                sendFlight.tryBegin(text, sendFlightGates()) { onInputChange("") }
                                            }
                                        },
                                    )
                                } else {
                                    VoiceRecordButton(
                                        hasMicPermission = micPermission.granted,
                                        onRequestPermission = micPermission.request,
                                        // 引用一期 E·拦截①：带引用时按住说话不录，只弹提示（D-1「意图那一刻」）。
                                        blocked = replyTarget != null,
                                        onBlocked = {
                                            plusMenu.dismiss()
                                            quoteHint.trigger()
                                        },
                                        onStartRecording = {
                                            plusMenu.dismiss()
                                            haptics.medium() // 录音开始=medium（契约 §2·≈ iOS medium impact）
                                            viewModel.startVoiceRecording()
                                        },
                                        onDrag = { viewModel.updateVoiceRecordingDrag(it) },
                                        onFinish = { viewModel.finishVoiceRecording() },
                                        // C6 按压反馈（纯视觉·graphicsLayer）：随 VM 录音/取消态驱动 scale。
                                        recording = voiceRecording,
                                        cancelling = voiceRecordingCancelling,
                                        reduceMotion = reduceMotion,
                                    )
                                }
                            }
                        }
                    } // end 草稿条/输入行互斥分支
                } // end 托盘内 Column
            } // end 输入托盘 Surface
        } // end 普通输入栏分支（非沉浸输入）
        // 审计 S1：10 个 sheet/dialog 整体搬 ChatScreenSheets.kt（Dialog/ModalBottomSheet 渲染于独立
        // window、与树位置无关）；调用点留原位 = 组合顺序/时序逐位不变。
        ChatScreenSheets(
            sheets = sheets,
            viewModel = viewModel,
            characterName = characterName,
            avatarPath = avatarPath,
            customStickers = customStickers,
            offlineRecoveryVisible = offlineRecoveryVisible,
            onOpenStickerManagement = onOpenStickerManagement,
        )
    }
}

/** 60Hz 录音电平与时长独立订阅作用域：仅在录音中挂起，彻底隔离普通聊天输入与列表重组。 */
@Composable
private fun VoiceRecordingLiveOverlay(
    viewModel: ChatViewModel,
    cancelling: Boolean,
) {
    val level by viewModel.voiceRecordingLevel.collectAsStateWithLifecycle()
    val durationMs by viewModel.voiceRecordingDurationMs.collectAsStateWithLifecycle()
    VoiceRecordingOverlay(
        level = level,
        durationMs = durationMs,
        cancelling = cancelling,
    )
}
