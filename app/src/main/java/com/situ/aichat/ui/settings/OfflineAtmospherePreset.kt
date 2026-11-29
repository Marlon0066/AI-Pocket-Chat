package com.situ.aichat.ui.settings

import com.situ.aichat.data.model.AppSettings

/**
 * 线下剧场 4 张默认氛围卡模型（卷二 §3.4 锁定）。
 *
 * 直接映射到既有的 `offlineBackgroundStyleRaw` / `offlineParticleStyleRaw` / `offlineBackgroundColor`，
 * 零改动 `OfflineBackgroundView` 渲染管线。
 */
enum class OfflineAtmospherePreset(
    val backgroundStyleRaw: String,
    val particleStyleRaw: String?,
    val backgroundColorHex: String?,
) {
    STARS(
        backgroundStyleRaw = "particle",
        particleStyleRaw = "stars",
        backgroundColorHex = null,
    ),
    FIREFLY(
        backgroundStyleRaw = "particle",
        particleStyleRaw = "firefly",
        backgroundColorHex = null,
    ),
    DUST(
        backgroundStyleRaw = "particle",
        particleStyleRaw = "dust",
        backgroundColorHex = null,
    ),
    PURE_NIGHT(
        backgroundStyleRaw = "solidColor",
        particleStyleRaw = null,
        backgroundColorHex = "120F0E",
    );

    companion object {
        const val PURE_NIGHT_HEX = "120F0E"

        /** 从持久化设置映射回 4 张氛围卡；历史 `"customImage"` 或未知值自动归入 [STARS]。 */
        fun fromSettings(s: AppSettings): OfflineAtmospherePreset =
            if (s.offlineBackgroundStyleRaw == "solidColor") {
                PURE_NIGHT
            } else {
                when (s.offlineParticleStyleRaw) {
                    "firefly" -> FIREFLY
                    "dust" -> DUST
                    else -> STARS
                }
            }
    }
}
