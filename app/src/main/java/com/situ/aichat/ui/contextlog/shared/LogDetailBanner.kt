package com.situ.aichat.ui.contextlog.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

private val BannerShape = RoundedCornerShape(16.dp)

/**
 * 完整内容记录关闭时的温润顶条（卷二 §4.1 锁定·暖陶/琉璃双脸共用）。
 * 含内联开关槽（暖陶 `AppSwitch` / 琉璃 `LiuliSwitch`）+ 48dp 关闭钮 `×` + 减动效门控退出动画。
 */
@Composable
fun LogDetailBanner(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    switchSlot: @Composable () -> Unit,
) {
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val colors = AppTheme.colors
    val dismissLabel = stringResource(R.string.slog_detail_banner_dismiss)

    AnimatedVisibility(
        visible = visible,
        enter = EnterTransition.None,
        exit = if (reduceMotion) {
            ExitTransition.None
        } else {
            fadeOut(tween(180)) + shrinkVertically(animationSpec = AppMotion.gentleSpring())
        },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = AppSpacing.s)
                .clip(BannerShape)
                .background(colors.status.infoContainer)
                .border(1.dp, colors.status.onInfo.copy(alpha = 0.18f), BannerShape)
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.slog_detail_banner_title),
                    style = AppTypography.secondary.copy(fontWeight = FontWeight(600)),
                    color = colors.status.onInfo,
                )
                Text(
                    text = stringResource(R.string.slog_detail_banner_desc),
                    style = AppTypography.caption,
                    color = colors.status.onInfo.copy(alpha = 0.85f),
                )
            }
            Spacer(Modifier.width(AppSpacing.s))
            switchSlot()
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = dismissLabel) {
                        haptics.selection()
                        onDismiss()
                    }
                    .semantics { contentDescription = dismissLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppActionIcons.Close,
                    contentDescription = null,
                    tint = colors.status.onInfo,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
