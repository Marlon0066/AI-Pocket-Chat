package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliCircleButton
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.designsystem.LiuliPopupMenu
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliSpinner
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.liuliTouchHeight
import com.situ.aichat.ui.settings.formatBalanceText
import com.situ.aichat.ui.settings.isLowBalance
import com.situ.aichat.ui.settings.resolvedCapabilityTags
import com.situ.aichat.ui.settings.supportsBalance
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import com.situ.aichat.util.QrCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CARD_PILL_SHAPE = RoundedCornerShape(percent = 50)
private val CARD_CHIP_SHAPE = RoundedCornerShape(6.dp)
private val ACTION_BUTTON = LiuliPageGeometry.stepperButton
private val ACTION_ICON = LiuliPageGeometry.stepperIcon
private val MENU_OFFSET = DpOffset((-8).dp, 36.dp)
private val MENU_WIDTH_CARD = 168.dp
private const val QR_SIZE = 640

/** 琉璃减负版已保存 API 配置卡（§4.4 #3：顶行余额胶囊 + 单 `···` 菜单，全宽模型名，底栏设为主力/兜底 + 编辑 ›）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiuliApiConfigCard(
    cfg: ApiConfigEntity,
    isDetecting: Boolean,
    isUndetermined: Boolean,
    balance: ApiBalanceResult?,
    functionNames: List<String>,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onClone: () -> Unit,
    onExportQr: () -> Unit,
    onRedetect: () -> Unit,
    onRefreshBalance: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    val haptics = LocalAppHaptics.current
    var menuOpen by remember { mutableStateOf(false) }
    val supportsBalance = ApiProviderType.fromRaw(cfg.providerTypeRaw).supportsBalance()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liuliCardMaterial(LiuliShapes.medium, dark)
            .then(
                if (cfg.isActive) Modifier.border(1.dp, colors.accent.primary.copy(alpha = 0.42f), LiuliShapes.medium)
                else Modifier,
            ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = cfg.providerName,
                        style = AppTypography.secondary.copy(fontWeight = FontWeight(640)),
                        color = colors.text.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (supportsBalance && (balance is ApiBalanceResult.DeepSeek || balance is ApiBalanceResult.OpenRouter)) {
                        LiuliBalancePill(balance = balance, onRefresh = onRefreshBalance)
                    }
                }
                if (cfg.isActive) {
                    Row(
                        modifier = Modifier
                            .clip(CARD_PILL_SHAPE)
                            .background(colors.status.successContainer)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(colors.status.onSuccess))
                        Text(stringResource(R.string.api_primary_badge), style = AppTypography.caption, color = colors.status.onSuccess)
                    }
                }
                Box {
                    Box(Modifier.size(ACTION_BUTTON), contentAlignment = Alignment.Center) {
                        LiuliCircleButton(
                            onClick = { menuOpen = true },
                            contentDescription = stringResource(R.string.api_more),
                            size = ACTION_BUTTON,
                        ) {
                            Icon(AppTopBarIcons.More, contentDescription = null, modifier = Modifier.size(ACTION_ICON))
                        }
                    }
                    LiuliPopupMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        width = MENU_WIDTH_CARD,
                        offset = MENU_OFFSET,
                        items = buildList {
                            add(
                                LiuliMenuEntry(
                                    text = stringResource(R.string.api_capability_redetect_full),
                                    enabled = !isDetecting,
                                    onClick = onRedetect,
                                ),
                            )
                            if (supportsBalance) {
                                add(LiuliMenuEntry(text = stringResource(R.string.api_balance_refresh), onClick = onRefreshBalance))
                            }
                            add(LiuliMenuEntry(text = stringResource(R.string.api_duplicate), onClick = onClone))
                            add(LiuliMenuEntry(text = stringResource(R.string.api_export_qr), onClick = onExportQr))
                            add(LiuliMenuEntry(text = stringResource(R.string.api_delete_config), danger = true, onClick = onDelete))
                        },
                    )
                }
            }

            Text(
                text = cfg.modelName,
                style = AppTypography.bodyEmphasis,
                color = colors.text.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            LiuliCapabilityBadges(cfg = cfg, isDetecting = isDetecting)
            if (isUndetermined) {
                Text(stringResource(R.string.api_detection_hint), style = AppTypography.secondary, color = colors.status.onError)
            }
            if (functionNames.isNotEmpty()) {
                val sep = stringResource(R.string.api_capability_separator)
                Text(
                    text = stringResource(R.string.api_used_for_count, functionNames.size, functionNames.joinToString(sep)),
                    style = AppTypography.secondary,
                    color = colors.text.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = stringResource(R.string.api_used_for_none),
                    style = AppTypography.caption,
                    color = colors.text.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(Modifier.fillMaxWidth().height(0.5.dp).background(LiuliMaterials.divider(dark)))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!cfg.isActive) {
                val activateInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .liuliTouchHeight()
                        .clickable(interactionSource = activateInteraction, indication = null, role = Role.Button) {
                            haptics.light()
                            onActivate()
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = stringResource(R.string.api_set_primary),
                        style = AppTypography.label,
                        color = colors.accent.onContainer,
                        modifier = Modifier
                            .clip(CARD_PILL_SHAPE)
                            .background(colors.accent.container)
                            .indication(activateInteraction, LocalIndication.current)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
            } else {
                Text(
                    text = stringResource(R.string.api_primary_fallback_hint),
                    style = AppTypography.caption,
                    color = colors.text.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CARD_CHIP_SHAPE)
                    .clickable(role = Role.Button) { haptics.light(); onEdit() }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.api_edit), style = AppTypography.label, color = colors.text.secondary)
                Spacer(Modifier.width(2.dp))
                Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = colors.text.secondary, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun LiuliBalancePill(balance: ApiBalanceResult, onRefresh: () -> Unit) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    val haptics = LocalAppHaptics.current
    val low = balance.isLowBalance()
    val text = formatBalanceText(balance) ?: return
    val refreshCd = stringResource(R.string.api_balance_refresh)
    val interaction = remember { MutableInteractionSource() }
    val bg = if (low) colors.status.errorContainer else LiuliMaterials.fieldFill(dark)
    val fg = if (low) colors.status.onError else colors.text.secondary
    Box(
        modifier = Modifier
            .liuliTouchHeight()
            .semantics { contentDescription = refreshCd }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { haptics.light(); onRefresh() },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(CARD_PILL_SHAPE)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiuliCapabilityBadges(cfg: ApiConfigEntity, isDetecting: Boolean) {
    val colors = AppTheme.colors
    if (isDetecting) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiuliSpinner()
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
            val bg = if (tag.isVision) colors.status.infoContainer else colors.accent.container
            val fg = if (tag.isVision) colors.status.onInfo else colors.accent.onContainer
            Text(
                text = stringResource(tag.labelRes),
                style = AppTypography.caption,
                color = fg,
                modifier = Modifier.clip(CARD_CHIP_SHAPE).background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** 配置二维码导出弹窗（640px 位图后台编码 + 等尺寸白底占位 + 必留红字明文密钥警示；须在 LiuliPage 内容层内调用）。 */
@Composable
internal fun LiuliExportQrDialog(payload: String, onDismiss: () -> Unit) {
    val qr by produceState<ImageBitmap?>(initialValue = null, payload) {
        value = withContext(Dispatchers.Default) {
            QrCodec.encode(payload, QR_SIZE).asImageBitmap()
        }
    }
    LiuliDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.api_export_qr_title),
        confirmText = stringResource(R.string.action_close),
        onConfirm = onDismiss,
        content = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bitmap = qr
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.api_export_qr_title),
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(LiuliShapes.small),
                    )
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(LiuliShapes.small).background(Color.White))
                }
                Box(Modifier.size(12.dp))
                Text(stringResource(R.string.api_export_qr_warning), style = AppTypography.secondary, color = AppTheme.colors.status.onError)
            }
        },
    )
}
