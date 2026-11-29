package com.situ.aichat.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.ui.components.SettingsSwitchRow
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSlider
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliSliderRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow

// 免打扰滑条范围（图纸锁定）：起点 20:00–23:30、终点 05:00–11:00，均 30min 步进。
internal const val QUIET_START_MIN = 1200f
internal const val QUIET_START_MAX = 1410f
internal const val QUIET_START_STEPS = 6
internal const val QUIET_END_MIN = 300f
internal const val QUIET_END_MAX = 660f
internal const val QUIET_END_STEPS = 11

/** 深夜免打扰底部选时弹层（暖陶壳）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WarmNotificationQuietHoursSheet(
    enabled: Boolean,
    startMinute: Int,
    endMinute: Int,
    onSetEnabled: (Boolean) -> Unit,
    onSetStart: (Int) -> Unit,
    onSetEnd: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var liveStart by remember(startMinute) { mutableFloatStateOf(startMinute.toFloat()) }
    var liveEnd by remember(endMinute) { mutableFloatStateOf(endMinute.toFloat()) }
    AppSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.notif_quiet_hours_label),
        onClose = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsSwitchRow(
                title = stringResource(R.string.notif_quiet_hours_label),
                subtitle = stringResource(R.string.notif_quiet_hours_desc),
                checked = enabled,
                onCheckedChange = onSetEnabled,
            )
            if (enabled) {
                Text(
                    stringResource(
                        R.string.notif_quiet_hours_range,
                        formatMinuteOfDay(snapToHalfHour(liveStart)),
                        formatMinuteOfDay(snapToHalfHour(liveEnd)),
                    ),
                    style = AppTypography.settingsRowSubtitle,
                    color = colors.text.secondary,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                WarmQuietSlider(
                    label = stringResource(R.string.notif_quiet_hours_start_label, formatMinuteOfDay(snapToHalfHour(liveStart))),
                    value = liveStart,
                    valueRange = QUIET_START_MIN..QUIET_START_MAX,
                    steps = QUIET_START_STEPS,
                    onValueChange = { liveStart = it },
                    onValueChangeFinished = { onSetStart(snapToHalfHour(liveStart)) },
                )
                WarmQuietSlider(
                    label = stringResource(R.string.notif_quiet_hours_end_label, formatMinuteOfDay(snapToHalfHour(liveEnd))),
                    value = liveEnd,
                    valueRange = QUIET_END_MIN..QUIET_END_MAX,
                    steps = QUIET_END_STEPS,
                    onValueChange = { liveEnd = it },
                    onValueChangeFinished = { onSetEnd(snapToHalfHour(liveEnd)) },
                )
            }
        }
    }
}

@Composable
private fun WarmQuietSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(label, style = AppTypography.settingsRowSubtitle, color = AppTheme.colors.text.secondary)
        AppSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
        )
    }
}

/** 深夜免打扰底部选时弹层（琉璃玻璃壳）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliNotificationQuietHoursSheet(
    enabled: Boolean,
    startMinute: Int,
    endMinute: Int,
    onSetEnabled: (Boolean) -> Unit,
    onSetStart: (Int) -> Unit,
    onSetEnd: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var liveStart by remember(startMinute) { mutableFloatStateOf(startMinute.toFloat()) }
    var liveEnd by remember(endMinute) { mutableFloatStateOf(endMinute.toFloat()) }
    LiuliSheetShell(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.notif_quiet_hours_label),
        subtitle = stringResource(R.string.notif_quiet_hours_desc),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
            LiuliGroup(
                footer = if (enabled) {
                    stringResource(
                        R.string.notif_quiet_hours_range,
                        formatMinuteOfDay(snapToHalfHour(liveStart)),
                        formatMinuteOfDay(snapToHalfHour(liveEnd)),
                    )
                } else {
                    null
                },
            ) {
                LiuliToggleRow(
                    title = stringResource(R.string.notif_quiet_hours_label),
                    checked = enabled,
                    onCheckedChange = onSetEnabled,
                    divider = false,
                )
                if (enabled) {
                    LiuliSliderRow(
                        title = stringResource(R.string.notif_quiet_hours_start_label, formatMinuteOfDay(snapToHalfHour(liveStart))),
                        value = liveStart,
                        onValueChange = { liveStart = it },
                        onValueChangeFinished = { onSetStart(snapToHalfHour(liveStart)) },
                        valueRange = QUIET_START_MIN..QUIET_START_MAX,
                        steps = QUIET_START_STEPS,
                    )
                    LiuliSliderRow(
                        title = stringResource(R.string.notif_quiet_hours_end_label, formatMinuteOfDay(snapToHalfHour(liveEnd))),
                        value = liveEnd,
                        onValueChange = { liveEnd = it },
                        onValueChangeFinished = { onSetEnd(snapToHalfHour(liveEnd)) },
                        valueRange = QUIET_END_MIN..QUIET_END_MAX,
                        steps = QUIET_END_STEPS,
                    )
                }
            }
        }
    }
}
