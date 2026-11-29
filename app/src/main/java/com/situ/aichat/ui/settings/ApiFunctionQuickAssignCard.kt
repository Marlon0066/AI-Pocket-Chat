package com.situ.aichat.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiFunctionCategory
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDropdownField
import com.situ.aichat.ui.designsystem.AppDropdownMenuItem
import com.situ.aichat.ui.designsystem.AppListDivider
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface

/**
 * 暖陶版 AI 功能「3 大类快速分工 + 折叠 15 项精细指定」独立卡片组件（卷二 §4.4）。
 * 供 `ApiConfigScreen` 与 `ApiFunctionAssignmentScreen` 复用；单组一次最多展开 1 个下拉菜单防重叠。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiFunctionQuickAssignCard(
    configs: List<ApiConfigEntity>,
    activeName: String?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelectGroup: (ApiFunctionGroup, String?) -> Unit,
    onSelectFunction: (ApiFunction, String?) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFullTable: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    var fineExpanded by rememberSaveable { mutableStateOf(false) }
    var expandedKey by remember { mutableStateOf<String?>(null) }

    val followActiveLabel = activeName?.let { stringResource(R.string.api_fn_follow_active_named, it) }
        ?: stringResource(R.string.api_fn_follow_active)
    val mixedLabel = stringResource(R.string.api_fn_mixed_label)
    val validUuids = remember(configs) { configs.map { it.uuid }.toSet() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appCardSurface()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.api_fn_quick_section_title),
                style = AppTypography.label,
                color = colors.text.primary,
            )
            if (onOpenFullTable != null) {
                AppButton(onClick = onOpenFullTable, style = AppButtonStyle.Text) {
                    Text(stringResource(R.string.api_fn_open_full_table))
                }
            }
        }

        ApiFunctionGroup.entries.forEachIndexed { index, group ->
            if (index > 0) AppListDivider(startInset = 0.dp)
            val state = resolveGroupSelection(group, assignments, validUuids)
            val selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid
            val displayValue = when (state) {
                is GroupAssignmentState.Uniform -> {
                    val cfg = state.configUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
                    cfg?.let { "${it.providerName} ${it.modelName}" } ?: followActiveLabel
                }
                GroupAssignmentState.Mixed -> mixedLabel
            }
            val footnote = when (group) {
                ApiFunctionGroup.CONVERSATION_AND_STORY -> chatVisionFootnote(chatVisionHint)
                ApiFunctionGroup.VISION -> imageVisionFootnote(imageVisionHint)
                ApiFunctionGroup.BACKGROUND_AND_DAILY -> null
            }
            val key = "group_${group.name}"
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(group.titleRes()), style = AppTypography.settingsRowTitle, color = colors.text.primary)
                Text(stringResource(group.subtitleRes()), style = AppTypography.settingsRowSubtitle, color = colors.text.secondary)
                AppDropdownField(
                    value = displayValue,
                    expanded = expandedKey == key,
                    onExpandedChange = { open -> expandedKey = if (open) key else null },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppDropdownMenuItem(
                        text = followActiveLabel,
                        selected = state is GroupAssignmentState.Uniform && selectedUuid == null,
                        onClick = { onSelectGroup(group, null); expandedKey = null },
                    )
                    configs.forEach { cfg ->
                        AppDropdownMenuItem(
                            text = "${cfg.providerName} ${cfg.modelName}",
                            selected = selectedUuid == cfg.uuid,
                            onClick = { onSelectGroup(group, cfg.uuid); expandedKey = null },
                        )
                    }
                }
                footnote?.let {
                    Text(it, style = AppTypography.caption, color = colors.text.secondary)
                }
            }
        }

        AppListDivider(startInset = 0.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) {
                    haptics.selection()
                    fineExpanded = !fineExpanded
                    expandedKey = null
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.api_fn_fine_expand_title),
                style = AppTypography.bodyEmphasis,
                color = colors.accent.text,
            )
            Icon(
                imageVector = if (fineExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown,
                contentDescription = null,
                tint = colors.accent.text,
                modifier = Modifier.size(16.dp),
            )
        }

        val fineList = @Composable {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ApiFunctionCategory.entries.forEach { category ->
                    Text(
                        text = categoryLabel(category),
                        style = AppTypography.label,
                        color = colors.text.secondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    category.functions.forEach { fn ->
                        val assignedUuid = assignments[fn]
                        val assigned = assignedUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
                        val fnKey = "fn_${fn.name}"
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(fn.displayName, style = AppTypography.settingsRowTitle, color = colors.text.primary)
                            Text(fn.subtitle, style = AppTypography.caption, color = colors.text.secondary)
                            AppDropdownField(
                                value = assigned?.let { "${it.providerName} ${it.modelName}" } ?: followActiveLabel,
                                expanded = expandedKey == fnKey,
                                onExpandedChange = { open -> expandedKey = if (open) fnKey else null },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                AppDropdownMenuItem(
                                    text = followActiveLabel,
                                    selected = assigned == null,
                                    onClick = { onSelectFunction(fn, null); expandedKey = null },
                                )
                                configs.forEach { cfg ->
                                    AppDropdownMenuItem(
                                        text = "${cfg.providerName} ${cfg.modelName}",
                                        selected = assigned?.uuid == cfg.uuid,
                                        onClick = { onSelectFunction(fn, cfg.uuid); expandedKey = null },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (reduceMotion) {
            if (fineExpanded) fineList()
        } else {
            AnimatedVisibility(
                visible = fineExpanded,
                enter = expandVertically(AppMotion.calmSpring()) + fadeIn(AppMotion.effectMediumSpring()),
                exit = shrinkVertically(AppMotion.calmSpring()) + fadeOut(AppMotion.effectMediumSpring()),
            ) {
                fineList()
            }
        }
    }
}

internal fun ApiFunctionGroup.titleRes(): Int = when (this) {
    ApiFunctionGroup.CONVERSATION_AND_STORY -> R.string.api_fn_group_conv_title
    ApiFunctionGroup.BACKGROUND_AND_DAILY -> R.string.api_fn_group_bg_title
    ApiFunctionGroup.VISION -> R.string.api_fn_group_vision_title
}

internal fun ApiFunctionGroup.subtitleRes(): Int = when (this) {
    ApiFunctionGroup.CONVERSATION_AND_STORY -> R.string.api_fn_group_conv_sub
    ApiFunctionGroup.BACKGROUND_AND_DAILY -> R.string.api_fn_group_bg_sub
    ApiFunctionGroup.VISION -> R.string.api_fn_group_vision_sub
}
