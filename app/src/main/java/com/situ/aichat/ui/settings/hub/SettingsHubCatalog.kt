package com.situ.aichat.ui.settings.hub

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.situ.aichat.R
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppFeatureIcons
import com.situ.aichat.ui.designsystem.AppMomentIcons
import com.situ.aichat.ui.designsystem.AppNavIcons
import com.situ.aichat.ui.designsystem.AppProfileIcons
import com.situ.aichat.ui.designsystem.AppSettingsIcons
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone

/**
 * 设置主页 4 组核心分组（单源·暖陶与琉璃共用·卷二 §4.2 / §9 锁定顺序）。
 * 顶部双大卡（AI 服务 / 外观与语言）与底部 2 页脚（高级调优与诊断 / 关于）不属于这 4 组，单独渲染。
 */
enum class SettingsHubGroup(@param:StringRes val titleRes: Int) {
    INTERACTION(R.string.settings_hub_group_interaction),
    MEMORY_AND_LORE(R.string.settings_hub_group_memory_lore),
    LIFE_AND_CREATION(R.string.settings_hub_group_life_creation),
    SYSTEM_AND_DATA(R.string.settings_hub_group_system_data),
}

/**
 * 设置主页全部 16 个入口（2 大卡 + 12 分组 = 14 核心 + 2 页脚）唯一真相源。
 * 全族使用自绘 1.7px 圆头线性图标，0 处 `Icons.Filled.*`（卷二 §4.1 / §9）。
 */
enum class SettingsHubEntry(
    val group: SettingsHubGroup?,
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int? = null,
    val icon: ImageVector,
    val tileTone: LiuliTileTone,
    @param:ArrayRes val keywordsRes: Int,
) {
    // ── 顶部 2 列双大卡 ──
    AI_SERVICE(
        group = null,
        titleRes = R.string.settings_hub_ai_service,
        icon = AppSettingsIcons.Sparkle,
        tileTone = LiuliTileTone.Lilac,
        keywordsRes = R.array.settings_kw_ai_service,
    ),
    APPEARANCE(
        group = null,
        titleRes = R.string.appearance_lang_title,
        icon = AppSettingsIcons.Palette,
        tileTone = LiuliTileTone.Peach,
        keywordsRes = R.array.settings_kw_appearance,
    ),

    // ── ① 互动与陪伴（3）──
    CHAT_AND_STICKERS(
        group = SettingsHubGroup.INTERACTION,
        titleRes = R.string.chat_and_stickers_title,
        icon = AppNavIcons.Chat,
        tileTone = LiuliTileTone.Sky,
        keywordsRes = R.array.settings_kw_chat_stickers,
    ),
    VOICE(
        group = SettingsHubGroup.INTERACTION,
        titleRes = R.string.settings_hub_voice,
        icon = AppActionIcons.Mic,
        tileTone = LiuliTileTone.Sky,
        keywordsRes = R.array.settings_kw_voice,
    ),
    OFFLINE_MEETING(
        group = SettingsHubGroup.INTERACTION,
        titleRes = R.string.immersive_settings_title,
        icon = AppSettingsIcons.Moon,
        tileTone = LiuliTileTone.Sky,
        keywordsRes = R.array.settings_kw_offline,
    ),

    // ── ② 记忆与设定（2）──
    MEMORY(
        group = SettingsHubGroup.MEMORY_AND_LORE,
        titleRes = R.string.mem_settings_title,
        icon = AppSettingsIcons.MemoryCrystal,
        tileTone = LiuliTileTone.Lilac,
        keywordsRes = R.array.settings_kw_memory,
    ),
    WORLDBOOKS(
        group = SettingsHubGroup.MEMORY_AND_LORE,
        titleRes = R.string.wb_hub_title,
        icon = AppFeatureIcons.Worldbook,
        tileTone = LiuliTileTone.Lilac,
        keywordsRes = R.array.settings_kw_worldbooks,
    ),

    // ── ③ 生活与创作（4）──
    COMPANION(
        group = SettingsHubGroup.LIFE_AND_CREATION,
        titleRes = R.string.companion_settings_title,
        icon = AppMomentIcons.Heart,
        tileTone = LiuliTileTone.Mint,
        keywordsRes = R.array.settings_kw_companion,
    ),
    WORLD(
        group = SettingsHubGroup.LIFE_AND_CREATION,
        titleRes = R.string.settings_hub_world,
        icon = AppSettingsIcons.Globe,
        tileTone = LiuliTileTone.Mint,
        keywordsRes = R.array.settings_kw_world,
    ),
    DIARY_MOMENTS(
        group = SettingsHubGroup.LIFE_AND_CREATION,
        titleRes = R.string.diary_moment_title,
        icon = AppMomentIcons.Quill,
        tileTone = LiuliTileTone.Rose,
        keywordsRes = R.array.settings_kw_diary_moments,
    ),
    STORY(
        group = SettingsHubGroup.LIFE_AND_CREATION,
        titleRes = R.string.story_global_settings_title,
        icon = AppFeatureIcons.Story,
        tileTone = LiuliTileTone.Rose,
        keywordsRes = R.array.settings_kw_story,
    ),

    // ── ④ 系统与数据（3）──
    NOTIFICATIONS(
        group = SettingsHubGroup.SYSTEM_AND_DATA,
        titleRes = R.string.notif_bg_page_title,
        icon = AppMomentIcons.Bell,
        tileTone = LiuliTileTone.Gold,
        keywordsRes = R.array.settings_kw_notifications,
    ),
    STATUS_AND_LOG(
        group = SettingsHubGroup.SYSTEM_AND_DATA,
        titleRes = R.string.slog_title,
        icon = AppSettingsIcons.StatusPulse,
        tileTone = LiuliTileTone.Mint,
        keywordsRes = R.array.settings_kw_status_and_log,
    ),
    BACKUP(
        group = SettingsHubGroup.SYSTEM_AND_DATA,
        titleRes = R.string.backup_title,
        icon = AppSettingsIcons.CloudBackup,
        tileTone = LiuliTileTone.Gold,
        keywordsRes = R.array.settings_kw_backup,
    ),

    // ── 底部 2 页脚项 ──
    ADVANCED(
        group = null,
        titleRes = R.string.settings_hub_advanced,
        subtitleRes = R.string.settings_hub_advanced_subtitle,
        icon = AppProfileIcons.Tune,
        tileTone = LiuliTileTone.Lilac,
        keywordsRes = R.array.settings_kw_advanced,
    ),
    ABOUT(
        group = null,
        titleRes = R.string.about_title,
        icon = AppSettingsIcons.InfoCircle,
        tileTone = LiuliTileTone.Lilac,
        keywordsRes = R.array.settings_kw_about,
    ),
    ;

    companion object {
        val heroEntries: List<SettingsHubEntry> = listOf(AI_SERVICE, APPEARANCE)
        val footerEntries: List<SettingsHubEntry> = listOf(ADVANCED, ABOUT)
        fun entriesIn(group: SettingsHubGroup): List<SettingsHubEntry> =
            entries.filter { it.group == group }
    }
}
