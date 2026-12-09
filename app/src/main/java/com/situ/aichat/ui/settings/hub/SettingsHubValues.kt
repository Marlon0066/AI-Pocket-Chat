package com.situ.aichat.ui.settings.hub

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.tts.TtsProviderType
import com.situ.aichat.ui.settings.MemoryPreset
import com.situ.aichat.ui.settings.OfflineAtmospherePreset
import com.situ.aichat.ui.settings.labelRes
import com.situ.aichat.ui.settings.titleRes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 设置主页聚合快照（只读·驱动双大卡与 15 项行尾回显·卷二 §4.2）。 */
@Immutable
data class SettingsHubSnapshot(
    val activeConfigLabel: String? = null,
    val appSkin: AppSkin = AppSkin.DEFAULT,
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val replySegmentRange: IntRange = AppSettings.DEFAULT_REPLY_SEGMENT_MIN..AppSettings.DEFAULT_REPLY_SEGMENT_MAX,
    val stickersEnabled: Boolean = false,
    val ttsProviderName: String = TtsProviderType.SYSTEM.displayName,
    val offlineAtmosphere: OfflineAtmospherePreset = OfflineAtmospherePreset.STARS,
    val memoryPreset: MemoryPreset? = MemoryPreset.BALANCED,
    val enabledWorldBookCount: Int = 0,
    val companionActiveCount: Int = 5,
    val worldSystemEnabled: Boolean = false,
    val worldVividnessTier: String = AppSettings.WORLD_VIVIDNESS_STANDARD,
    val diaryAutoEnabled: Boolean = false,
    val diaryAutoTime: String = "21:00",
    val momentAutoPostFrequency: Int = 2,
    val storyTemperature: Double = AppSettings.DEFAULT_STORY_CREATION_TEMPERATURE,
    val notificationsEnabled: Boolean = true,
    val activeNotifCategoryCount: Int? = null,
    val autoBackupEnabled: Boolean = false,
    val lastBackupAt: Long = 0L,
    val recentFailures24h: Int = 0,
)

/** 纯逻辑映射出的行尾回显描述：资源串或字面量 + 可选警示色标记。 */
@Immutable
data class SettingsHubTrailingValue(
    @param:StringRes val textRes: Int? = null,
    val literalText: String? = null,
    val formatArgs: List<Any> = emptyList(),
    val warning: Boolean = false,
) {
    @Composable
    fun resolve(): String = when {
        literalText != null -> literalText
        textRes != null && formatArgs.isEmpty() -> stringResource(textRes)
        textRes != null -> stringResource(textRes, *formatArgs.toTypedArray())
        else -> ""
    }
}

internal fun formatBackupDate(
    epochMillis: Long,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val pattern = if (locale.language == "zh") "M月d日" else "MMM d"
    return Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(DateTimeFormatter.ofPattern(pattern, locale))
}

/**
 * 纯函数：为设置主页 15 项入口计算行尾当前值（T1 可直接单测）。
 * 通知行在 `!isBatteryExempt` 时强制优先显示琥珀警示值（卷二 §4.2）。
 */
fun trailingValueFor(
    entry: SettingsHubEntry,
    snapshot: SettingsHubSnapshot,
    isBatteryExempt: Boolean,
    versionName: String,
    formattedBackupDate: (Long) -> String = { formatBackupDate(it) },
    skinLabel: (AppSkin) -> String = { "" },
    modeLabel: (AppearanceMode) -> String = { "" },
): SettingsHubTrailingValue? = when (entry) {
    SettingsHubEntry.AI_SERVICE -> if (snapshot.activeConfigLabel != null) {
        SettingsHubTrailingValue(literalText = snapshot.activeConfigLabel)
    } else {
        SettingsHubTrailingValue(textRes = R.string.settings_api_not_configured, warning = true)
    }
    SettingsHubEntry.APPEARANCE -> {
        val left = skinLabel(snapshot.appSkin)
        val right = modeLabel(snapshot.appearanceMode)
        if (left.isNotEmpty() && right.isNotEmpty()) SettingsHubTrailingValue(literalText = "$left · $right") else null
    }
    SettingsHubEntry.CHAT_AND_STICKERS -> SettingsHubTrailingValue(
        textRes = if (snapshot.stickersEnabled) R.string.settings_hub_val_chat_with_stickers else R.string.settings_hub_val_chat_only,
        formatArgs = listOf(snapshot.replySegmentRange.first, snapshot.replySegmentRange.last),
    )
    SettingsHubEntry.VOICE -> SettingsHubTrailingValue(literalText = snapshot.ttsProviderName)
    SettingsHubEntry.OFFLINE_MEETING -> SettingsHubTrailingValue(textRes = snapshot.offlineAtmosphere.titleRes())
    SettingsHubEntry.MEMORY -> SettingsHubTrailingValue(
        textRes = when (snapshot.memoryPreset) {
            MemoryPreset.LITE -> R.string.mem_preset_lite_title
            MemoryPreset.BALANCED -> R.string.mem_preset_balanced_title
            MemoryPreset.DEEP -> R.string.mem_preset_deep_title
            null -> R.string.settings_hub_val_memory_custom
        },
    )
    SettingsHubEntry.WORLDBOOKS -> if (snapshot.enabledWorldBookCount > 0) {
        SettingsHubTrailingValue(textRes = R.string.settings_hub_val_worldbook_count, formatArgs = listOf(snapshot.enabledWorldBookCount))
    } else {
        SettingsHubTrailingValue(textRes = R.string.settings_hub_val_worldbook_none)
    }
    SettingsHubEntry.COMPANION -> if (snapshot.companionActiveCount > 0) {
        SettingsHubTrailingValue(textRes = R.string.settings_hub_val_companion_count, formatArgs = listOf(snapshot.companionActiveCount))
    } else {
        SettingsHubTrailingValue(textRes = R.string.settings_state_off)
    }
    SettingsHubEntry.WORLD -> SettingsHubTrailingValue(
        textRes = when (snapshot.worldVividnessTier) {
            AppSettings.WORLD_VIVIDNESS_LITE -> R.string.world_vividness_lite_name
            AppSettings.WORLD_VIVIDNESS_RICH -> R.string.world_vividness_rich_name
            else -> R.string.world_vividness_std_name
        },
    )
    SettingsHubEntry.DIARY_MOMENTS -> when {
        snapshot.diaryAutoEnabled -> SettingsHubTrailingValue(
            textRes = R.string.settings_hub_val_diary_daily,
            formatArgs = listOf(snapshot.diaryAutoTime),
        )
        snapshot.momentAutoPostFrequency > 0 -> SettingsHubTrailingValue(
            textRes = R.string.settings_hub_val_moment_freq,
            formatArgs = listOf(snapshot.momentAutoPostFrequency),
        )
        else -> SettingsHubTrailingValue(textRes = R.string.settings_hub_val_diary_off)
    }
    SettingsHubEntry.STORY -> SettingsHubTrailingValue(
        textRes = R.string.settings_hub_val_story_temp,
        formatArgs = listOf(String.format(Locale.US, "%.1f", snapshot.storyTemperature)),
    )
    SettingsHubEntry.NOTIFICATIONS -> when {
        !isBatteryExempt -> SettingsHubTrailingValue(textRes = R.string.settings_hub_val_bg_warn, warning = true)
        snapshot.activeNotifCategoryCount != null -> SettingsHubTrailingValue(
            textRes = R.string.settings_hub_val_notif_count,
            formatArgs = listOf(snapshot.activeNotifCategoryCount),
        )
        else -> SettingsHubTrailingValue(
            textRes = if (snapshot.notificationsEnabled) R.string.settings_state_on else R.string.settings_state_off,
        )
    }
    SettingsHubEntry.STATUS_AND_LOG -> when {
        snapshot.recentFailures24h > 0 -> SettingsHubTrailingValue(
            textRes = R.string.slog_hub_sub_fail,
            formatArgs = listOf(snapshot.recentFailures24h),
            warning = true,
        )
        !isBatteryExempt -> SettingsHubTrailingValue(
            textRes = R.string.slog_hub_sub_bg_warn,
            warning = true,
        )
        else -> SettingsHubTrailingValue(
            textRes = R.string.slog_hub_sub_ok,
            warning = false,
        )
    }
    SettingsHubEntry.BACKUP -> when {
        !snapshot.autoBackupEnabled -> null
        snapshot.lastBackupAt > 0L -> SettingsHubTrailingValue(
            textRes = R.string.settings_hub_val_backup_last,
            formatArgs = listOf(formattedBackupDate(snapshot.lastBackupAt)),
        )
        else -> SettingsHubTrailingValue(textRes = R.string.settings_hub_val_backup_pending)
    }
    SettingsHubEntry.ADVANCED -> null
    SettingsHubEntry.ABOUT -> SettingsHubTrailingValue(literalText = versionName)
}

@Composable
internal fun resolvedTrailingValue(
    entry: SettingsHubEntry,
    snapshot: SettingsHubSnapshot,
    isBatteryExempt: Boolean,
    versionName: String,
): Pair<String?, Boolean> {
    val skinName = stringResource(snapshot.appSkin.labelRes())
    val modeName = stringResource(snapshot.appearanceMode.labelRes())
    val tv = trailingValueFor(
        entry = entry,
        snapshot = snapshot,
        isBatteryExempt = isBatteryExempt,
        versionName = versionName,
        skinLabel = { skinName },
        modeLabel = { modeName },
    ) ?: return null to false
    return tv.resolve() to tv.warning
}
