package com.situ.aichat.ui.liuli.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.LiuliRowBase
import com.situ.aichat.ui.liuli.page.LiuliSegmentRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.settings.CalendarAwarenessViewModel
import com.situ.aichat.ui.settings.SystemTogglesViewModel
import com.situ.aichat.ui.settings.crossLevelSegmentLabelRes
import com.situ.aichat.work.BackgroundReliability

private val LIULI_CROSS_OPTIONS = listOf(0, 1, 2, 3)

/** 琉璃版「日常陪伴」五合一设置页（卷二 §4.7）。 */
@Composable
fun LiuliCompanionSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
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

    LiuliCompanionSettingsContent(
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
        modifier = modifier,
    )
}

@Composable
internal fun LiuliCompanionSettingsContent(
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
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onSetWorldEnabled: (Boolean) -> Unit = {},
) {
    val title = stringResource(R.string.companion_settings_title)
    val bottomInset = LiuliPageGeometry.pageBottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val growthOn = settings.growthSystemEnabled
    val scheduleOn = settings.scheduleSystemEnabled
    val petOn = settings.petSystemEnabled
    val currencyOn = settings.currencySystemEnabled

    LiuliPage(title = title, onBack = onBack, collapsed = rememberLargeTitleCollapsed(listState), modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().contentMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(top = LiuliPageGeometry.navRow, bottom = bottomInset),
        ) {
            item(key = "large-title") { LiuliLargeTitle(title) }
            item(key = "groups") {
                Column(Modifier.fillMaxWidth().padding(horizontal = LiuliPageGeometry.gutter, vertical = LiuliPageGeometry.titleGap)) {
                    LiuliGroup(
                        header = stringResource(R.string.growth_settings_title),
                        footer = stringResource(R.string.companion_growth_golden_footer),
                    ) {
                        LiuliToggleRow(
                            title = stringResource(R.string.settings_growth_master_title),
                            subtitle = stringResource(R.string.settings_growth_master_sub),
                            checked = growthOn,
                            onCheckedChange = onSetGrowthEnabled,
                            divider = false,
                        )
                        LiuliToggleRow(
                            title = stringResource(R.string.sys_relationship_title),
                            subtitle = stringResource(R.string.sys_relationship_subtitle),
                            checked = growthOn && settings.relationshipAutoAdvanceEnabled,
                            enabled = growthOn,
                            disabledReason = if (!growthOn) stringResource(R.string.settings_growth_disabled_reason) else null,
                            onCheckedChange = onSetRelationshipAdvance,
                        )
                        if (debugBuild) {
                            LiuliNavRow(
                                title = "内核观测台（仅 debug）",
                                icon = AppSettingsIcons.SpeedGauge,
                                tileColor = LiuliTileTone.Lilac,
                                onClick = onOpenObservatory,
                            )
                        }
                    }

                    LiuliGroup(
                        header = stringResource(R.string.companion_schedule_section),
                        footer = if (!scheduleOn) stringResource(R.string.settings_schedule_disabled_reason) else null,
                    ) {
                        LiuliToggleRow(
                            title = stringResource(R.string.sys_schedule_title),
                            subtitle = stringResource(R.string.settings_schedule_master_sub),
                            checked = scheduleOn,
                            onCheckedChange = onSetScheduleEnabled,
                            divider = false,
                        )
                        if (scheduleOn) {
                            LiuliSegmentRow(
                                title = null,
                                options = LIULI_CROSS_OPTIONS,
                                selected = settings.crossCharacterLevel.coerceIn(0, 3),
                                label = { stringResource(crossLevelSegmentLabelRes(it)) },
                                onSelect = onSetCrossCharacterLevel,
                            )
                        }
                    }

                    LiuliGroup(header = stringResource(R.string.companion_pet_section)) {
                        LiuliToggleRow(
                            title = stringResource(R.string.settings_pet_master_title),
                            subtitle = stringResource(R.string.settings_pet_master_sub),
                            checked = petOn,
                            onCheckedChange = onSetPetEnabled,
                            divider = false,
                        )
                        LiuliToggleRow(
                            title = stringResource(R.string.diary_settings_pet_autogen_label),
                            checked = petOn && settings.petDiaryAutoGenerateEnabled,
                            enabled = petOn,
                            disabledReason = if (!petOn) stringResource(R.string.settings_pet_disabled_reason) else null,
                            onCheckedChange = onSetPetDiaryAutoGenerate,
                        )
                    }

                    LiuliGroup(header = stringResource(R.string.companion_wallet_section)) {
                        LiuliToggleRow(
                            title = stringResource(R.string.settings_wallet_master_title),
                            subtitle = stringResource(R.string.settings_wallet_master_sub),
                            checked = currencyOn,
                            onCheckedChange = onSetCurrencyEnabled,
                            divider = false,
                        )
                        LiuliToggleRow(
                            title = stringResource(R.string.sys_proactive_gift_title),
                            subtitle = stringResource(R.string.sys_proactive_gift_subtitle),
                            checked = currencyOn && settings.characterProactiveGiftEnabled,
                            enabled = currencyOn,
                            disabledReason = if (!currencyOn) stringResource(R.string.settings_wallet_disabled_reason) else null,
                            onCheckedChange = onSetProactiveGift,
                        )
                    }

                    LiuliGroup(header = stringResource(R.string.companion_calendar_section)) {
                        LiuliToggleRow(
                            title = stringResource(R.string.cal_integration_label),
                            checked = calendarIntegrationEnabled,
                            onCheckedChange = onSetCalendarIntegration,
                            divider = false,
                        )
                        LiuliToggleRow(
                            title = stringResource(R.string.cal_action_confirm_label),
                            checked = calendarIntegrationEnabled && calendarActionConfirmation,
                            enabled = calendarIntegrationEnabled,
                            disabledReason = if (!calendarIntegrationEnabled) stringResource(R.string.settings_cal_disabled_reason) else null,
                            onCheckedChange = onSetCalendarActionConfirmation,
                        )
                    }

                    if (calendarIntegrationEnabled) {
                        LiuliCalendarPermGroup(
                            granted = calendarGranted,
                            onGrant = onRequestCalendarPermission,
                            onOpenSettings = onOpenSystemSettings,
                        )
                    }

                    LiuliGroup(
                        header = stringResource(R.string.companion_world_section),
                        footer = stringResource(R.string.settings_world_master_footer),
                    ) {
                        LiuliToggleRow(
                            title = stringResource(R.string.settings_world_master_title),
                            subtitle = stringResource(R.string.settings_world_master_sub),
                            checked = settings.worldSystemEnabled,
                            onCheckedChange = onSetWorldEnabled,
                            divider = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiuliCalendarPermGroup(granted: Boolean, onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = AppTheme.colors
    Text(
        stringResource(R.string.cal_privacy_note),
        style = AppTypography.secondary,
        color = colors.status.onError,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
    )
    LiuliGroup {
        LiuliRowBase(divider = false, verticalPadding = LiuliPageGeometry.groupPadH, verticalAlignment = Alignment.Top) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cal_permission_title), style = AppTypography.bodyEmphasis, color = colors.text.primary, modifier = Modifier.weight(1f))
                    val statusTint = if (granted) colors.status.onSuccess else colors.status.onError
                    Icon(if (granted) AppActionIcons.Check else AppActionIcons.Warning, contentDescription = null, tint = statusTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (granted) R.string.cal_status_granted else R.string.cal_status_denied), style = AppTypography.label, color = statusTint)
                }
                if (!granted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiuliButton(onClick = onGrant, style = LiuliButtonStyle.Prominent) { Text(stringResource(R.string.cal_action_grant)) }
                        LiuliButton(onClick = onOpenSettings, style = LiuliButtonStyle.Text) { Text(stringResource(R.string.cal_action_settings)) }
                    }
                }
            }
        }
    }
}
