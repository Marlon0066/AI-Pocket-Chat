package com.situ.aichat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

internal val WARM_PICKER_PILL_SHAPE = RoundedCornerShape(12.dp)
private val PICKER_ITEM_SHAPE = RoundedCornerShape(16.dp)
private val INLINE_TAG_SHAPE = RoundedCornerShape(6.dp)

/** 暖陶舒展模型选择条（上下结构，100% 宽度，模型全称最多 2 行完整展示）。 */
@Composable
internal fun WarmModelPickerRow(
    title: String,
    subtitle: String?,
    assigned: ApiConfigEntity?,
    activeConfig: ApiConfigEntity?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isMixed: Boolean = false,
    footnote: String? = null,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    Column(modifier = modifier.fillMaxWidth().padding(vertical = AppSpacing.m)) {
        Text(text = title, style = AppTypography.settingsRowTitle, color = colors.text.primary)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(text = subtitle, style = AppTypography.settingsRowSubtitle, color = colors.text.secondary)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(WARM_PICKER_PILL_SHAPE)
                .background(colors.surface.sunken)
                .then(
                    if (colors.isDark) Modifier.border(1.dp, colors.surface.stroke, WARM_PICKER_PILL_SHAPE)
                    else Modifier,
                )
                .clickable(role = Role.Button) { haptics.selection(); onClick() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    isMixed -> {
                        Text(stringResource(R.string.api_fn_mixed_label), style = AppTypography.label, color = colors.accent.text)
                        Text(stringResource(R.string.api_picker_mixed_hint), style = AppTypography.caption, color = colors.text.secondary)
                    }
                    assigned == null -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WarmSmallTag(stringResource(R.string.api_fn_follow_active), colors.accent.container, colors.accent.onContainer)
                            Text(
                                text = activeConfig?.modelName ?: stringResource(R.string.settings_api_not_configured),
                                style = AppTypography.label,
                                color = colors.text.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (activeConfig != null) {
                            Text(
                                text = stringResource(R.string.api_picker_follow_sync, activeConfig.providerName),
                                style = AppTypography.caption,
                                color = colors.text.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    else -> {
                        val tags = assigned.resolvedCapabilityTags().map { stringResource(it.labelRes) }
                        val meta = (listOf(assigned.providerName) + tags).joinToString(" · ")
                        Text(assigned.modelName, style = AppTypography.label, color = colors.text.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(meta, style = AppTypography.caption, color = colors.text.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(AppActionIcons.ChevronDown, contentDescription = null, tint = colors.text.tertiary, modifier = Modifier.size(14.dp))
        }
        if (!footnote.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text = footnote, style = AppTypography.caption, color = colors.text.secondary)
        }
    }
}

/** 暖陶底部半屏模型选择弹层（全宽、模型全称最多 2 行、置顶「跟随主力」）。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ApiModelPickerSheet(
    targetTitle: String,
    targetSubtitle: String?,
    configs: List<ApiConfigEntity>,
    activeConfig: ApiConfigEntity?,
    selectedUuid: String?,
    isMixed: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    AppSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        title = stringResource(R.string.api_picker_title, targetTitle),
        onClose = onDismiss,
    ) {
        if (!targetSubtitle.isNullOrBlank()) {
            Text(
                text = targetSubtitle,
                style = AppTypography.secondary,
                color = colors.text.secondary,
                modifier = Modifier.padding(horizontal = AppSpacing.screenGutter, vertical = AppSpacing.xs),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "follow-active") {
                val followSelected = selectedUuid == null && !isMixed
                WarmPickerOptionCard(
                    selected = followSelected,
                    onClick = { haptics.selection(); onSelect(null); onDismiss() },
                ) {
                    Text(
                        text = stringResource(R.string.api_fn_follow_active),
                        style = AppTypography.label,
                        color = if (followSelected) colors.accent.onContainer else colors.text.primary,
                    )
                    Text(
                        text = activeConfig?.let {
                            stringResource(R.string.api_picker_current_primary, it.providerName, it.modelName)
                        } ?: stringResource(R.string.api_picker_no_primary),
                        style = AppTypography.secondary,
                        color = colors.text.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            items(configs, key = { it.uuid }) { cfg ->
                val isSelected = selectedUuid == cfg.uuid
                val tags = cfg.resolvedCapabilityTags()
                WarmPickerOptionCard(
                    selected = isSelected,
                    onClick = { haptics.selection(); onSelect(cfg.uuid); onDismiss() },
                ) {
                    Text(
                        text = cfg.modelName,
                        style = AppTypography.label,
                        color = if (isSelected) colors.accent.onContainer else colors.text.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = cfg.providerName,
                            style = AppTypography.caption,
                            color = colors.text.secondary,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        if (cfg.isActive) {
                            WarmSmallTag(stringResource(R.string.api_primary_badge), colors.status.successContainer, colors.status.onSuccess)
                        }
                        tags.forEach { tag ->
                            WarmSmallTag(
                                text = stringResource(tag.labelRes),
                                bg = if (tag.isVision) colors.status.infoContainer else colors.surface.raised,
                                fg = if (tag.isVision) colors.status.onInfo else colors.text.secondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WarmPickerOptionCard(
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(PICKER_ITEM_SHAPE)
            .background(if (selected) colors.accent.container else colors.surface.sunken)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) colors.accent.primary else colors.surface.stroke,
                shape = PICKER_ITEM_SHAPE,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            Icon(AppActionIcons.Check, contentDescription = null, tint = colors.accent.text, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun WarmSmallTag(text: String, bg: Color, fg: Color) {
    Text(
        text = text,
        style = AppTypography.caption,
        color = fg,
        modifier = Modifier.clip(INLINE_TAG_SHAPE).background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
