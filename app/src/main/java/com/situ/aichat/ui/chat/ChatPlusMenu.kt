package com.situ.aichat.ui.chat

import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.MessageEntity
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.designsystem.AppSpacing

/** 聊天「+」悬浮小窗 6 项动作（按 2026-11-29 用户拍板自上而下锁定顺序：高频靠拇指在最下方）。 */
enum class ChatPlusMenuAction {
    FUTURE_MEET, // 约见面
    MEET,        // 见面
    GIFT,        // 送礼
    RED_PACKET,  // 红包
    STICKER,     // 表情
    PHOTO,       // 照片
}

/** 纯函数（单源锁定·双脸共用）：按场景过滤并输出自上而下严格顺序的可见动作列表。 */
internal fun buildChatPlusMenuActions(
    isOfflineMode: Boolean,
    chatModelHasVision: Boolean,
): List<ChatPlusMenuAction> = buildList(6) {
    if (!isOfflineMode) {
        add(ChatPlusMenuAction.FUTURE_MEET)
        add(ChatPlusMenuAction.MEET)
        add(ChatPlusMenuAction.GIFT)
        add(ChatPlusMenuAction.RED_PACKET)
    }
    add(ChatPlusMenuAction.STICKER)
    if (!isOfflineMode && chatModelHasVision) {
        add(ChatPlusMenuAction.PHOTO)
    }
}

/** 聊天「+」悬浮小窗瞬态开关状态（普通 remember；开关绝不强收键盘）。 */
@Stable
class ChatPlusMenuState {
    var open by mutableStateOf(false)
        private set

    fun toggle() {
        open = !open
    }

    fun open() {
        open = true
    }

    fun dismiss() {
        open = false
    }
}

/** 双脸共用的小窗动作派发与焦点策略（图纸 §3.1 / L6）：引用拦截保焦点，正常开弹层先清焦防叠撞。 */
internal fun executeChatPlusMenuAction(
    action: ChatPlusMenuAction,
    plusMenu: ChatPlusMenuState,
    sheets: ChatSheetsState,
    replyTarget: MessageEntity?,
    quoteHint: QuoteTextOnlyHintState,
    onClearFocus: () -> Unit,
    onLaunchPhotoPicker: () -> Unit,
) {
    plusMenu.dismiss()
    val quoteBlocked = replyTarget != null &&
        (action == ChatPlusMenuAction.STICKER || action == ChatPlusMenuAction.PHOTO)
    if (quoteBlocked) {
        quoteHint.trigger()
        return
    }
    onClearFocus()
    when (action) {
        ChatPlusMenuAction.FUTURE_MEET -> sheets.showFutureMeetingSheet = true
        ChatPlusMenuAction.MEET -> sheets.showManualMeetingSheet = true
        ChatPlusMenuAction.GIFT -> sheets.showGiftSheet = true
        ChatPlusMenuAction.RED_PACKET -> sheets.showRedPacketSheet = true
        ChatPlusMenuAction.STICKER -> sheets.showPicker = true
        ChatPlusMenuAction.PHOTO -> onLaunchPhotoPicker()
    }
}

@StringRes
internal fun ChatPlusMenuAction.labelRes(): Int = when (this) {
    ChatPlusMenuAction.FUTURE_MEET -> R.string.chat_plus_future_meet
    ChatPlusMenuAction.MEET -> R.string.chat_plus_meet
    ChatPlusMenuAction.GIFT -> R.string.chat_plus_gift
    ChatPlusMenuAction.RED_PACKET -> R.string.chat_plus_red_packet
    ChatPlusMenuAction.STICKER -> R.string.chat_plus_sticker
    ChatPlusMenuAction.PHOTO -> R.string.chat_plus_photo
}

// ── 双脸共享锁定几何与动效规格（图纸 §4.2 / §9 ②） ──────────────────────────────

internal val CHAT_PLUS_POPOVER_WIDTH = 208.dp
internal val CHAT_PLUS_POPOVER_ROW_HEIGHT = AppSpacing.section // 48dp
internal val CHAT_PLUS_POPOVER_VERTICAL_PADDING = AppSpacing.s // 8dp
internal val CHAT_PLUS_POPOVER_ROW_START_PADDING = AppSpacing.m // 12dp
internal val CHAT_PLUS_POPOVER_ROW_END_PADDING = AppSpacing.l // 16dp
internal val CHAT_PLUS_POPOVER_ICON_BADGE_SIZE = 36.dp
internal val CHAT_PLUS_POPOVER_ICON_SIZE = 20.dp
internal val CHAT_PLUS_POPOVER_ICON_LABEL_GAP = AppSpacing.m // 12dp
internal val CHAT_PLUS_POPOVER_ANCHOR_GAP = AppSpacing.s // 8dp
internal val CHAT_PLUS_POPOVER_MIN_HEIGHT = 96.dp
internal const val MAX_CHAT_IMAGES_PER_PICK = 9
internal const val CHAT_PLUS_POPOVER_SCRIM_TAG = "chat_plus_popover_scrim"
internal const val CHAT_PLUS_POPOVER_CARD_TAG = "chat_plus_popover_card"

internal val ChatPlusPopoverOrigin = TransformOrigin(0.14f, 1.0f)

internal fun chatPlusPopoverEnter(reduceMotion: Boolean): EnterTransition =
    if (reduceMotion) {
        EnterTransition.None
    } else {
        fadeIn(tween(140, easing = AppMotion.EaseOut)) +
            scaleIn(
                animationSpec = AppMotion.gentleSpring(),
                initialScale = 0.72f,
                transformOrigin = ChatPlusPopoverOrigin,
            )
    }

internal fun chatPlusPopoverExit(reduceMotion: Boolean): ExitTransition =
    if (reduceMotion) {
        ExitTransition.None
    } else {
        fadeOut(tween(120, easing = AppMotion.EaseOut)) +
            scaleOut(
                animationSpec = tween(140, easing = AppMotion.EaseOut),
                targetScale = 0.78f,
                transformOrigin = ChatPlusPopoverOrigin,
            )
    }
