package com.situ.aichat.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.util.QrCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val WARM_PILL_SHAPE = RoundedCornerShape(percent = 50)
internal val WARM_TAG_SHAPE = RoundedCornerShape(6.dp)
private const val EXPORT_QR_SIZE = 640

/** 可点击刷新余额胶囊（只读：DeepSeek ¥ / OpenRouter $，低于 10 走红标）。 */
@Composable
internal fun WarmBalancePill(balance: ApiBalanceResult, onRefresh: () -> Unit) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val low = balance.isLowBalance()
    val text = formatBalanceText(balance) ?: return
    val refreshCd = stringResource(R.string.api_balance_refresh)
    val interaction = remember { MutableInteractionSource() }
    val bg = if (low) colors.status.errorContainer else colors.surface.sunken
    val fg = if (low) colors.status.onError else colors.text.secondary
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .semantics { contentDescription = refreshCd }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { haptics.light(); onRefresh() },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(WARM_PILL_SHAPE)
                .background(bg)
                .indication(interaction, LocalIndication.current)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = text, style = AppTypography.captionNumeric, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(AppActionIcons.Refresh, contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
        }
    }
}

/** 余额文案单源格式化（DeepSeek ¥%.2f / OpenRouter $%.2f/$%.2f + 剩余或已用）。 */
@Composable
internal fun formatBalanceText(balance: ApiBalanceResult): String? = when (balance) {
    is ApiBalanceResult.DeepSeek -> "¥%.2f".format(balance.totalBalance)
    is ApiBalanceResult.OpenRouter -> {
        val limit = balance.limit
        if (limit != null) {
            val base = "\$%.2f/\$%.2f".format(balance.usage, limit)
            val rem = balance.limitRemaining
            if (rem != null) "$base · ${stringResource(R.string.api_balance_remaining, "\$%.2f".format(rem))}" else base
        } else {
            stringResource(R.string.api_balance_used, "\$%.2f".format(balance.usage))
        }
    }
    ApiBalanceResult.Unsupported, ApiBalanceResult.Failed -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WarmCapabilityBadges(cfg: ApiConfigEntity, isDetecting: Boolean) {
    val colors = AppTheme.colors
    if (isDetecting) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppLoadingRing(size = AppLoadingRingSize.Small)
            Text(stringResource(R.string.api_capability_detecting), style = AppTypography.secondary, color = colors.text.secondary)
        }
        return
    }
    val tags = cfg.resolvedCapabilityTags()
    if (tags.isEmpty()) {
        Text(stringResource(R.string.api_capability_none_detected), style = AppTypography.secondary, color = colors.text.secondary)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        tags.forEach { tag ->
            WarmCapabilityChip(
                text = stringResource(tag.labelRes),
                bg = if (tag.isVision) colors.status.infoContainer else colors.accent.container,
                fg = if (tag.isVision) colors.status.onInfo else colors.accent.onContainer,
            )
        }
    }
}

/** 紧贴模型名输入行正下方的静态已知模型能力芯片行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WarmKnownCapabilityRow(model: String, modifier: Modifier = Modifier) {
    val tags = knownCapabilityTags(model) ?: return
    val colors = AppTheme.colors
    if (tags.isEmpty()) {
        Text(
            text = stringResource(R.string.api_capability_known_none),
            style = AppTypography.caption,
            color = colors.text.secondary,
            modifier = modifier.padding(top = 6.dp),
        )
        return
    }
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.api_capability_known_prefix),
            style = AppTypography.caption,
            color = colors.text.secondary,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        tags.forEach { tag ->
            WarmCapabilityChip(
                text = stringResource(tag.labelRes),
                bg = if (tag.isVision) colors.status.infoContainer else colors.accent.container,
                fg = if (tag.isVision) colors.status.onInfo else colors.accent.onContainer,
            )
        }
    }
}

@Composable
private fun WarmCapabilityChip(text: String, bg: Color, fg: Color) {
    Text(
        text = text,
        style = AppTypography.caption,
        color = fg,
        modifier = Modifier.clip(WARM_TAG_SHAPE).background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** 导出配置二维码弹窗（640px 位图后台编码 + 等尺寸白底占位 + 必留红字明文密钥警示）。 */
@Composable
internal fun ExportQrDialog(payload: String, onDismiss: () -> Unit) {
    val colors = AppTheme.colors
    val qr by produceState<ImageBitmap?>(initialValue = null, payload) {
        value = withContext(Dispatchers.Default) {
            QrCodec.encode(payload, EXPORT_QR_SIZE).asImageBitmap()
        }
    }
    AppDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.api_export_qr_title),
        confirmText = stringResource(R.string.action_close),
        onConfirm = onDismiss,
        content = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bitmap = qr
                if (bitmap != null) {
                    Image(bitmap, contentDescription = stringResource(R.string.api_export_qr_title), modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White))
                }
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.api_export_qr_warning), style = AppTypography.secondary, color = colors.status.onError)
            }
        },
    )
}

@Composable
internal fun WarmSectionHeaderWithPill(title: String, actionLabel: String, onAction: () -> Unit) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = AppTypography.bodyEmphasis, color = colors.text.primary, modifier = Modifier.semantics { heading() })
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { haptics.light(); onAction() },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text = actionLabel, style = AppTypography.label, color = colors.accent.onContainer,
                modifier = Modifier
                    .clip(WARM_PILL_SHAPE)
                    .background(colors.accent.container)
                    .indication(interaction, LocalIndication.current)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
