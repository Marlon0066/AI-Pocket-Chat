package com.situ.aichat.ui.settings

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiProviderType
import com.situ.aichat.data.remote.llm.ApiBalanceResult
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppIconButton
import com.situ.aichat.ui.designsystem.AppListDivider
import com.situ.aichat.ui.designsystem.AppMenu
import com.situ.aichat.ui.designsystem.AppMenuItem
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface

/** 暖陶减负版已保存 API 配置卡（§4.4 #3：顶行余额胶囊 + 单 `···` 菜单，全宽模型名，底栏设为主力/兜底 + 编辑 ›）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApiConfigCard(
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
    val haptics = LocalAppHaptics.current
    var menuOpen by remember { mutableStateOf(false) }
    val supportsBalance = ApiProviderType.fromRaw(cfg.providerTypeRaw).supportsBalance()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appCardSurface()
            .then(
                if (cfg.isActive) Modifier.border(1.dp, colors.accent.primary.copy(alpha = 0.45f), AppShapes.medium)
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
                        WarmBalancePill(balance = balance, onRefresh = onRefreshBalance)
                    }
                }
                if (cfg.isActive) {
                    Row(
                        modifier = Modifier
                            .clip(WARM_PILL_SHAPE)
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
                    AppIconButton(
                        icon = AppTopBarIcons.More,
                        contentDescription = stringResource(R.string.api_more),
                        onClick = { menuOpen = true },
                    )
                    AppMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                        AppMenuItem(
                            text = stringResource(R.string.api_capability_redetect_full),
                            leadingIcon = AppActionIcons.Refresh,
                            enabled = !isDetecting,
                            onClick = { menuOpen = false; onRedetect() },
                        )
                        if (supportsBalance) {
                            AppMenuItem(
                                text = stringResource(R.string.api_balance_refresh),
                                leadingIcon = AppActionIcons.Refresh,
                                onClick = { menuOpen = false; onRefreshBalance() },
                            )
                        }
                        AppMenuItem(
                            text = stringResource(R.string.api_duplicate),
                            leadingIcon = AppActionIcons.Copy,
                            onClick = { menuOpen = false; onClone() },
                        )
                        AppMenuItem(
                            text = stringResource(R.string.api_export_qr),
                            leadingIcon = Icons.Filled.QrCode2,
                            onClick = { menuOpen = false; onExportQr() },
                        )
                        AppMenuItem(
                            text = stringResource(R.string.api_delete_config),
                            leadingIcon = AppActionIcons.Delete,
                            danger = true,
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }

            Text(
                text = cfg.modelName,
                style = AppTypography.bodyEmphasis,
                color = colors.text.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            WarmCapabilityBadges(cfg = cfg, isDetecting = isDetecting)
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

        AppListDivider(startInset = 0.dp)
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!cfg.isActive) {
                val activateInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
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
                            .clip(WARM_PILL_SHAPE)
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
                    .clip(WARM_TAG_SHAPE)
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
