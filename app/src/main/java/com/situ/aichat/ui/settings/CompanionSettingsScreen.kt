package com.situ.aichat.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.BuildConfig
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.components.SettingsSection
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppSettingsRow
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.appCardSurface
import com.situ.aichat.ui.designsystem.grainSurface
import com.situ.aichat.work.BackgroundReliability

private val CROSS_LEVEL_OPTIONS = listOf(0, 1, 2, 3)

/**
 * 暖陶「日常陪伴」五合一设置页（卷二 §4.7）：
 * ① 角色成长与关系 ② 每日日程与角色串门 ③ 宠物陪伴 ④ 零花钱与礼物 ⑤ 手机日历感知。
 * 零触碰钱路逻辑，仅读写 SettingsRepository 既有布尔偏好。
 */
@Composable
fun CompanionSettingsScreen(
    onBack: () -> Unit,
    onOpenObservatory: () -> Unit = {},
    systemViewModel: SystemTogglesViewModel = hiltViewModel(),
    calendarViewModel: CalendarAwarenessViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val settings by systemViewModel.state.collectAsStateWithLifecycle()
    val calState by calendarViewModel.state.collectAsStateWithLifecycle()

    fun checkCalGranted() = ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED

    var calGranted by remember { mutableStateOf(checkCalGranted()) }
    val calLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        calGranted = checkCalGranted()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) calGranted = checkCalGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CompanionSettingsContent(
        settings = settings,
        calendarIntegrationEnabled = calState.integrationEnabled,
        calendarActionConfirmation = calState.actionConfirmation,
        calendarGranted = calGranted,
        debugBuild = BuildConfig.DEBUG,
        onSetGrowthEnabled = systemViewModel::setGrowthSystemEnabled,
        onSetRelationshipAdvance = systemViewModel::setRelationshipAutoAdvanceEnabled,
        onSetScheduleEnabled = systemViewModel::setScheduleSystemEnabled,
        onSetCrossCharacterLevel = systemViewModel::setCrossCharacterLevel,
        onSetPetEnabled = systemViewModel::setPetSystemEnabled,
        onSetPetDiaryAutoGenerate = systemViewModel::setPetDiaryAutoGenerateEnabled,
        onSetCurrencyEnabled = systemViewModel::setCurrencySystemEnabled,
        onSetProactiveGift = systemViewModel::setCharacterProactiveGiftEnabled,
        onSetCalendarIntegration = { enabled ->
            calendarViewModel.setIntegrationEnabled(enabled)
            if (enabled && !calGranted) {
                calLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
            }
        },
        onSetCalendarActionConfirmation = calendarViewModel::setActionConfirmation,
        onSetWorldEnabled = systemViewModel::setWorldSystemEnabled,
        onRequestCalendarPermission = {
            calLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        },
        onOpenSystemSettings = { BackgroundReliability.openAppDetailsSettings(context) },
        onOpenObservatory = onOpenObservatory,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompanionSettingsContent(
    settings: AppSettings,
    calendarIntegrationEnabled: Boolean,
    calendarActionConfirmation: Boolean,
    calendarGranted: Boolean,
    debugBuild: Boolean,
    onSetGrowthEnabled: (Boolean) -> Unit,
    onSetRelationshipAdvance: (Boolean) -> Unit,
    onSetScheduleEnabled: (Boolean) -> Unit,
    onSetCrossCharacterLevel: (Int) -> Unit,
    onSetPetEnabled: (Boolean) -> Unit,
    onSetPetDiaryAutoGenerate: (Boolean) -> Unit,
    onSetCurrencyEnabled: (Boolean) -> Unit,
    onSetProactiveGift: (Boolean) -> Unit,
    onSetCalendarIntegration: (Boolean) -> Unit,
    onSetCalendarActionConfirmation: (Boolean) -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenObservatory: () -> Unit,
    onBack: () -> Unit,
    onSetWorldEnabled: (Boolean) -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val lifted by remember { derivedStateOf { scrollState.value > 0 } }
    val growthOn = settings.growthSystemEnabled
    val scheduleOn = settings.scheduleSystemEnabled
    val petOn = settings.petSystemEnabled
    val currencyOn = settings.currencySystemEnabled

    Scaffold(
        topBar = {
            AppTopBar(title = stringResource(R.string.companion_settings_title), onBack = onBack, lifted = lifted)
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
            // ① 角色成长与关系
            SettingsSection(
                title = stringResource(R.string.growth_settings_title),
                footer = stringResource(R.string.companion_growth_golden_footer),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_growth_master_title),
                    subtitle = stringResource(R.string.settings_growth_master_sub),
                    checked = growthOn,
                    onCheckedChange = onSetGrowthEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.sys_relationship_title),
                    subtitle = stringResource(R.string.sys_relationship_subtitle),
                    checked = growthOn && settings.relationshipAutoAdvanceEnabled,
                    enabled = growthOn,
                    disabledReason = if (!growthOn) stringResource(R.string.settings_growth_disabled_reason) else null,
                    onCheckedChange = onSetRelationshipAdvance,
                )
                if (debugBuild) {
                    AppSettingsRow(
                        title = "内核观测台（仅 debug）",
                        icon = AppSettingsIcons.SpeedGauge,
                        showChevron = true,
                        onClick = onOpenObservatory,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // ② 每日日程与角色串门
            SettingsSection(
                title = stringResource(R.string.companion_schedule_section),
                footer = if (!scheduleOn) stringResource(R.string.settings_schedule_disabled_reason) else null,
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.sys_schedule_title),
                    subtitle = stringResource(R.string.settings_schedule_master_sub),
                    checked = scheduleOn,
                    onCheckedChange = onSetScheduleEnabled,
                )
                if (scheduleOn) {
                    AppSegmentedControl(
                        options = CROSS_LEVEL_OPTIONS,
                        selected = settings.crossCharacterLevel.coerceIn(0, 3),
                        onSelect = onSetCrossCharacterLevel,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    ) { level ->
                        stringResource(crossLevelSegmentLabelRes(level))
                    }
                }
            }

            // ③ 宠物陪伴
            SettingsSection(title = stringResource(R.string.companion_pet_section)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_pet_master_title),
                    subtitle = stringResource(R.string.settings_pet_master_sub),
                    checked = petOn,
                    onCheckedChange = onSetPetEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.diary_settings_pet_autogen_label),
                    checked = petOn && settings.petDiaryAutoGenerateEnabled,
                    enabled = petOn,
                    disabledReason = if (!petOn) stringResource(R.string.settings_pet_disabled_reason) else null,
                    onCheckedChange = onSetPetDiaryAutoGenerate,
                )
            }

            // ④ 零花钱与礼物
            SettingsSection(title = stringResource(R.string.companion_wallet_section)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_wallet_master_title),
                    subtitle = stringResource(R.string.settings_wallet_master_sub),
                    checked = currencyOn,
                    onCheckedChange = onSetCurrencyEnabled,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.sys_proactive_gift_title),
                    subtitle = stringResource(R.string.sys_proactive_gift_subtitle),
                    checked = currencyOn && settings.characterProactiveGiftEnabled,
                    enabled = currencyOn,
                    disabledReason = if (!currencyOn) stringResource(R.string.settings_wallet_disabled_reason) else null,
                    onCheckedChange = onSetProactiveGift,
                )
            }

            // ⑤ 手机日历感知
            SettingsSection(title = stringResource(R.string.companion_calendar_section)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.cal_integration_label),
                    checked = calendarIntegrationEnabled,
                    onCheckedChange = onSetCalendarIntegration,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.cal_action_confirm_label),
                    checked = calendarIntegrationEnabled && calendarActionConfirmation,
                    enabled = calendarIntegrationEnabled,
                    disabledReason = if (!calendarIntegrationEnabled) stringResource(R.string.settings_cal_disabled_reason) else null,
                    onCheckedChange = onSetCalendarActionConfirmation,
                )
            }

            if (calendarIntegrationEnabled) {
                CalendarPermissionBlock(
                    granted = calendarGranted,
                    onGrant = onRequestCalendarPermission,
                    onOpenSettings = onOpenSystemSettings,
                )
            }

            // ⑥ 世界系统
            SettingsSection(
                title = stringResource(R.string.companion_world_section),
                footer = stringResource(R.string.settings_world_master_footer),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_world_master_title),
                    subtitle = stringResource(R.string.settings_world_master_sub),
                    checked = settings.worldSystemEnabled,
                    onCheckedChange = onSetWorldEnabled,
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CalendarPermissionBlock(granted: Boolean, onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = AppTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.cal_privacy_note), style = MaterialTheme.typography.bodySmall, color = colors.status.onError)
        Box(Modifier.fillMaxWidth().appCardSurface(raised = true, cornerRadius = 16.dp).grainSurface()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cal_permission_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    val statusTint = if (granted) colors.status.onSuccess else colors.status.onError
                    Icon(if (granted) AppActionIcons.Check else AppActionIcons.Warning, null, tint = statusTint)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (granted) R.string.cal_status_granted else R.string.cal_status_denied), color = statusTint, style = MaterialTheme.typography.labelLarge)
                }
                if (!granted) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        AppButton(onClick = onOpenSettings, style = AppButtonStyle.Text) { Text(stringResource(R.string.cal_action_settings)) }
                        AppButton(onClick = onGrant, style = AppButtonStyle.Primary) { Text(stringResource(R.string.cal_action_grant)) }
                    }
                }
            }
        }
    }
}

internal fun crossLevelSegmentLabelRes(level: Int): Int = when (level) {
    0 -> R.string.cross_level_off
    1 -> R.string.cross_level_occasional_seg
    2 -> R.string.cross_level_often_seg
    else -> R.string.cross_level_frequent
}
