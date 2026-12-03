package com.situ.aichat.ui.liuli.story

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.StoryCharacterRoleEntity
import com.situ.aichat.data.local.entity.StoryEntity
import com.situ.aichat.story.StoryEditableField
import com.situ.aichat.story.StoryFieldValueLabel
import com.situ.aichat.story.StoryGlobalCraftValues
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppProfileIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.page.LiuliDangerRow
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.liuli.page.LiuliRowTitleColumn
import com.situ.aichat.ui.liuli.page.LiuliTextActionRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.story.HubTagChip
import com.situ.aichat.ui.story.HubValueLabel
import com.situ.aichat.ui.story.StoryHubSettingsCallbacks
import com.situ.aichat.ui.story.StorySettingsDraft
import com.situ.aichat.ui.story.rememberStoryPrompts
import com.situ.aichat.ui.story.storyHubAdvancedCraftFields
import com.situ.aichat.ui.story.storyHubCustomizedAdvancedCount
import com.situ.aichat.ui.story.storyHubPrimaryCraftFields
import com.situ.aichat.ui.story.storyHubShowCompletedOps

/**
 * 琉璃剧组手账 Tab 2「人物与设定」（故事重构卷三 §4.2）：
 * 80/20 双层渐进披露写作偏好 + 参演角色 + 世界书联动（有书才显）+ 创作与管理。
 */
internal fun LazyListScope.liuliStoryHubSettingsItems(
    story: StoryEntity,
    draft: StorySettingsDraft,
    roles: List<StoryCharacterRoleEntity>,
    globals: StoryGlobalCraftValues,
    hasWorldBooks: Boolean,
    templateCount: Int,
    callbacks: StoryHubSettingsCallbacks,
) {
    item(key = "settings_groups") {
        Column {
            LiuliStoryCraftGroup(story, globals, callbacks.onOpenField)
            LiuliStoryRolesGroup(story.id, roles, callbacks.onSaveRole, callbacks.onDeleteRole, callbacks.onDraftPersona)
            if (hasWorldBooks) {
                LiuliStoryWorldBookGroup(story, callbacks.onWorldInfoChange)
            }
            LiuliStorySerialGroup(story, draft, templateCount, callbacks)
        }
    }
}

/** 写作偏好组：高频 4 项明面 + 低频 3 项默认折叠手风琴带自定义计数徽章。 */
@Composable
private fun LiuliStoryCraftGroup(story: StoryEntity, globals: StoryGlobalCraftValues, onOpenField: (StoryEditableField) -> Unit) {
    val prompts = rememberStoryPrompts(story)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val customizedCount = storyHubCustomizedAdvancedCount(story, prompts)
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200, easing = FastOutSlowInEasing),
        label = "liuliAdvancedCraftArrow",
    )

    LiuliGroup(header = stringResource(R.string.story_hub_group_craft)) {
        storyHubPrimaryCraftFields.forEachIndexed { i, field ->
            LiuliStoryValueLabelRow(
                title = stringResource(field.titleRes),
                label = field.valueLabel(story, globals, prompts),
                onClick = { onOpenField(field) },
                divider = i > 0,
            )
        }
        LiuliRowBase(
            onClick = {
                haptics.light()
                expanded = !expanded
            },
            role = Role.Button,
            divider = true,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.story_hub_advanced_craft_toggle), style = AppTypography.body, color = AppTheme.colors.text.primary)
                Text(
                    stringResource(R.string.story_hub_advanced_craft_sub),
                    style = AppTypography.caption.copy(fontSize = 11.sp),
                    color = AppTheme.colors.text.tertiary,
                )
            }
            Spacer(Modifier.width(8.dp))
            val badge = if (customizedCount > 0) {
                stringResource(R.string.story_hub_advanced_craft_custom_count, customizedCount)
            } else {
                stringResource(R.string.story_hub_advanced_craft_all_default)
            }
            HubTagChip(badge, highlighted = customizedCount > 0)
            Spacer(Modifier.width(8.dp))
            Icon(
                AppActionIcons.ChevronDown,
                contentDescription = null,
                tint = AppTheme.colors.text.tertiary,
                modifier = Modifier.size(18.dp).rotate(rotation),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically(tween(200)) + fadeOut(tween(150)),
        ) {
            Column {
                storyHubAdvancedCraftFields.forEach { field ->
                    LiuliStoryValueLabelRow(
                        title = stringResource(field.titleRes),
                        label = field.valueLabel(story, globals, prompts),
                        onClick = { onOpenField(field) },
                        divider = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiuliStoryValueLabelRow(title: String, label: StoryFieldValueLabel, onClick: () -> Unit, divider: Boolean) {
    LiuliRowBase(onClick = onClick, divider = divider) {
        LiuliRowTitleColumn(title, null)
        Spacer(Modifier.width(LiuliPageGeometry.tileGap))
        Spacer(Modifier.weight(1f))
        HubValueLabel(label)
        Spacer(Modifier.width(8.dp))
        Icon(AppProfileIcons.ChevronRight, contentDescription = null, tint = AppTheme.colors.text.tertiary, modifier = Modifier.size(STORY_CHEVRON))
    }
}

@Composable
private fun LiuliStoryWorldBookGroup(story: StoryEntity, onWorldInfoChange: (Boolean) -> Unit) {
    LiuliGroup(header = stringResource(R.string.story_hub_group_toggles)) {
        LiuliToggleRow(
            title = stringResource(R.string.story_settings_world_title),
            subtitle = stringResource(R.string.story_settings_world_sub),
            checked = story.worldInfoEnabled,
            onCheckedChange = onWorldInfoChange,
            divider = false,
        )
    }
}

@Composable
private fun LiuliStorySerialGroup(story: StoryEntity, d: StorySettingsDraft, templateCount: Int, cb: StoryHubSettingsCallbacks) {
    var confirmDelete by remember { mutableStateOf(false) }

    Column {
        LiuliGroup(header = stringResource(R.string.story_hub_group_serial), footer = stringResource(R.string.story_settings_creative_footer)) {
            LiuliStoryHubCreativeRows(d, cb.onUpdateDraft, templateCount, story.title, cb.onSaveTemplate)
            LiuliNavRow(title = stringResource(R.string.story_hub_archive_row), onClick = cb.onArchive)
            LiuliDangerRow(title = stringResource(R.string.story_hub_delete_row), onClick = { confirmDelete = true })
            LiuliTextActionRow(title = stringResource(R.string.story_hub_global_prefs_row), onClick = cb.onOpenGlobalSettings)
        }
        if (storyHubShowCompletedOps(story)) {
            LiuliStoryCompletedOps(cb.onContinue, cb.onRestart)
        }
    }

    if (confirmDelete) {
        LiuliDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.story_hub_delete_title),
            body = stringResource(R.string.story_hub_delete_body),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = { confirmDelete = false; cb.onDelete() },
            confirmDanger = true,
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun LiuliStoryCompletedOps(onContinue: () -> Unit, onRestart: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(HUB_ITEM_GAP)) {
        LiuliButton(onContinue, Modifier.fillMaxWidth(), style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.story_settings_continue)) }
        LiuliButton(onRestart, Modifier.fillMaxWidth(), style = LiuliButtonStyle.Glass) { Text(stringResource(R.string.story_settings_restart)) }
        Text(stringResource(R.string.story_settings_ops_footer_completed), style = AppTypography.secondary, color = AppTheme.colors.text.secondary)
    }
}
