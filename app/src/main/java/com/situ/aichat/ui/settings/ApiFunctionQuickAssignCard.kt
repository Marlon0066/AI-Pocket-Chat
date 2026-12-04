package com.situ.aichat.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppListDivider
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface

/**
 * 暖陶版 AI 功能「3 大类快速分工 + 14 项独立全表单一入口」卡片组件。
 * 3 大类采用上下舒展全宽选择条，点击弹出底部半屏模型选择弹层（或委托宿主 [onPickGroup] 托管）。
 */
@Composable
fun ApiFunctionQuickAssignCard(
    configs: List<ApiConfigEntity>,
    activeConfig: ApiConfigEntity?,
    assignments: Map<ApiFunction, String>,
    chatVisionHint: FunctionVisionHint,
    imageVisionHint: FunctionVisionHint,
    onSelectGroup: (ApiFunctionGroup, String?) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFullTable: (() -> Unit)? = null,
    onPickGroup: ((ApiFunctionGroup) -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val validUuids = remember(configs) { configs.map { it.uuid }.toSet() }
    var localPickerGroup by remember { mutableStateOf<ApiFunctionGroup?>(null) }

    LaunchedEffect(configs.isEmpty()) {
        if (configs.isEmpty()) localPickerGroup = null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appCardSurface()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = stringResource(R.string.api_fn_quick_section_title),
            style = AppTypography.label,
            color = colors.text.primary,
            modifier = Modifier.padding(bottom = 4.dp),
        )

        ApiFunctionGroup.entries.forEachIndexed { index, group ->
            if (index > 0) AppListDivider(startInset = 0.dp)
            val state = resolveGroupSelection(group, assignments, validUuids)
            val selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid
            val assigned = selectedUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
            val footnote = when (group) {
                ApiFunctionGroup.CONVERSATION_AND_STORY -> chatVisionFootnote(chatVisionHint)
                ApiFunctionGroup.VISION -> imageVisionFootnote(imageVisionHint)
                ApiFunctionGroup.BACKGROUND_AND_DAILY -> null
            }
            WarmModelPickerRow(
                title = stringResource(group.titleRes()),
                subtitle = stringResource(group.subtitleRes()),
                assigned = assigned,
                activeConfig = activeConfig,
                isMixed = state is GroupAssignmentState.Mixed,
                footnote = footnote,
                onClick = {
                    if (onPickGroup != null) onPickGroup(group) else localPickerGroup = group
                },
            )
        }

        if (onOpenFullTable != null) {
            AppListDivider(startInset = 0.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) {
                        haptics.light()
                        onOpenFullTable()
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
                    imageVector = AppActionIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.accent.text,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }

    localPickerGroup?.let { group ->
        val state = resolveGroupSelection(group, assignments, validUuids)
        val selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid
        ApiModelPickerSheet(
            targetTitle = stringResource(group.titleRes()),
            targetSubtitle = stringResource(group.subtitleRes()),
            configs = configs,
            activeConfig = activeConfig,
            selectedUuid = selectedUuid,
            isMixed = state is GroupAssignmentState.Mixed,
            onSelect = { uuid -> onSelectGroup(group, uuid) },
            onDismiss = { localPickerGroup = null },
        )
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
