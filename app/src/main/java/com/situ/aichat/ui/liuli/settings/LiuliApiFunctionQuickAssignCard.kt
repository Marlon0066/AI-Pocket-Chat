package com.situ.aichat.ui.liuli.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.ApiConfigEntity
import com.situ.aichat.data.model.ApiFunction
import com.situ.aichat.data.model.ApiFunctionCategory
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliMenuEntry
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliMenuRow
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.settings.ApiFunctionGroup
import com.situ.aichat.ui.settings.FunctionVisionHint
import com.situ.aichat.ui.settings.GroupAssignmentState
import com.situ.aichat.ui.settings.categoryLabel
import com.situ.aichat.ui.settings.chatVisionFootnote
import com.situ.aichat.ui.settings.imageVisionFootnote
import com.situ.aichat.ui.settings.resolveGroupSelection
import com.situ.aichat.ui.settings.subtitleRes
import com.situ.aichat.ui.settings.titleRes

/**
 * 琉璃版 AI 功能「3 大类快速分工 + 折叠 15 项精细指定」分组组件（卷二 §4.4）。
 * 同组下一次最多展开 1 个下拉菜单，避免弹窗重叠。
 */
@Composable
fun LiuliApiFunctionQuickAssignCard(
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
                val displayValue = when (state) {
                    is GroupAssignmentState.Uniform -> {
                        val cfg = state.configUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
                        cfg?.let { "${it.providerName} ${it.modelName}" } ?: followActiveLabel
                    }
                    GroupAssignmentState.Mixed -> mixedLabel
                }
                val key = "group_${group.name}"
                LiuliMenuRow(
                    title = stringResource(group.titleRes()),
                    subtitle = stringResource(group.subtitleRes()),
                    value = displayValue,
                    options = buildList {
                        add(
                            LiuliMenuEntry(
                                text = followActiveLabel,
                                selected = state is GroupAssignmentState.Uniform && selectedUuid == null,
                                onClick = { onSelectGroup(group, null); expandedKey = null },
                            ),
                        )
                        configs.forEach { cfg ->
                            add(
                                LiuliMenuEntry(
                                    text = "${cfg.providerName} ${cfg.modelName}",
                                    selected = selectedUuid == cfg.uuid,
                                    onClick = { onSelectGroup(group, cfg.uuid); expandedKey = null },
                                ),
                            )
                        }
                    },
                    expanded = expandedKey == key,
                    onExpandedChange = { open -> expandedKey = if (open) key else null },
                    divider = index > 0,
                )
            }

            LiuliRowBase(
                onClick = {
                    haptics.selection()
                    fineExpanded = !fineExpanded
                    expandedKey = null
                },
                minHeight = 48.dp,
                divider = true,
                verticalPadding = 12.dp,
            ) {
                Text(
                    text = stringResource(R.string.api_fn_fine_expand_title),
                    style = AppTypography.body.copy(fontSize = 14.sp, fontWeight = FontWeight.W500),
                    color = colors.accent.text,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (fineExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown,
                    contentDescription = null,
                    tint = colors.accent.text,
                    modifier = Modifier.size(14.dp),
                )
            }

            if (onOpenFullTable != null) {
                LiuliNavRow(
                    title = stringResource(R.string.api_fn_open_full_table),
                    onClick = onOpenFullTable,
                    divider = true,
                )
            }
        }

        val fineList = @Composable {
            Column(Modifier.fillMaxWidth()) {
                ApiFunctionCategory.entries.forEach { category ->
                    LiuliGroup(header = categoryLabel(category)) {
                        category.functions.forEachIndexed { index, fn ->
                            val assignedUuid = assignments[fn]
                            val assigned = assignedUuid?.let { id -> configs.firstOrNull { it.uuid == id } }
                            val fnKey = "fn_${fn.name}"
                            LiuliMenuRow(
                                title = fn.displayName,
                                subtitle = fn.subtitle,
                                value = assigned?.let { "${it.providerName} ${it.modelName}" } ?: followActiveLabel,
                                options = buildList {
                                    add(
                                        LiuliMenuEntry(
                                            text = followActiveLabel,
                                            selected = assigned == null,
                                            onClick = { onSelectFunction(fn, null); expandedKey = null },
                                        ),
                                    )
                                    configs.forEach { cfg ->
                                        add(
                                            LiuliMenuEntry(
                                                text = "${cfg.providerName} ${cfg.modelName}",
                                                selected = assigned?.uuid == cfg.uuid,
                                                onClick = { onSelectFunction(fn, cfg.uuid); expandedKey = null },
                                            ),
                                        )
                                    }
                                },
                                expanded = expandedKey == fnKey,
                                onExpandedChange = { open -> expandedKey = if (open) fnKey else null },
                                divider = index > 0,
                            )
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
