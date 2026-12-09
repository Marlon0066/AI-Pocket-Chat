package com.situ.aichat.ui.settings.hub

import com.situ.aichat.R
import com.situ.aichat.data.model.AppSettings
import com.situ.aichat.ui.settings.MemoryPreset
import com.situ.aichat.ui.settings.OfflineAtmospherePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** T1-8：设置主页 15 项目录骨架、行尾回显映射、搜索与图标纯度看门单测（卷二 §7 / E9）。 */
class SettingsHubValuesTest {

    @Test
    fun `设置主页目录锁定 16 项（2 大卡 + 4 组 12 核心 + 2 页脚）`() {
        assertEquals(16, SettingsHubEntry.entries.size)
        assertEquals(listOf(SettingsHubEntry.AI_SERVICE, SettingsHubEntry.APPEARANCE), SettingsHubEntry.heroEntries)
        assertEquals(listOf(SettingsHubEntry.ADVANCED, SettingsHubEntry.ABOUT), SettingsHubEntry.footerEntries)
        assertEquals(
            listOf(
                SettingsHubGroup.INTERACTION,
                SettingsHubGroup.MEMORY_AND_LORE,
                SettingsHubGroup.LIFE_AND_CREATION,
                SettingsHubGroup.SYSTEM_AND_DATA,
            ),
            SettingsHubGroup.entries,
        )
        assertEquals(3, SettingsHubEntry.entriesIn(SettingsHubGroup.INTERACTION).size)
        assertEquals(2, SettingsHubEntry.entriesIn(SettingsHubGroup.MEMORY_AND_LORE).size)
        assertEquals(4, SettingsHubEntry.entriesIn(SettingsHubGroup.LIFE_AND_CREATION).size)
        assertEquals(
            listOf(
                SettingsHubEntry.NOTIFICATIONS,
                SettingsHubEntry.STATUS_AND_LOG,
                SettingsHubEntry.BACKUP,
            ),
            SettingsHubEntry.entriesIn(SettingsHubGroup.SYSTEM_AND_DATA),
        )
    }

    @Test
    fun `行尾值映射覆盖后台未豁免警示、记忆预设名、陪伴开启数、氛围卡名与备份`() {
        val snap = SettingsHubSnapshot(
            activeConfigLabel = null,
            replySegmentRange = 2..6,
            stickersEnabled = true,
            offlineAtmosphere = OfflineAtmospherePreset.FIREFLY,
            memoryPreset = MemoryPreset.DEEP,
            enabledWorldBookCount = 0,
            companionActiveCount = 4,
            diaryAutoEnabled = true,
            diaryAutoTime = "21:30",
            momentAutoPostFrequency = 2,
            storyTemperature = 1.0,
            notificationsEnabled = true,
            activeNotifCategoryCount = 6,
            autoBackupEnabled = true,
            lastBackupAt = 1_700_000_000_000L,
        )

        val ai = trailingValueFor(SettingsHubEntry.AI_SERVICE, snap, true, "1.8.0")!!
        assertEquals(R.string.settings_api_not_configured, ai.textRes)
        assertTrue(ai.warning)

        // E5：未加载完成前（loaded=false 且 activeConfigLabel=null）不闪现琥珀「未配置」
        assertNull(trailingValueFor(SettingsHubEntry.AI_SERVICE, snap.copy(loaded = false), true, "1.8.0"))
        val aiReadyWhileUnloaded = trailingValueFor(
            SettingsHubEntry.AI_SERVICE,
            snap.copy(activeConfigLabel = "gpt-4o", loaded = false),
            true,
            "1.8.0",
        )!!
        assertEquals("gpt-4o", aiReadyWhileUnloaded.literalText)
        assertFalse(aiReadyWhileUnloaded.warning)

        val chat = trailingValueFor(SettingsHubEntry.CHAT_AND_STICKERS, snap, true, "1.8.0")!!
        assertEquals(R.string.settings_hub_val_chat_with_stickers, chat.textRes)
        assertEquals(listOf(2, 6), chat.formatArgs)

        val offline = trailingValueFor(SettingsHubEntry.OFFLINE_MEETING, snap, true, "1.8.0")!!
        assertEquals(R.string.offline_atmo_firefly_title, offline.textRes)

        val memDeep = trailingValueFor(SettingsHubEntry.MEMORY, snap, true, "1.8.0")!!
        assertEquals(R.string.mem_preset_deep_title, memDeep.textRes)
        val memCustom = trailingValueFor(SettingsHubEntry.MEMORY, snap.copy(memoryPreset = null), true, "1.8.0")!!
        assertEquals(R.string.settings_hub_val_memory_custom, memCustom.textRes)

        val companion = trailingValueFor(SettingsHubEntry.COMPANION, snap, true, "1.8.0")!!
        assertEquals(R.string.settings_hub_val_companion_count, companion.textRes)
        assertEquals(listOf(4), companion.formatArgs)
        val companionOff = trailingValueFor(SettingsHubEntry.COMPANION, snap.copy(companionActiveCount = 0), true, "1.8.0")!!
        assertEquals(R.string.settings_state_off, companionOff.textRes)

        // 通知行：未豁免时优先琥珀警示，豁免后回显活跃类别数
        val notifWarn = trailingValueFor(SettingsHubEntry.NOTIFICATIONS, snap, false, "1.8.0")!!
        assertEquals(R.string.settings_hub_val_bg_warn, notifWarn.textRes)
        assertTrue(notifWarn.warning)
        val notifOk = trailingValueFor(SettingsHubEntry.NOTIFICATIONS, snap, true, "1.8.0")!!
        assertEquals(R.string.settings_hub_val_notif_count, notifOk.textRes)
        assertEquals(listOf(6), notifOk.formatArgs)
        assertFalse(notifOk.warning)

        val backup = trailingValueFor(SettingsHubEntry.BACKUP, snap, true, "1.8.0", formattedBackupDate = { "9月28日" })!!
        assertEquals(R.string.settings_hub_val_backup_last, backup.textRes)
        assertEquals(listOf("9月28日"), backup.formatArgs)

        // 状态与日志三态回显：24h 有失败 > 后台未豁免 > 一切正常
        val slogFail = trailingValueFor(
            SettingsHubEntry.STATUS_AND_LOG,
            snap.copy(recentFailures24h = 3),
            isBatteryExempt = false,
            versionName = "1.8.0",
        )!!
        assertEquals(R.string.slog_hub_sub_fail, slogFail.textRes)
        assertEquals(listOf(3), slogFail.formatArgs)
        assertTrue(slogFail.warning)

        val slogBgWarn = trailingValueFor(
            SettingsHubEntry.STATUS_AND_LOG,
            snap.copy(recentFailures24h = 0),
            isBatteryExempt = false,
            versionName = "1.8.0",
        )!!
        assertEquals(R.string.slog_hub_sub_bg_warn, slogBgWarn.textRes)
        assertTrue(slogBgWarn.warning)

        val slogOk = trailingValueFor(
            SettingsHubEntry.STATUS_AND_LOG,
            snap.copy(recentFailures24h = 0),
            isBatteryExempt = true,
            versionName = "1.8.0",
        )!!
        assertEquals(R.string.slog_hub_sub_ok, slogOk.textRes)
        assertFalse(slogOk.warning)

        assertNull(trailingValueFor(SettingsHubEntry.ADVANCED, snap, true, "1.8.0"))
        val world = trailingValueFor(SettingsHubEntry.WORLD, snap.copy(worldVividnessTier = AppSettings.WORLD_VIVIDNESS_RICH), true, "1.8.0")!!
        assertEquals(R.string.world_vividness_rich_name, world.textRes)
    }

    @Test
    fun `行级搜索区分标题命中与关键词命中`() {
        val hitsTitle = filterSettingsHub(
            term = "外观",
            entries = listOf(SettingsHubEntry.AI_SERVICE, SettingsHubEntry.APPEARANCE),
            titleOf = { if (it == SettingsHubEntry.APPEARANCE) "外观与语言" else "AI 服务" },
            keywordsOf = { if (it == SettingsHubEntry.APPEARANCE) listOf("深色", "English") else listOf("API") },
        )
        assertEquals(1, hitsTitle.size)
        assertEquals(SettingsHubEntry.APPEARANCE, hitsTitle.first().entry)
        assertNull(hitsTitle.first().matchedKeyword)

        val hitsKw = filterSettingsHub(
            term = "english",
            entries = listOf(SettingsHubEntry.AI_SERVICE, SettingsHubEntry.APPEARANCE),
            titleOf = { if (it == SettingsHubEntry.APPEARANCE) "外观与语言" else "AI 服务" },
            keywordsOf = { if (it == SettingsHubEntry.APPEARANCE) listOf("深色", "English") else listOf("API") },
        )
        assertEquals(1, hitsKw.size)
        assertEquals(SettingsHubEntry.APPEARANCE, hitsKw.first().entry)
        assertEquals("English", hitsKw.first().matchedKeyword)
    }
}

/** T1-8 图标纯度看门：设置主页与双脸高级页零 androidx.compose.material.icons 导入（卷二 §9）。 */
class SettingsHubIconsConfinementTest {

    private fun resolveSource(relPath: String): File {
        val direct = File(relPath)
        if (direct.exists()) return direct
        val fromApp = File("src/main/java/$relPath")
        if (fromApp.exists()) return fromApp
        return File("app/src/main/java/$relPath")
    }

    @Test
    fun `设置主页目录与双脸高级页零material图标导入`() {
        val forbidden = listOf(
            "com/situ/aichat/ui/settings/hub/SettingsHubCatalog.kt",
            "com/situ/aichat/ui/settings/AdvancedSettingsScreen.kt",
            "com/situ/aichat/ui/liuli/settings/LiuliAdvancedSettingsScreen.kt",
        )
        forbidden.forEach { rel ->
            val file = resolveSource(rel)
            assertTrue("源码文件应存在：${file.absolutePath}", file.exists())
            val content = file.readText()
            assertFalse(
                "$rel 禁止导入 androidx.compose.material.icons.*",
                content.contains("androidx.compose.material.icons"),
            )
        }
    }
}
