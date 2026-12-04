package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.settings.ApiFunctionGroup
import com.situ.aichat.ui.settings.FunctionVisionHint
import com.situ.aichat.ui.settings.GroupAssignmentState
import com.situ.aichat.ui.settings.chatVisionFootnote
import com.situ.aichat.ui.settings.imageVisionFootnote
import com.situ.aichat.ui.settings.resolveGroupSelection
import com.situ.aichat.ui.settings.subtitleRes
import com.situ.aichat.ui.settings.titleRes

/**
 * 琉璃版 AI 功能「3 大类快速分工 + 14 项独立全表单一入口」分组组件。
 * 3 大类采用上下舒展全宽选择条；点击触发宿主 [onPickGroup]（推荐，保证弹层挂在 LiuliPage 内容层）或回退本地弹层。
 */
@Composable
fun LiuliApiFunctionQuickAssignCard(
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
    val validUuids = remember(configs) { configs.map { it.uuid }.toSet() }
    var localPickerGroup by remember { mutableStateOf<ApiFunctionGroup?>(null) }

    LaunchedEffect(configs.isEmpty()) {
        if (configs.isEmpty()) localPickerGroup = null
    }

    val groupFooter = listOfNotNull(
        chatVisionFootnote(chatVisionHint),
        imageVisionFootnote(imageVisionHint),
    ).joinToString("\n").ifBlank { null }

    Column(modifier = modifier.fillMaxWidth()) {
        LiuliGroup(
            header = stringResource(R.string.api_fn_quick_section_title),
            footer = groupFooter,
        ) {
            ApiFunctionGroup.entries.forEachIndexed { index, group ->
                val state = resolveGroupSelection(group, assignments, validUuids)
                val selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid
                val assigned = selectedUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
                LiuliModelPickerRow(
                    title = stringResource(group.titleRes()),
                    subtitle = stringResource(group.subtitleRes()),
                    assigned = assigned,
                    activeConfig = activeConfig,
                    isMixed = state is GroupAssignmentState.Mixed,
                    divider = index > 0,
                    onClick = {
                        if (onPickGroup != null) onPickGroup(group) else localPickerGroup = group
                    },
                )
            }

            if (onOpenFullTable != null) {
                LiuliNavRow(
                    title = stringResource(R.string.api_fn_fine_expand_title),
                    onClick = onOpenFullTable,
                    divider = true,
                )
            }
        }
    }

    localPickerGroup?.let { group ->
        val state = resolveGroupSelection(group, assignments, validUuids)
        val selectedUuid = (state as? GroupAssignmentState.Uniform)?.configUuid
        LiuliApiModelPickerSheet(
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
