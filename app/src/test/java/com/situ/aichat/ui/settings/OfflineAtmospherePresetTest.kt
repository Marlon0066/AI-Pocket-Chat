package com.situ.aichat.ui.settings

import com.situ.aichat.data.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 卷二 T1-7（E8）：验证 [OfflineAtmospherePreset] 4 卡与 `backgroundStyle/particleStyle/backgroundColor`
 * 双向映射，以及历史 `customImage` / 任意 `solidColor` 升级回落。
 */
class OfflineAtmospherePresetTest {

    @Test
    fun presetWritePayloads_matchLockedSpec() {
        assertEquals("particle", OfflineAtmospherePreset.STARS.backgroundStyleRaw)
        assertEquals("stars", OfflineAtmospherePreset.STARS.particleStyleRaw)
        assertNull(OfflineAtmospherePreset.STARS.backgroundColorHex)

        assertEquals("particle", OfflineAtmospherePreset.FIREFLY.backgroundStyleRaw)
        assertEquals("firefly", OfflineAtmospherePreset.FIREFLY.particleStyleRaw)
        assertNull(OfflineAtmospherePreset.FIREFLY.backgroundColorHex)

        assertEquals("particle", OfflineAtmospherePreset.DUST.backgroundStyleRaw)
        assertEquals("dust", OfflineAtmospherePreset.DUST.particleStyleRaw)
        assertNull(OfflineAtmospherePreset.DUST.backgroundColorHex)

        assertEquals("solidColor", OfflineAtmospherePreset.PURE_NIGHT.backgroundStyleRaw)
        assertNull(OfflineAtmospherePreset.PURE_NIGHT.particleStyleRaw)
        assertEquals("120F0E", OfflineAtmospherePreset.PURE_NIGHT.backgroundColorHex)
    }

    @Test
    fun fromSettings_mapsAllFourModesAndLegacyFallbacks() {
        assertEquals(
            OfflineAtmospherePreset.STARS,
            OfflineAtmospherePreset.fromSettings(AppSettings(offlineBackgroundStyleRaw = "particle", offlineParticleStyleRaw = "stars")),
        )
        assertEquals(
            OfflineAtmospherePreset.FIREFLY,
            OfflineAtmospherePreset.fromSettings(AppSettings(offlineBackgroundStyleRaw = "particle", offlineParticleStyleRaw = "firefly")),
        )
        assertEquals(
            OfflineAtmospherePreset.DUST,
            OfflineAtmospherePreset.fromSettings(AppSettings(offlineBackgroundStyleRaw = "particle", offlineParticleStyleRaw = "dust")),
        )
        // 任意 solidColor（含历史自定义 hex）映射至 PURE_NIGHT
        assertEquals(
            OfflineAtmospherePreset.PURE_NIGHT,
            OfflineAtmospherePreset.fromSettings(AppSettings(offlineBackgroundStyleRaw = "solidColor", offlineBackgroundColor = "FF6B6B")),
        )
        // 历史 customImage 自动归入 STARS
        assertEquals(
            OfflineAtmospherePreset.STARS,
            OfflineAtmospherePreset.fromSettings(AppSettings(offlineBackgroundStyleRaw = "customImage", offlineParticleStyleRaw = "stars")),
        )
    }
}
