package com.situ.aichat.ui.liuli.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.liuli.designsystem.LiuliPalette
import com.situ.aichat.ui.liuli.page.LiuliGroup
import com.situ.aichat.ui.liuli.page.LiuliNavRow
import com.situ.aichat.ui.liuli.page.LiuliSegmentRow
import com.situ.aichat.ui.liuli.page.LiuliToggleRow
import com.situ.aichat.ui.settings.WORLD_TIMEZONES
import com.situ.aichat.ui.settings.WorldSettingsUiState
import com.situ.aichat.ui.settings.gmtOffsetShort
import java.time.ZoneId

/** 世界设置页的写口（与暖陶 `WorldSettingsViewModel` 一一对应）。 */
@Immutable
data class LiuliWorldSettingsCallbacks(
    val onSetVividness: (String) -> Unit,
    val onOpenTimezoneSheet: () -> Unit,
    val onSetRelationships: (Boolean) -> Unit,
    val onSetRomance: (Boolean) -> Unit,
    val onOpenResidentSheet: () -> Unit,
)

/** 世界设置各组（琉璃·卷二 §4.7：鲜活度升级为 3 档胶囊分段条 + 动态脚注）。 */
@Composable
internal fun ColumnScope.liuliWorldSettingsGroups(
    state: WorldSettingsUiState,
    callbacks: LiuliWorldSettingsCallbacks,
) {
    val vividnessDesc = when (state.vividnessTier) {
        AppSettings.WORLD_VIVIDNESS_LITE -> stringResource(R.string.world_vividness_lite_desc)
        AppSettings.WORLD_VIVIDNESS_RICH -> stringResource(R.string.world_vividness_rich_desc)
        else -> stringResource(R.string.world_vividness_std_desc)
    }
    LiuliGroup(
        header = stringResource(R.string.world_vividness_section),
        footer = "$vividnessDesc ${stringResource(R.string.world_vividness_foot)}",
    ) {
        LiuliSegmentRow(
            title = null,
            options = listOf(AppSettings.WORLD_VIVIDNESS_LITE, AppSettings.WORLD_VIVIDNESS_STANDARD, AppSettings.WORLD_VIVIDNESS_RICH),
            selected = state.vividnessTier,
            label = { tier ->
                when (tier) {
                    AppSettings.WORLD_VIVIDNESS_LITE -> stringResource(R.string.world_vividness_lite_name)
                    AppSettings.WORLD_VIVIDNESS_RICH -> stringResource(R.string.world_vividness_rich_name)
                    else -> stringResource(R.string.world_vividness_std_name)
                }
            },
            onSelect = callbacks.onSetVividness,
            divider = false,
        )
    }

    LiuliGroup(header = stringResource(R.string.world_tz_section)) {
        val tzValue = if (state.timezoneId == null) {
            stringResource(R.string.world_tz_follow_device) + GMT_PREFIX + gmtOffsetShort(ZoneId.systemDefault().id)
        } else {
            val name = WORLD_TIMEZONES.firstOrNull { it.zoneId == state.timezoneId }
                ?.let { stringResource(it.nameRes) } ?: state.timezoneId
            "$name$GMT_PREFIX" + gmtOffsetShort(state.timezoneId)
        }
        LiuliNavRow(
            title = stringResource(R.string.world_tz_row_title),
            subtitle = stringResource(R.string.world_tz_row_sub),
            value = tzValue,
            onClick = callbacks.onOpenTimezoneSheet,
            icon = AppActionIcons.Clock,
            tileColor = LiuliPalette.tileWorld,
            divider = false,
        )
    }

    LiuliGroup(
        header = stringResource(R.string.world_pairs_section),
        footer = stringResource(R.string.world_pairs_foot),
    ) {
        LiuliToggleRow(
            title = stringResource(R.string.world_pairs_rel_title),
            subtitle = stringResource(R.string.world_pairs_rel_sub),
            checked = state.relationshipsEnabled,
            onCheckedChange = callbacks.onSetRelationships,
            divider = false,
        )
        LiuliToggleRow(
            title = stringResource(R.string.world_pairs_rom_title),
            subtitle = stringResource(R.string.world_pairs_rom_sub),
            checked = state.romanceEnabled,
            onCheckedChange = callbacks.onSetRomance,
        )
    }

    LiuliGroup(
        header = stringResource(R.string.world_resident_section),
        footer = stringResource(R.string.world_resident_foot),
    ) {
        LiuliNavRow(
            title = stringResource(R.string.world_resident_entry_title),
            subtitle = stringResource(R.string.settings_world_new_resident_sub) + TAG_SEP +
                stringResource(R.string.world_resident_entry_sub, state.residentCount, state.residentCap),
            onClick = callbacks.onOpenResidentSheet,
            icon = Icons.Filled.Add,
            tileColor = LiuliPalette.tileWorld,
            divider = false,
        )
    }
}

private const val TAG_SEP = " · "
private const val GMT_PREFIX = " · GMT"
