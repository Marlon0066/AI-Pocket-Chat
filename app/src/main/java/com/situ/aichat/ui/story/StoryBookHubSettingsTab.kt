@file:OptIn(ExperimentalMaterial3Api::class)

package com.situ.aichat.ui.story

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryGlobalCraftValues
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppDialogTone
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 人物与设定 Tab 的全部回调。 */
internal class StoryHubSettingsCallbacks(
    val onOpenField: (StoryEditableField) -> Unit,
    val onOpenGlobalSettings: () -> Unit,
    val onUpdateDraft: (((StorySettingsDraft) -> StorySettingsDraft)) -> Unit,
    val onSaveRole: (StoryCharacterRoleEntity) -> Unit,
    val onDeleteRole: (String) -> Unit,
    val onDraftPersona: (suspend (role: StoryCharacterRoleEntity, name: String, description: String) -> String?)?,
    val onWorldInfoChange: (Boolean) -> Unit,
    val onSaveTemplate: (String) -> Unit,
    val onArchive: () -> Unit,
    val onDelete: () -> Unit,
    val onContinue: () -> Unit,
    val onRestart: () -> Unit,
)

/**
 * 剧组手账 Tab 2「人物与设定」（故事重构卷三 §4.2）：
 * 80/20 双层渐进披露写作偏好 + 参演角色 + 世界书联动（有书才显）+ 创作与管理（6 项 + 存模板 + 归档/删除）。
 */
internal fun LazyListScope.storyHubSettingsItems(
    story: StoryEntity,
    draft: StorySettingsDraft,
    roles: List<StoryCharacterRoleEntity>,
    globals: StoryGlobalCraftValues,
    hasWorldBooks: Boolean,
    templateCount: Int,
    callbacks: StoryHubSettingsCallbacks,
) {
    item(key = "settings_craft") { CraftGroup(story, globals, callbacks.onOpenField) }
    item(key = "settings_roles") {
        StoryRolesSection(story.id, roles, callbacks.onSaveRole, callbacks.onDeleteRole, callbacks.onDraftPersona)
    }
    if (hasWorldBooks) {
        item(key = "settings_worldbook") { WorldBookToggleGroup(story, callbacks.onWorldInfoChange) }
    }
    item(key = "settings_serial") { SerialManageGroup(story, draft, templateCount, callbacks) }
}

/** 写作偏好组：高频 4 项明面 + 低频 3 项默认折叠手风琴带自定义计数徽章。 */
@Composable
private fun CraftGroup(
    story: StoryEntity,
    globals: StoryGlobalCraftValues,
    onOpenField: (StoryEditableField) -> Unit,
) {
    val prompts = rememberStoryPrompts(story)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val customizedCount = storyHubCustomizedAdvancedCount(story, prompts)
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200, easing = FastOutSlowInEasing),
        label = "advancedCraftArrow",
    )

    SettingsGroup(stringResource(R.string.story_hub_group_craft)) {
        storyHubPrimaryCraftFields.forEachIndexed { index, field ->
            if (index > 0) RowDivider()
            CraftRow(
                label = stringResource(field.titleRes),
                trailing = { HubValueLabel(field.valueLabel(story, globals, prompts)) },
                onClick = { onOpenField(field) },
            )
        }
        RowDivider()
        AdvancedCraftAccordionHeader(
            customizedCount = customizedCount,
            arrowRotation = rotation,
            onToggle = {
                haptics.light()
                expanded = !expanded
            },
        )
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically(tween(200)) + fadeOut(tween(150)),
        ) {
            Column {
                storyHubAdvancedCraftFields.forEach { field ->
                    RowDivider()
                    CraftRow(
                        label = stringResource(field.titleRes),
                        trailing = { HubValueLabel(field.valueLabel(story, globals, prompts)) },
                        onClick = { onOpenField(field) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AdvancedCraftAccordionHeader(
    customizedCount: Int,
    arrowRotation: Float,
    onToggle: () -> Unit,
) {
    val c = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.story_hub_advanced_craft_toggle), style = AppTheme.typography.body, color = c.text.primary)
            Text(
                stringResource(R.string.story_hub_advanced_craft_sub),
                style = AppTypography.caption.copy(fontSize = 11.sp),
                color = c.text.tertiary,
            )
        }
        val badge = if (customizedCount > 0) {
            stringResource(R.string.story_hub_advanced_craft_custom_count, customizedCount)
        } else {
            stringResource(R.string.story_hub_advanced_craft_all_default)
        }
        HubTagChip(badge, highlighted = customizedCount > 0)
        Icon(
            AppActionIcons.ChevronDown,
            contentDescription = null,
            tint = c.text.tertiary,
            modifier = Modifier.size(18.dp).rotate(arrowRotation),
        )
    }
}

@Composable
private fun CraftRow(label: String, trailing: @Composable () -> Unit, onClick: () -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = AppTheme.typography.body, color = c.text.primary)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { trailing() }
        Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = c.text.tertiary)
    }
}

/** 世界书联动组（仅当绑定角色挂有世界书时渲染）。 */
@Composable
private fun WorldBookToggleGroup(story: StoryEntity, onWorldInfoChange: (Boolean) -> Unit) {
    SettingsGroup(stringResource(R.string.story_hub_group_toggles)) {
        SwitchRow(
            title = stringResource(R.string.story_settings_world_title),
            subtitle = stringResource(R.string.story_settings_world_sub),
            checked = story.worldInfoEnabled,
            onChange = onWorldInfoChange,
        )
    }
}

/** 创作与管理组：6 项创作设定 + 存模板 + 完结归档 + 删除本书 + 全局写作偏好指路链；仅完结书卡外显示续写/重开。 */
@Composable
private fun SerialManageGroup(
    story: StoryEntity,
    d: StorySettingsDraft,
    templateCount: Int,
    cb: StoryHubSettingsCallbacks,
) {
    var confirmDelete by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroup(
            header = stringResource(R.string.story_hub_group_serial),
            footer = stringResource(R.string.story_settings_creative_footer),
        ) {
            StoryHubCreativeRows(d, cb.onUpdateDraft, templateCount, story.title, cb.onSaveTemplate)
            RowDivider()
            NavRow(stringResource(R.string.story_hub_archive_row), "", onClick = cb.onArchive)
            RowDivider()
            DangerRow(stringResource(R.string.story_hub_delete_row)) { confirmDelete = true }
            RowDivider()
            GlobalPrefsLink(cb.onOpenGlobalSettings)
        }
        if (storyHubShowCompletedOps(story)) {
            CompletedOpsButtons(cb.onContinue, cb.onRestart)
        }
    }

    if (confirmDelete) {
        AppDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.story_hub_delete_title),
            body = stringResource(R.string.story_hub_delete_body),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = { confirmDelete = false; cb.onDelete() },
            confirmTone = AppDialogTone.Danger,
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun DangerRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = AppTheme.typography.body, color = AppTheme.colors.status.onError, modifier = Modifier.weight(1f))
        Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = AppTheme.colors.status.onError)
    }
}

@Composable
private fun CompletedOpsButtons(onContinue: () -> Unit, onRestart: () -> Unit) {
    val c = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppButton(onClick = onContinue, style = AppButtonStyle.Primary, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.story_settings_continue))
        }
        AppButton(onClick = onRestart, style = AppButtonStyle.Tonal, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.story_settings_restart))
        }
        Text(stringResource(R.string.story_settings_ops_footer_completed), style = AppTheme.typography.secondary, color = c.text.secondary)
    }
}

@Composable
private fun GlobalPrefsLink(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            stringResource(R.string.story_hub_global_prefs_row),
            style = AppTheme.typography.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = AppTheme.colors.accent.text,
        )
    }
}
