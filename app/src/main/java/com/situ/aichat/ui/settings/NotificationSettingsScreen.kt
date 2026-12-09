package com.situ.aichat.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterEntity
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.notification.CalendarReminderMode
import com.situ.aichat.notification.EconomyNotificationTier
import com.situ.aichat.notification.NotificationPermission
import com.situ.aichat.ui.components.SettingsInfoNote
import com.situ.aichat.ui.components.SettingsMasterCard
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppMomentIcons
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSettingsRow
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface
import com.situ.aichat.work.BackgroundReliability
import kotlin.math.roundToInt

/**
 * 通知与后台保障合页（暖陶·卷二 §4.5）：
 * 权限卡 + 顶部后台准时保障卡 + 角色消息总开关大卡 + 单行深夜免打扰（弹层选时）
 * + 3 组分类提醒胶囊分段条 + 5 项其他通知（合并动态圈子双写）+ 每角色开关 + 底部说明条。
 */
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    viewModel: NotificationSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val globalEnabled by viewModel.globalEnabled.collectAsStateWithLifecycle()
    val quietHoursEnabled by viewModel.quietHoursEnabled.collectAsStateWithLifecycle()
    val quietHoursStart by viewModel.quietHoursStartMinute.collectAsStateWithLifecycle()
    val quietHoursEnd by viewModel.quietHoursEndMinute.collectAsStateWithLifecycle()
    val characters by viewModel.characters.collectAsStateWithLifecycle()
    val disabledIds by viewModel.disabledCharacterIds.collectAsStateWithLifecycle()
    val calendarMode by viewModel.calendarReminderMode.collectAsStateWithLifecycle()
    val worldSystemEnabled by viewModel.worldSystemEnabled.collectAsStateWithLifecycle()
    val worldTier by viewModel.worldNotificationTier.collectAsStateWithLifecycle()
    val economyTier by viewModel.economyTier.collectAsStateWithLifecycle()
    val milestoneEnabled by viewModel.milestoneEnabled.collectAsStateWithLifecycle()
    val momentNewPostEnabled by viewModel.momentNewPostEnabled.collectAsStateWithLifecycle()
    val momentInteractionEnabled by viewModel.momentInteractionEnabled.collectAsStateWithLifecycle()
    val storyFinishedEnabled by viewModel.storyFinishedEnabled.collectAsStateWithLifecycle()
    val meetingReminderEnabled by viewModel.meetingReminderEnabled.collectAsStateWithLifecycle()
    val redPacketExpiringEnabled by viewModel.redPacketExpiringEnabled.collectAsStateWithLifecycle()

    var hasPermission by remember { mutableStateOf(NotificationPermission.isGranted(context)) }
    var batteryExempt by remember { mutableStateOf(BackgroundReliability.isIgnoringBatteryOptimizations(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = NotificationPermission.isGranted(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = NotificationPermission.isGranted(context)
                batteryExempt = BackgroundReliability.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    NotificationSettingsContent(
        hasPermission = hasPermission,
        batteryExempt = batteryExempt,
        globalEnabled = globalEnabled,
        quietHoursEnabled = quietHoursEnabled,
        quietHoursStart = quietHoursStart,
        quietHoursEnd = quietHoursEnd,
        worldSystemEnabled = worldSystemEnabled,
        worldTier = worldTier,
        calendarMode = calendarMode,
        economyTier = economyTier,
        milestoneEnabled = milestoneEnabled,
        momentCircleEnabled = momentNewPostEnabled || momentInteractionEnabled,
        storyFinishedEnabled = storyFinishedEnabled,
        meetingReminderEnabled = meetingReminderEnabled,
        redPacketExpiringEnabled = redPacketExpiringEnabled,
        characters = characters,
        disabledIds = disabledIds,
        onGrantPermission = { permissionLauncher.launch(NotificationPermission.PERMISSION) },
        onOpenSystemSettings = { BackgroundReliability.openAppDetailsSettings(context) },
        onRequestBatteryExemption = { BackgroundReliability.requestIgnoreBatteryOptimizations(context) },
        onOpenAutoStart = { BackgroundReliability.openAutoStartSettings(context) },
        onSetGlobalEnabled = { viewModel.setGlobalEnabled(it) },
        onSetQuietHoursEnabled = { viewModel.setQuietHoursEnabled(it) },
        onSetQuietHoursStart = { viewModel.setQuietHoursStartMinute(it) },
        onSetQuietHoursEnd = { viewModel.setQuietHoursEndMinute(it) },
        onSetWorldTier = { viewModel.setWorldNotificationTier(it) },
        onSetCalendarMode = { viewModel.setCalendarReminderMode(it) },
        onSetEconomyTier = { viewModel.setEconomyTier(it) },
        onSetMilestoneEnabled = { viewModel.setMilestoneEnabled(it) },
        onSetMomentCircleEnabled = { viewModel.setMomentNotificationsEnabled(it) },
        onSetStoryFinishedEnabled = { viewModel.setStoryFinishedEnabled(it) },
        onSetMeetingReminderEnabled = { viewModel.setMeetingReminderEnabled(it) },
        onSetRedPacketExpiringEnabled = { viewModel.setRedPacketExpiringEnabled(it) },
        onSetCharacterEnabled = { uuid, enabled -> viewModel.setCharacterEnabled(uuid, enabled) },
        onBack = onBack,
    )
}

@Composable
internal fun NotificationSettingsContent(
    hasPermission: Boolean,
    batteryExempt: Boolean,
    globalEnabled: Boolean,
    quietHoursEnabled: Boolean,
    quietHoursStart: Int,
    quietHoursEnd: Int,
    worldTier: String,
    calendarMode: CalendarReminderMode,
    economyTier: EconomyNotificationTier,
    milestoneEnabled: Boolean,
    momentCircleEnabled: Boolean,
    storyFinishedEnabled: Boolean,
    meetingReminderEnabled: Boolean,
    redPacketExpiringEnabled: Boolean,
    characters: List<CharacterEntity>,
    disabledIds: Set<String>,
    onGrantPermission: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenAutoStart: () -> Unit,
    onSetGlobalEnabled: (Boolean) -> Unit,
    onSetQuietHoursEnabled: (Boolean) -> Unit,
    onSetQuietHoursStart: (Int) -> Unit,
    onSetQuietHoursEnd: (Int) -> Unit,
    onSetWorldTier: (String) -> Unit,
    onSetCalendarMode: (CalendarReminderMode) -> Unit,
    onSetEconomyTier: (EconomyNotificationTier) -> Unit,
    onSetMilestoneEnabled: (Boolean) -> Unit,
    onSetMomentCircleEnabled: (Boolean) -> Unit,
    onSetStoryFinishedEnabled: (Boolean) -> Unit,
    onSetMeetingReminderEnabled: (Boolean) -> Unit,
    onSetRedPacketExpiringEnabled: (Boolean) -> Unit,
    onSetCharacterEnabled: (String, Boolean) -> Unit,
    onBack: () -> Unit,
    worldSystemEnabled: Boolean = false,
) {
    var showQuietSheet by remember { mutableStateOf(false) }
    val disabledReason = if (!globalEnabled) stringResource(R.string.notif_disabled_reason) else null
    val quietValue = if (quietHoursEnabled) {
        stringResource(R.string.notif_quiet_hours_short_range, formatMinuteOfDay(quietHoursStart), formatMinuteOfDay(quietHoursEnd))
    } else {
        stringResource(R.string.notif_quiet_hours_closed)
    }
    val scrollState = rememberScrollState()
    val lifted by remember { derivedStateOf { scrollState.value > 0 } }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.notif_bg_page_title),
                onBack = onBack,
                lifted = lifted,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .contentMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            Text(
                stringResource(R.string.notif_settings_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            if (!hasPermission) {
                NotificationPermissionCard(onGrant = onGrantPermission, onOpenSettings = onOpenSystemSettings)
            }
            NotificationReliabilityCard(
                batteryExempt = batteryExempt,
                onRequestExemption = onRequestBatteryExemption,
                onOpenAutoStart = onOpenAutoStart,
            )
            SettingsMasterCard(
                title = stringResource(R.string.notif_character_msg_title),
                subtitle = stringResource(R.string.notif_character_msg_sub),
                icon = AppMomentIcons.Bell,
                checked = globalEnabled,
                onCheckedChange = onSetGlobalEnabled,
            )
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).appCardSurface(),
            ) {
                AppSettingsRow(
                    title = stringResource(R.string.notif_quiet_hours_label),
                    subtitle = disabledReason,
                    value = quietValue,
                    showChevron = true,
                    enabled = globalEnabled,
                    onClick = { showQuietSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            NotificationTierSegments(
                globalEnabled = globalEnabled,
                disabledReason = disabledReason,
                worldSystemEnabled = worldSystemEnabled,
                worldTier = worldTier,
                calendarMode = calendarMode,
                economyTier = economyTier,
                onSetWorldTier = onSetWorldTier,
                onSetCalendarMode = onSetCalendarMode,
                onSetEconomyTier = onSetEconomyTier,
            )
            SettingsSection(title = stringResource(R.string.notif_group_other)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_milestone_setting_label),
                    subtitle = stringResource(R.string.notif_milestone_setting_desc),
                    checked = milestoneEnabled,
                    onCheckedChange = onSetMilestoneEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_moment_circle_title),
                    subtitle = stringResource(R.string.notif_moment_circle_sub),
                    checked = momentCircleEnabled,
                    onCheckedChange = onSetMomentCircleEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_story_finished_title),
                    subtitle = stringResource(R.string.notif_story_finished_sub),
                    checked = storyFinishedEnabled,
                    onCheckedChange = onSetStoryFinishedEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_meeting_reminder_title),
                    subtitle = stringResource(R.string.notif_meeting_reminder_sub),
                    checked = meetingReminderEnabled,
                    onCheckedChange = onSetMeetingReminderEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.notif_red_packet_expiring_title),
                    subtitle = stringResource(R.string.notif_red_packet_expiring_sub),
                    checked = redPacketExpiringEnabled,
                    onCheckedChange = onSetRedPacketExpiringEnabled,
                )
            }
            SettingsSection(
                title = stringResource(R.string.notif_per_character_header),
                footer = disabledReason,
            ) {
                if (characters.isEmpty()) {
                    Text(
                        stringResource(R.string.notif_per_character_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                } else {
                    characters.forEach { character ->
                        SettingsSwitchRow(
                            title = character.name,
                            checked = character.uuid !in disabledIds,
                            enabled = globalEnabled,
                            onCheckedChange = { onSetCharacterEnabled(character.uuid, it) },
                        )
                    }
                }
            }
            SettingsInfoNote(
                text = stringResource(R.string.notif_where_else_info),
                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
            )
        }
    }

    if (showQuietSheet) {
        WarmNotificationQuietHoursSheet(
            enabled = quietHoursEnabled,
            startMinute = quietHoursStart,
            endMinute = quietHoursEnd,
            onSetEnabled = onSetQuietHoursEnabled,
            onSetStart = onSetQuietHoursStart,
            onSetEnd = onSetQuietHoursEnd,
            onDismiss = { showQuietSheet = false },
        )
    }
}

@Composable
private fun NotificationReliabilityCard(
    batteryExempt: Boolean,
    onRequestExemption: () -> Unit,
    onOpenAutoStart: () -> Unit,
) {
    val colors = AppTheme.colors
    val tint = if (batteryExempt) colors.status.onSuccess else colors.status.onWarning
    val bg = if (batteryExempt) colors.status.successContainer else colors.status.warningContainer
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(AppShapes.medium)
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.22f), AppShapes.medium)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(AppSettingsIcons.ShieldBolt, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (batteryExempt) R.string.notif_bg_ready_title else R.string.notif_bg_warn_title),
                    style = AppTypography.label,
                    color = tint,
                )
                Text(
                    stringResource(if (batteryExempt) R.string.notif_bg_ready_sub else R.string.notif_bg_warn_sub),
                    style = AppTypography.settingsRowSubtitle,
                    color = colors.text.secondary,
                )
            }
            if (batteryExempt) {
                AppButton(
                    onClick = onOpenAutoStart,
                    style = AppButtonStyle.Text,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.notif_bg_autostart_action))
                }
            }
        }
        if (!batteryExempt) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                AppButton(onClick = onOpenAutoStart, style = AppButtonStyle.Text, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.notif_bg_autostart_action))
                }
                AppButton(onClick = onRequestExemption, style = AppButtonStyle.Primary, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.notif_bg_exempt_action))
                }
            }
        }
    }
}

@Composable
private fun NotificationTierSegments(
    globalEnabled: Boolean,
    disabledReason: String?,
    worldSystemEnabled: Boolean,
    worldTier: String,
    calendarMode: CalendarReminderMode,
    economyTier: EconomyNotificationTier,
    onSetWorldTier: (String) -> Unit,
    onSetCalendarMode: (CalendarReminderMode) -> Unit,
    onSetEconomyTier: (EconomyNotificationTier) -> Unit,
) {
    if (worldSystemEnabled) {
        val worldDesc = when (worldTier) {
            AppSettings.WORLD_NOTIFICATION_SILENT -> stringResource(R.string.world_notification_silent_desc)
            AppSettings.WORLD_NOTIFICATION_ALL -> stringResource(R.string.world_notification_all_desc)
            else -> stringResource(R.string.world_notification_gentle_desc)
        }
        SettingsSection(
            title = stringResource(R.string.world_notification_section),
            footer = disabledReason ?: worldDesc,
        ) {
            AppSegmentedControl(
                options = listOf(AppSettings.WORLD_NOTIFICATION_SILENT, AppSettings.WORLD_NOTIFICATION_GENTLE, AppSettings.WORLD_NOTIFICATION_ALL),
                selected = worldTier,
                onSelect = onSetWorldTier,
                enabled = globalEnabled,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            ) { tier ->
                when (tier) {
                    AppSettings.WORLD_NOTIFICATION_SILENT -> stringResource(R.string.world_notification_silent_name)
                    AppSettings.WORLD_NOTIFICATION_ALL -> stringResource(R.string.world_notification_all_name)
                    else -> stringResource(R.string.world_notification_gentle_name)
                }
            }
        }
    }
    val calDesc = when (calendarMode) {
        CalendarReminderMode.BOTH -> stringResource(R.string.notif_calendar_both_desc)
        CalendarReminderMode.CHARACTER -> stringResource(R.string.notif_calendar_character_desc)
        CalendarReminderMode.SYSTEM -> stringResource(R.string.notif_calendar_system_desc)
    }
    SettingsSection(title = stringResource(R.string.notif_calendar_header), footer = calDesc) {
        AppSegmentedControl(
            options = listOf(CalendarReminderMode.BOTH, CalendarReminderMode.CHARACTER, CalendarReminderMode.SYSTEM),
            selected = calendarMode,
            onSelect = onSetCalendarMode,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) { mode ->
            when (mode) {
                CalendarReminderMode.BOTH -> stringResource(R.string.notif_calendar_both_label)
                CalendarReminderMode.CHARACTER -> stringResource(R.string.notif_calendar_character_label)
                CalendarReminderMode.SYSTEM -> stringResource(R.string.notif_calendar_system_label)
            }
        }
    }
    val econDesc = when (economyTier) {
        EconomyNotificationTier.BRIEF -> stringResource(R.string.notif_economy_brief_desc)
        EconomyNotificationTier.DETAILED -> stringResource(R.string.notif_economy_detailed_desc)
        EconomyNotificationTier.OFF -> stringResource(R.string.notif_economy_off_desc)
    }
    SettingsSection(title = stringResource(R.string.notif_economy_header), footer = econDesc) {
        AppSegmentedControl(
            options = listOf(EconomyNotificationTier.BRIEF, EconomyNotificationTier.DETAILED, EconomyNotificationTier.OFF),
            selected = economyTier,
            onSelect = onSetEconomyTier,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) { tier ->
            when (tier) {
                EconomyNotificationTier.BRIEF -> stringResource(R.string.notif_economy_brief_label)
                EconomyNotificationTier.DETAILED -> stringResource(R.string.notif_economy_detailed_label)
                EconomyNotificationTier.OFF -> stringResource(R.string.notif_economy_off_label)
            }
        }
    }
}

@Composable
private fun NotificationPermissionCard(onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp)
            .appCardSurface()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppActionIcons.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.notif_perm_denied), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
        }
        AppButton(onClick = onGrant, style = AppButtonStyle.Primary, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.notif_perm_grant_action))
        }
        AppButton(onClick = onOpenSettings, style = AppButtonStyle.Primary, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.notif_perm_settings_action))
        }
    }
}

private const val QUIET_STEP_MINUTES = 30

/** 当日分钟数 → "HH:mm"（两侧自拼，Locale 无关）。 */
internal fun formatMinuteOfDay(minuteOfDay: Int): String {
    val h = minuteOfDay / 60
    val m = minuteOfDay % 60
    return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
}

/** 吸附到 30min 整档。 */
internal fun snapToHalfHour(value: Float): Int =
    (value.roundToInt() / QUIET_STEP_MINUTES) * QUIET_STEP_MINUTES
