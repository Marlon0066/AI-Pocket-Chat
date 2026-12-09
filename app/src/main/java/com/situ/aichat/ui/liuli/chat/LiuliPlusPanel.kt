package com.situ.aichat.ui.liuli.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_CARD_TAG
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_MIN_HEIGHT
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_ROW_END_PADDING
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_ROW_START_PADDING
import com.situ.aichat.ui.chat.CHAT_PLUS_POPOVER_SCRIM_TAG
import com.situ.aichat.ui.chat.ChatPlusMenuAction
import com.situ.aichat.ui.chat.ChatPlusMenuState
import com.situ.aichat.ui.chat.ChatSheetsState
import com.situ.aichat.ui.chat.ChatViewModel
import com.situ.aichat.ui.chat.MAX_CHAT_IMAGES_PER_PICK
import com.situ.aichat.ui.chat.QuoteTextOnlyHintState
import com.situ.aichat.ui.chat.buildChatPlusMenuActions
import com.situ.aichat.ui.chat.chatPlusPopoverEnter
import com.situ.aichat.ui.chat.chatPlusPopoverExit
import com.situ.aichat.ui.chat.executeChatPlusMenuAction
import com.situ.aichat.ui.chat.labelRes
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.Palette
import com.situ.aichat.ui.liuli.designsystem.LiuliPanelIcons
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.designsystem.liuliPressLight
import com.situ.aichat.ui.liuli.designsystem.liuliToneFill
import com.situ.aichat.ui.liuli.glass.LiuliGlassRole
import com.situ.aichat.ui.liuli.glass.liuliGlass
import com.situ.aichat.ui.theme.LocalIsDarkTheme

/**
 * 琉璃小窗外部点击透明遮罩（图纸 2026-11-29 §4.1）：
 * 声明在 [LiuliInputBar] **之前**，仅 `plusMenu.open` 时在场——点击聊天区/顶栏/回底钮直接收小窗且不误触气泡；
 * `LiuliInputBar` 声明在其后，「×」与输入框点击均直达输入栏。
 */
@Composable
internal fun BoxScope.LiuliPlusPopoverScrim(plusMenu: ChatPlusMenuState) {
    if (!plusMenu.open) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(CHAT_PLUS_POPOVER_SCRIM_TAG)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { plusMenu.dismiss() },
            ),
    )
}

/**
 * 琉璃「+」悬浮玻璃小窗（图纸 2026-11-29 §4.1 / §4.3）：
 * 必须在 `LiuliGlassHost.overlay` 的 `LiuliChromeTone(tones.bottomDark, tones.thick)` 内调用，
 * 且声明在 [LiuliInputBar] **之后**，锚定于左下角「+」正上方 `8.dp`（Placement 相位 `.offset` 随键盘同步上浮）。
 */
@Composable
internal fun BoxScope.LiuliPlusPopover(
    viewModel: ChatViewModel,
    sheets: ChatSheetsState,
    plusMenu: ChatPlusMenuState,
    replyTarget: MessageEntity?,
    quoteHint: QuoteTextOnlyHintState,
    isOfflineMode: Boolean,
    reduceMotion: Boolean,
    anchorBottomPadding: Dp,
    topChromeClearancePx: Int,
    imeAboveNavPx: () -> Int,
) {
    val focusManager = LocalFocusManager.current
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_CHAT_IMAGES_PER_PICK),
    ) { uris -> if (uris.isNotEmpty()) viewModel.sendImages(uris) }

    // 卷一 §3.2 #3：仅在「+」小窗打开时订阅 hasVision，进页 T=0ms 零 api_configs Room 查询；退场动画沿用上次值防闪烁。
    var lastHasVision by remember { mutableStateOf(false) }
    if (plusMenu.open) {
        val liveHasVision by viewModel.image.hasVision.collectAsStateWithLifecycle()
        lastHasVision = liveHasVision
    }

    LiuliPlusPopoverContent(
        sheets = sheets,
        plusMenu = plusMenu,
        replyTarget = replyTarget,
        quoteHint = quoteHint,
        isOfflineMode = isOfflineMode,
        chatModelHasVision = lastHasVision,
        reduceMotion = reduceMotion,
        anchorBottomPadding = anchorBottomPadding,
        topChromeClearancePx = topChromeClearancePx,
        imeAboveNavPx = imeAboveNavPx,
        onClearFocus = { focusManager.clearFocus() },
        onLaunchPhotoPicker = {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
    )
}

/** 可直接组件级单测的琉璃悬浮玻璃小窗主体（不依赖 `ChatViewModel` 与 ActivityResultRegistry）。 */
@Composable
internal fun BoxScope.LiuliPlusPopoverContent(
    sheets: ChatSheetsState,
    plusMenu: ChatPlusMenuState,
    replyTarget: MessageEntity?,
    quoteHint: QuoteTextOnlyHintState,
    isOfflineMode: Boolean,
    chatModelHasVision: Boolean,
    reduceMotion: Boolean,
    anchorBottomPadding: Dp,
    topChromeClearancePx: Int,
    imeAboveNavPx: () -> Int,
    onClearFocus: () -> Unit,
    onLaunchPhotoPicker: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val actions = remember(isOfflineMode, chatModelHasVision) {
        buildChatPlusMenuActions(isOfflineMode = isOfflineMode, chatModelHasVision = chatModelHasVision)
    }
    val shape = remember { RoundedCornerShape(LiuliChatGeometry.panelCorner) }

    AnimatedVisibility(
        visible = plusMenu.open,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = LiuliChatGeometry.inputSide, bottom = anchorBottomPadding)
            .offset { IntOffset(0, -imeAboveNavPx()) },
        enter = chatPlusPopoverEnter(reduceMotion),
        exit = chatPlusPopoverExit(reduceMotion),
        label = "liuliPlusPopover",
    ) {
        Box(
            modifier = Modifier
                .testTag(CHAT_PLUS_POPOVER_CARD_TAG)
                .width(LiuliChatGeometry.popoverWidth)
                .layout { measurable, constraints ->
                    // anchorBottomPadding 已扣除输入栏高 + 8dp + navBar，此处再扣顶栏净空 + 键盘 + 顶部 8dp 呼吸（共 16dp）。
                    val topMarginPx = LiuliChatGeometry.popoverAnchorGap.roundToPx()
                    val availPx = (constraints.maxHeight - topChromeClearancePx - imeAboveNavPx() - topMarginPx)
                        .coerceAtLeast(CHAT_PLUS_POPOVER_MIN_HEIGHT.roundToPx())
                    val maxH = minOf(constraints.maxHeight, availPx)
                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = maxH))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .liuliGlass(shape = shape, dark = dark, role = LiuliGlassRole.Panel),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = LiuliChatGeometry.popoverVerticalPadding),
            ) {
                actions.forEach { action ->
                    val (icon, tone) = liuliIconAndToneOf(action)
                    LiuliPlusPopoverRow(
                        icon = icon,
                        tone = tone,
                        label = stringResource(action.labelRes()),
                        dark = dark,
                        onClick = {
                            executeChatPlusMenuAction(
                                action = action,
                                plusMenu = plusMenu,
                                sheets = sheets,
                                replyTarget = replyTarget,
                                quoteHint = quoteHint,
                                onClearFocus = onClearFocus,
                                onLaunchPhotoPicker = onLaunchPhotoPicker,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiuliPlusPopoverRow(
    icon: ImageVector,
    tone: LiuliTileTone,
    label: String,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val haptics = LocalAppHaptics.current
    val onGlass = LiuliTheme.onGlass
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LiuliChatGeometry.popoverRowHeight)
            .liuliPressLight(dark)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.selection()
                    onClick()
                },
            )
            .padding(
                start = CHAT_PLUS_POPOVER_ROW_START_PADDING,
                end = CHAT_PLUS_POPOVER_ROW_END_PADDING,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(LiuliChatGeometry.popoverIconBadgeSize)
                .liuliToneFill(tone, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Palette.White,
                modifier = Modifier.size(LiuliChatGeometry.popoverIconSize),
            )
        }
        Spacer(Modifier.width(LiuliChatGeometry.popoverRowGap))
        Text(
            text = label,
            style = AppTypography.bodyEmphasis,
            color = onGlass.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun liuliIconAndToneOf(action: ChatPlusMenuAction): Pair<ImageVector, LiuliTileTone> = when (action) {
    ChatPlusMenuAction.FUTURE_MEET -> LiuliPanelIcons.FutureMeet to LiuliTileTone.Lilac
    ChatPlusMenuAction.MEET -> LiuliPanelIcons.Meet to LiuliTileTone.Mint
    ChatPlusMenuAction.GIFT -> LiuliPanelIcons.Gift to LiuliTileTone.Rose
    ChatPlusMenuAction.RED_PACKET -> LiuliPanelIcons.RedPacket to LiuliTileTone.Peach
    ChatPlusMenuAction.STICKER -> LiuliPanelIcons.Sticker to LiuliTileTone.Gold
    ChatPlusMenuAction.PHOTO -> LiuliPanelIcons.Photo to LiuliTileTone.Sky
}
