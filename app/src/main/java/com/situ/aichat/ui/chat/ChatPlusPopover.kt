package com.situ.aichat.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppPanelIcons
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.GlassBackdrop
import com.situ.aichat.ui.designsystem.GlassDivider
import com.situ.aichat.ui.designsystem.OnGlass
import com.situ.aichat.ui.designsystem.Palette

/**
 * 暖陶聊天「+」悬浮小窗层（图纸 2026-11-29 §4.1 / §4.4）：
 * 位于 `ChatScreen` 的 `GlassFrame` 内、`Scaffold` 之后、`ChatSendFlightOverlay` 之前。
 * - 外部透明点击拦截层仅覆盖 `bottomBar` 上方区域（不遮挡下方「×」与输入框，也不在组合期读 IME）；
 * - 小窗锚定于输入栏左下角「+」正上方 `8.dp`，Placement 相位 `.offset` 随键盘同步上浮；
 * - 有壁纸/见面态走 `GlassBackdrop`（绝不叠 Compose `.shadow()`）；无壁纸走暖瓷 `surface.raised`。
 */
@Composable
internal fun BoxScope.ChatPlusPopoverLayer(
    viewModel: ChatViewModel,
    sheets: ChatSheetsState,
    plusMenu: ChatPlusMenuState,
    replyTarget: MessageEntity?,
    quoteHint: QuoteTextOnlyHintState,
    isOfflineMode: Boolean,
    wpFrosted: ImageBitmap?,
    wpBottomDark: Boolean,
    reduceMotion: Boolean,
    bottomBarHeightPx: () -> Int,
    imeAboveNavPx: () -> Int,
    topChromeClearancePx: Int,
) {
    val focusManager = LocalFocusManager.current
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_CHAT_IMAGES_PER_PICK),
    ) { uris -> if (uris.isNotEmpty()) viewModel.sendImages(uris) }

    // 卷一 §3.2 #3：仅在「+」小窗打开时订阅 hasVision，进页零 api_configs Room 查库；退场沿用上次值防闪。
    var lastHasVision by remember { mutableStateOf(false) }
    if (plusMenu.open) {
        val liveHasVision by viewModel.image.hasVision.collectAsStateWithLifecycle()
        lastHasVision = liveHasVision
    }

    ChatPlusPopoverContent(
        plusMenu = plusMenu,
        sheets = sheets,
        replyTarget = replyTarget,
        quoteHint = quoteHint,
        isOfflineMode = isOfflineMode,
        chatModelHasVision = lastHasVision,
        wpFrosted = wpFrosted,
        wpBottomDark = wpBottomDark,
        reduceMotion = reduceMotion,
        bottomBarHeightPx = bottomBarHeightPx,
        imeAboveNavPx = imeAboveNavPx,
        topChromeClearancePx = topChromeClearancePx,
        onClearFocus = { focusManager.clearFocus() },
        onLaunchPhotoPicker = {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
    )
}

/** 可直接组件级单测的暖陶悬浮小窗主体（不依赖 `ChatViewModel` 与 ActivityResultRegistry）。 */
@Composable
internal fun BoxScope.ChatPlusPopoverContent(
    plusMenu: ChatPlusMenuState,
    sheets: ChatSheetsState,
    replyTarget: MessageEntity?,
    quoteHint: QuoteTextOnlyHintState,
    isOfflineMode: Boolean,
    chatModelHasVision: Boolean,
    wpFrosted: ImageBitmap?,
    wpBottomDark: Boolean,
    reduceMotion: Boolean,
    bottomBarHeightPx: () -> Int,
    imeAboveNavPx: () -> Int,
    topChromeClearancePx: Int,
    onClearFocus: () -> Unit,
    onLaunchPhotoPicker: () -> Unit,
) {
    if (plusMenu.open) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .layout { measurable, constraints ->
                    // 不前置 fillMaxSize：避免 minHeight = maxHeight 把裁短后的遮罩居中下移、误盖底部输入栏。
                    val cutPx = (bottomBarHeightPx() + imeAboveNavPx()).coerceAtLeast(0)
                    val w = constraints.maxWidth
                    val h = (constraints.maxHeight - cutPx).coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .testTag(CHAT_PLUS_POPOVER_SCRIM_TAG)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { plusMenu.dismiss() },
                ),
        )
    }

    val actions = remember(isOfflineMode, chatModelHasVision) {
        buildChatPlusMenuActions(isOfflineMode = isOfflineMode, chatModelHasVision = chatModelHasVision)
    }

    AnimatedVisibility(
        visible = plusMenu.open,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = AppSpacing.m)
            .offset {
                val lift = bottomBarHeightPx() + CHAT_PLUS_POPOVER_ANCHOR_GAP.roundToPx() + imeAboveNavPx()
                IntOffset(0, -lift)
            },
        enter = chatPlusPopoverEnter(reduceMotion),
        exit = chatPlusPopoverExit(reduceMotion),
        label = "chatPlusPopover",
    ) {
        val clampModifier = Modifier
            .testTag(CHAT_PLUS_POPOVER_CARD_TAG)
            .width(CHAT_PLUS_POPOVER_WIDTH)
            .layout { measurable, constraints ->
                val gapTwicePx = (CHAT_PLUS_POPOVER_ANCHOR_GAP * 2).roundToPx()
                val availPx = (
                    constraints.maxHeight - topChromeClearancePx -
                        bottomBarHeightPx() - imeAboveNavPx() - gapTwicePx
                    ).coerceAtLeast(CHAT_PLUS_POPOVER_MIN_HEIGHT.roundToPx())
                val maxH = minOf(constraints.maxHeight, availPx)
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = maxH))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }

        val colors = AppTheme.colors
        val rowContent: @Composable (Color, Color, Color) -> Unit = { textColor, badgeBg, iconTint ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = CHAT_PLUS_POPOVER_VERTICAL_PADDING),
            ) {
                actions.forEach { action ->
                    ChatPlusPopoverRow(
                        icon = clayIconOf(action),
                        label = stringResource(action.labelRes()),
                        textColor = textColor,
                        badgeBackground = badgeBg,
                        iconTint = iconTint,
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

        if (wpFrosted != null) {
            val textColor = if (wpBottomDark) OnGlass.PrimaryOnDark else OnGlass.PrimaryOnLight
            val badgeBg = if (wpBottomDark) Palette.White.copy(alpha = 0.14f) else colors.accent.primary.copy(alpha = 0.14f)
            val iconTint = if (wpBottomDark) OnGlass.PrimaryOnDark else colors.accent.text
            GlassBackdrop(
                blurred = wpFrosted,
                dark = wpBottomDark,
                shape = AppShapes.overlay,
                divider = GlassDivider.None,
                modifier = clampModifier.clip(AppShapes.overlay),
            ) {
                rowContent(textColor, badgeBg, iconTint)
            }
        } else {
            val cardModifier = if (colors.isDark) {
                clampModifier
                    .clip(AppShapes.overlay)
                    .background(colors.surface.raised)
                    .border(1.dp, colors.surface.stroke, AppShapes.overlay)
            } else {
                clampModifier
                    .shadow(8.dp, AppShapes.overlay, clip = false)
                    .clip(AppShapes.overlay)
                    .background(colors.surface.raised.copy(alpha = 0.96f))
                    .border(0.5.dp, colors.surface.stroke, AppShapes.overlay)
            }
            Box(cardModifier) {
                rowContent(colors.text.primary, colors.surface.sunken, colors.accent.text)
            }
        }
    }
}

@Composable
private fun ChatPlusPopoverRow(
    icon: ImageVector,
    label: String,
    textColor: Color,
    badgeBackground: Color,
    iconTint: Color,
    onClick: () -> Unit,
) {
    val haptics = LocalAppHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(CHAT_PLUS_POPOVER_ROW_HEIGHT)
            .clickable(role = Role.Button) {
                haptics.selection()
                onClick()
            }
            .padding(
                start = CHAT_PLUS_POPOVER_ROW_START_PADDING,
                end = CHAT_PLUS_POPOVER_ROW_END_PADDING,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(CHAT_PLUS_POPOVER_ICON_BADGE_SIZE)
                .clip(CircleShape)
                .background(badgeBackground),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(CHAT_PLUS_POPOVER_ICON_SIZE),
            )
        }
        Spacer(Modifier.width(CHAT_PLUS_POPOVER_ICON_LABEL_GAP))
        Text(
            text = label,
            style = AppTypography.bodyEmphasis,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun clayIconOf(action: ChatPlusMenuAction): ImageVector = when (action) {
    ChatPlusMenuAction.FUTURE_MEET -> AppPanelIcons.FutureMeet
    ChatPlusMenuAction.MEET -> AppPanelIcons.Meet
    ChatPlusMenuAction.GIFT -> AppPanelIcons.Gift
    ChatPlusMenuAction.RED_PACKET -> AppPanelIcons.RedPacket
    ChatPlusMenuAction.STICKER -> AppPanelIcons.Sticker
    ChatPlusMenuAction.PHOTO -> AppPanelIcons.Photo
}
