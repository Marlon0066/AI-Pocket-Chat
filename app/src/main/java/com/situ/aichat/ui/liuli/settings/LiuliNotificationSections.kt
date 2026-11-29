package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.notification.CalendarReminderMode
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.ui.components.CharacterAvatar
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppMomentIcons
import com.situ.aichat.ui.designsystem.AppProfileIcons
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliMasterCard
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.liuli.page.LiuliRowValue
import com.situ.aichat.ui.liuli.page.LiuliSegmentRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.settings.formatMinuteOfDay
import com.situ.aichat.ui.theme.LocalIsDarkTheme

/**
 * 通知与后台保障各组（琉璃·卷二 §4.5）。节序 / 条件 / 文案 / 回调与暖陶逐项对齐。
 */
@Composable
internal fun ColumnScope.permissionGroup(onGrant: () -> Unit, onOpenSystemSettings: () -> Unit) {
    val colors = AppTheme.colors
    LiuliGroup {
        LiuliRowBase(divider = false, verticalPadding = LiuliPageGeometry.groupPadH, verticalAlignment = Alignment.Top) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppActionIcons.Warning, contentDescription = null, tint = colors.status.onError, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.notif_perm_denied), style = AppTypography.bodyEmphasis, color = colors.status.onError)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LiuliButton(onClick = onGrant, style = LiuliButtonStyle.Prominent) {
                        Text(stringResource(R.string.notif_perm_grant_action))
                    }
                    LiuliButton(onClick = onOpenSystemSettings, style = LiuliButtonStyle.Text) {
                        Text(stringResource(R.string.notif_perm_settings_action))
                    }
                }
            }
        }
    }
}

/** 顶部后台准时保障状态卡（琉璃玻璃底 + 柔绿已就绪 / 暖琥珀未豁免状态光晕）。 */
@Composable
internal fun ColumnScope.reliabilityStatusCard(
    batteryExempt: Boolean,
    onRequestExemption: () -> Unit,
    onOpenAutoStart: () -> Unit,
) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    val tint = if (batteryExempt) colors.status.onSuccess else colors.status.onWarning
    val statusContainer = if (batteryExempt) colors.status.successContainer else colors.status.warningContainer
    val statusOverlay = statusContainer.copy(alpha = if (dark) 0.52f else 0.78f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = LiuliPageGeometry.groupGap)
            .liuliCardMaterial(LiuliShapes.group, dark)
            .background(statusOverlay)
            .border(1.dp, tint.copy(alpha = if (dark) 0.30f else 0.22f), LiuliShapes.group)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(AppSettingsIcons.ShieldBolt, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (batteryExempt) R.string.notif_bg_ready_title else R.string.notif_bg_warn_title),
                    style = AppTypography.body.copy(fontSize = 15.sp, fontWeight = FontWeight.W600),
                    color = tint,
                )
                Text(
                    stringResource(if (batteryExempt) R.string.notif_bg_ready_sub else R.string.notif_bg_warn_sub),
                    style = AppTypography.secondary.copy(fontSize = 13.sp),
                    color = colors.text.secondary,
                )
            }
            if (batteryExempt) {
                LiuliButton(
                    onClick = onOpenAutoStart,
                    style = LiuliButtonStyle.Text,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.notif_bg_autostart_action))
                }
            }
        }
        if (!batteryExempt) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                LiuliButton(onClick = onOpenAutoStart, style = LiuliButtonStyle.Text, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.notif_bg_autostart_action))
                }
                LiuliButton(onClick = onRequestExemption, style = LiuliButtonStyle.Prominent, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.notif_bg_exempt_action))
                }
            }
        }
    }
}

/** 角色消息通知总开关大卡。 */
@Composable
internal fun ColumnScope.globalSwitchGroup(enabled: Boolean, onChange: (Boolean) -> Unit) {
    LiuliMasterCard(
        title = stringResource(R.string.notif_character_msg_title),
        subtitle = stringResource(R.string.notif_character_msg_sub),
        icon = AppMomentIcons.Bell,
        tileTone = LiuliTileTone.Gold,
        checked = enabled,
        onCheckedChange = onChange,
    )
}

/** 单行深夜免打扰入口（点开底部选时弹层，总开关关闭时禁点示因）。 */
@Composable
internal fun ColumnScope.quietHoursEntryGroup(
    quietEnabled: Boolean,
    controlsEnabled: Boolean,
    disabledReason: String?,
    startMinute: Int,
    endMinute: Int,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val valueText = if (quietEnabled) {
        stringResource(R.string.notif_quiet_hours_short_range, formatMinuteOfDay(startMinute), formatMinuteOfDay(endMinute))
    } else {
        stringResource(R.string.notif_quiet_hours_closed)
    }
    LiuliGroup {
        LiuliRowBase(
            modifier = Modifier.alpha(if (controlsEnabled) 1f else 0.38f),
            onClick = onClick,
            enabled = controlsEnabled,
            minHeight = if (disabledReason != null) LiuliPageGeometry.rowTwoLine else LiuliPageGeometry.rowMin,
            verticalPadding = if (disabledReason != null) LiuliPageGeometry.rowTwoLinePad else 0.dp,
            divider = false,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.notif_quiet_hours_label),
                    style = AppTypography.body.copy(fontSize = 16.sp, lineHeight = 21.sp),
                    color = colors.text.primary,
                )
                if (disabledReason != null) {
                    Text(
                        disabledReason,
                        style = AppTypography.secondary.copy(fontSize = 13.sp),
                        color = colors.text.secondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(LiuliPageGeometry.tileGap))
            LiuliRowValue(value = valueText, warning = false)
            Spacer(Modifier.width(8.dp))
            Icon(AppProfileIcons.ChevronRight, contentDescription = null, tint = colors.text.tertiary, modifier = Modifier.size(12.dp))
        }
    }
}

/** 世界动态提醒三档胶囊分段。 */
@Composable
internal fun ColumnScope.worldNotificationGroup(
    tier: String,
    enabled: Boolean,
    disabledReason: String?,
    onSelect: (String) -> Unit,
) {
    val desc = when (tier) {
        AppSettings.WORLD_NOTIFICATION_SILENT -> stringResource(R.string.world_notification_silent_desc)
        AppSettings.WORLD_NOTIFICATION_ALL -> stringResource(R.string.world_notification_all_desc)
        else -> stringResource(R.string.world_notification_gentle_desc)
    }
    LiuliGroup(
        header = stringResource(R.string.world_notification_section),
        footer = disabledReason ?: desc,
    ) {
        LiuliSegmentRow(
            title = null,
            options = listOf(AppSettings.WORLD_NOTIFICATION_SILENT, AppSettings.WORLD_NOTIFICATION_GENTLE, AppSettings.WORLD_NOTIFICATION_ALL),
            selected = tier,
            label = { option ->
                when (option) {
                    AppSettings.WORLD_NOTIFICATION_SILENT -> stringResource(R.string.world_notification_silent_name)
                    AppSettings.WORLD_NOTIFICATION_ALL -> stringResource(R.string.world_notification_all_name)
                    else -> stringResource(R.string.world_notification_gentle_name)
                }
            },
            onSelect = onSelect,
            enabled = enabled,
            divider = false,
            modifier = Modifier.alpha(if (enabled) 1f else 0.38f),
        )
    }
}

/** 日历日程提醒三档胶囊分段。 */
@Composable
internal fun ColumnScope.calendarModeGroup(mode: CalendarReminderMode, onSelect: (CalendarReminderMode) -> Unit) {
    val desc = when (mode) {
        CalendarReminderMode.BOTH -> stringResource(R.string.notif_calendar_both_desc)
        CalendarReminderMode.CHARACTER -> stringResource(R.string.notif_calendar_character_desc)
        CalendarReminderMode.SYSTEM -> stringResource(R.string.notif_calendar_system_desc)
    }
    LiuliGroup(header = stringResource(R.string.notif_calendar_header), footer = desc) {
        LiuliSegmentRow(
            title = null,
            options = listOf(CalendarReminderMode.BOTH, CalendarReminderMode.CHARACTER, CalendarReminderMode.SYSTEM),
            selected = mode,
            label = { option ->
                when (option) {
                    CalendarReminderMode.BOTH -> stringResource(R.string.notif_calendar_both_label)
                    CalendarReminderMode.CHARACTER -> stringResource(R.string.notif_calendar_character_label)
                    CalendarReminderMode.SYSTEM -> stringResource(R.string.notif_calendar_system_label)
                }
            },
            onSelect = onSelect,
            divider = false,
        )
    }
}

/** 零花钱与红包动态三档胶囊分段。 */
@Composable
internal fun ColumnScope.economyGroup(tier: EconomyNotificationTier, onSelect: (EconomyNotificationTier) -> Unit) {
    val desc = when (tier) {
        EconomyNotificationTier.BRIEF -> stringResource(R.string.notif_economy_brief_desc)
        EconomyNotificationTier.DETAILED -> stringResource(R.string.notif_economy_detailed_desc)
        EconomyNotificationTier.OFF -> stringResource(R.string.notif_economy_off_desc)
    }
    LiuliGroup(header = stringResource(R.string.notif_economy_header), footer = desc) {
        LiuliSegmentRow(
            title = null,
            options = listOf(EconomyNotificationTier.BRIEF, EconomyNotificationTier.DETAILED, EconomyNotificationTier.OFF),
            selected = tier,
            label = { option ->
                when (option) {
                    EconomyNotificationTier.BRIEF -> stringResource(R.string.notif_economy_brief_label)
                    EconomyNotificationTier.DETAILED -> stringResource(R.string.notif_economy_detailed_label)
                    EconomyNotificationTier.OFF -> stringResource(R.string.notif_economy_off_label)
                }
            },
            onSelect = onSelect,
            divider = false,
        )
    }
}

/** 其他通知（5 开关：合并动态圈子单开关双写）。 */
@Composable
internal fun ColumnScope.OtherNotificationsGroup(
    state: LiuliOtherNotificationsState,
    onSetMilestoneEnabled: (Boolean) -> Unit,
    onSetMomentCircleEnabled: (Boolean) -> Unit,
    onSetStoryFinishedEnabled: (Boolean) -> Unit,
    onSetMeetingReminderEnabled: (Boolean) -> Unit,
    onSetRedPacketExpiringEnabled: (Boolean) -> Unit,
) {
    LiuliGroup(header = stringResource(R.string.notif_group_other)) {
        LiuliToggleRow(
            title = stringResource(R.string.notif_milestone_setting_label),
            subtitle = stringResource(R.string.notif_milestone_setting_desc),
            checked = state.milestoneEnabled,
            onCheckedChange = onSetMilestoneEnabled,
            divider = false,
        )
        LiuliToggleRow(
            title = stringResource(R.string.notif_moment_circle_title),
            subtitle = stringResource(R.string.notif_moment_circle_sub),
            checked = state.momentNewPostEnabled || state.momentInteractionEnabled,
            onCheckedChange = onSetMomentCircleEnabled,
        )
        LiuliToggleRow(
            title = stringResource(R.string.notif_story_finished_title),
            subtitle = stringResource(R.string.notif_story_finished_sub),
            checked = state.storyFinishedEnabled,
            onCheckedChange = onSetStoryFinishedEnabled,
        )
        LiuliToggleRow(
            title = stringResource(R.string.notif_meeting_reminder_title),
            subtitle = stringResource(R.string.notif_meeting_reminder_sub),
            checked = state.meetingReminderEnabled,
            onCheckedChange = onSetMeetingReminderEnabled,
        )
        LiuliToggleRow(
            title = stringResource(R.string.notif_red_packet_expiring_title),
            subtitle = stringResource(R.string.notif_red_packet_expiring_sub),
            checked = state.redPacketExpiringEnabled,
            onCheckedChange = onSetRedPacketExpiringEnabled,
        )
    }
}

/** 每角色开关组。 */
@Composable
internal fun ColumnScope.PerCharacterGroup(
    characters: List<CharacterEntity>,
    disabledIds: Set<String>,
    controlsEnabled: Boolean,
    disabledReason: String?,
    onSetEnabled: (String, Boolean) -> Unit,
) {
    LiuliGroup(header = stringResource(R.string.notif_per_character_header), footer = disabledReason) {
        if (characters.isEmpty()) {
            LiuliRowBase(divider = false, verticalPadding = EMPTY_PAD_V) {
                Text(
                    stringResource(R.string.notif_per_character_empty),
                    style = AppTypography.secondary.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = AppTheme.colors.text.tertiary,
                )
            }
        } else {
            characters.forEachIndexed { index, character ->
                LiuliToggleRow(
                    title = character.name,
                    checked = character.uuid !in disabledIds,
                    enabled = controlsEnabled,
                    onCheckedChange = { onSetEnabled(character.uuid, it) },
                    leading = { CharacterAvatar(character.name, character.avatarPath, AVATAR) },
                    divider = index > 0,
                )
            }
        }
    }
}

private val AVATAR = 28.dp
private val EMPTY_PAD_V = 12.dp
