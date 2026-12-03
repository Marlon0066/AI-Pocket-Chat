package com.situ.aichat.ui.contextlog.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.diagnostics.perf.PerfSettingsSites
import com.situ.aichat.diagnostics.perf.rememberSettingsWriteRecorder
import com.situ.aichat.ui.components.SettingsSliderRow
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppDialogTone
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import kotlin.math.roundToInt

private val ActionShape = RoundedCornerShape(12.dp)

/**
 * 记录与隐私管理半屏弹层内容（卷二 §4.7 锁定·暖陶 ModalBottomSheet 与琉璃 LiuliSheetShell 共用）。
 * 保留条数滑杆严格执行 F8（拖动更新本地态、松手才提交），清除正文与清空全部均经二次确认。
 */
@Composable
fun LogManageSheetContent(
    detailEnabled: Boolean,
    retentionCount: Int,
    storedCount: Int,
    onSetDetailEnabled: (Boolean) -> Unit,
    onCommitRetention: (Int) -> Unit,
    onPurgeFullText: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
    confirmDialogSlot: @Composable (
        title: String,
        body: String,
        confirmText: String,
        dismissText: String,
        danger: Boolean,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit = { title, body, confirmText, dismissText, danger, onConfirm, onDismiss ->
        AppDialog(
            onDismissRequest = onDismiss,
            title = title,
            body = body,
            confirmText = confirmText,
            onConfirm = onConfirm,
            confirmTone = if (danger) AppDialogTone.Danger else AppDialogTone.Primary,
            dismissText = dismissText,
            onDismiss = onDismiss,
        )
    },
    switchSlot: @Composable (checked: Boolean, onCheckedChange: (Boolean) -> Unit) -> Unit,
) {
    var confirmPurge by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val colors = AppTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = AppSpacing.s),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.m),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Switch) { onSetDetailEnabled(!detailEnabled) }
                .padding(vertical = AppSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.slog_manage_detail_title),
                    style = AppTypography.bodyEmphasis,
                    color = colors.text.primary,
                )
                Text(
                    text = stringResource(R.string.slog_manage_detail_desc),
                    style = AppTypography.caption,
                    color = colors.text.secondary,
                )
            }
            Spacer(Modifier.width(AppSpacing.m))
            switchSlot(detailEnabled, onSetDetailEnabled)
        }

        HorizontalDivider(thickness = 0.5.dp, color = colors.surface.stroke)

        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            LogRetentionSliderRow(
                savedCount = retentionCount,
                onCommit = onCommitRetention,
            )
            Text(
                text = stringResource(R.string.slog_manage_stored_info, storedCount),
                style = AppTypography.caption,
                color = colors.text.secondary,
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = colors.surface.stroke)

        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            ManageActionRow(
                title = stringResource(R.string.slog_manage_purge_title),
                subtitle = stringResource(R.string.slog_manage_purge_desc),
                destructive = false,
                onClick = { confirmPurge = true },
            )
            ManageActionRow(
                title = stringResource(R.string.slog_manage_clear_title),
                subtitle = stringResource(R.string.slog_manage_clear_desc),
                destructive = true,
                onClick = { confirmClear = true },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.xs, bottom = AppSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.s),
        ) {
            Icon(
                imageVector = AppActionIcons.Lock,
                contentDescription = null,
                tint = colors.text.tertiary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.slog_manage_privacy_note),
                style = AppTypography.caption,
                color = colors.text.tertiary,
            )
        }
    }

    if (confirmPurge) {
        confirmDialogSlot(
            stringResource(R.string.slog_manage_purge_title),
            stringResource(R.string.logv2_manage_purge_body),
            stringResource(R.string.slog_manage_confirm_purge),
            stringResource(R.string.clog_cancel),
            false,
            { confirmPurge = false; onPurgeFullText() },
            { confirmPurge = false },
        )
    }

    if (confirmClear) {
        confirmDialogSlot(
            stringResource(R.string.slog_manage_clear_title),
            stringResource(R.string.clog_clear_body),
            stringResource(R.string.slog_manage_confirm_clear),
            stringResource(R.string.clog_cancel),
            true,
            { confirmClear = false; onClearAll() },
            { confirmClear = false },
        )
    }
}

/**
 * 保留条数滑杆（F8 锁定·独立抽出供 Robolectric 拖拽直测）：
 * 拖动中只更本地态、0 次写库，松手 `onValueChangeFinished` 才提交并打点 `rememberSettingsWriteRecorder`。
 */
@Composable
internal fun LogRetentionSliderRow(savedCount: Int, onCommit: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Int?>(null) }
    val shown = dragging ?: savedCount
    val writeRecorder = rememberSettingsWriteRecorder(
        PerfSettingsSites.SCREEN_CONTEXT_LOG,
        PerfSettingsSites.KEY_LOG_RETENTION,
    )
    SettingsSliderRow(
        label = stringResource(R.string.slog_manage_retention_title),
        valueLabel = stringResource(R.string.slog_manage_retention_val, shown),
        value = shown.toFloat(),
        valueRange = 10f..500f,
        steps = 48,
        onManualInput = onCommit,
        onValueChangeFinished = {
            dragging?.let(onCommit)
            dragging = null
            writeRecorder.onGestureEnd()
        },
        onValueChange = {
            dragging = (it / 10f).roundToInt() * 10
            writeRecorder.onTick()
        },
    )
}

@Composable
private fun ManageActionRow(
    title: String,
    subtitle: String,
    destructive: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val bg = if (destructive) colors.status.errorContainer else colors.surface.sunken
    val fg = if (destructive) colors.status.onError else colors.text.primary
    val sub = if (destructive) colors.status.onError.copy(alpha = 0.8f) else colors.text.secondary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(ActionShape)
            .background(bg)
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column {
            Text(title, style = AppTypography.label.copy(fontWeight = FontWeight(600)), color = fg)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = AppTypography.caption, color = sub)
        }
    }
}
