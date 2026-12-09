package com.situ.aichat.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide lightweight settings (DataStore). The iOS app keeps these on the AppSettings @Model;
 * on Android, app-wide flags live in DataStore.
 *
 * Agreement gate mirrors iOS `UserAgreementView.currentVersion`: we store the accepted version
 * string and re-prompt whenever [CURRENT_AGREEMENT_VERSION] is bumped.
 */
@Singleton
class SettingsPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    @Volatile
    private var cachedAppearanceMode: AppearanceMode = AppearanceMode.SYSTEM
    val currentAppearanceMode: AppearanceMode get() = cachedAppearanceMode

    @Volatile
    private var cachedAppSkin: AppSkin = AppSkin.DEFAULT
    val currentAppSkin: AppSkin get() = cachedAppSkin

    @Volatile
    private var cachedUseDynamicColor: Boolean = false
    val currentUseDynamicColor: Boolean get() = cachedUseDynamicColor

    @Volatile
    private var cachedBottomNavOpacity: Float = DEFAULT_BOTTOM_NAV_OPACITY
    val currentBottomNavOpacity: Float get() = cachedBottomNavOpacity

    @Volatile
    private var cachedAdvancedModeEnabled: Boolean = false
    val currentAdvancedModeEnabled: Boolean get() = cachedAdvancedModeEnabled

    val acceptedAgreementVersion: Flow<String> =
        dataStore.data.map { it[KEY_AGREEMENT_VERSION] ?: "" }

    /** True until the current agreement version has been accepted. */
    val needsAgreement: Flow<Boolean> =
        acceptedAgreementVersion.map { it != CURRENT_AGREEMENT_VERSION }

    suspend fun acceptCurrentAgreement() {
        dataStore.edit { it[KEY_AGREEMENT_VERSION] = CURRENT_AGREEMENT_VERSION }
    }

    // MARK: - 首启欢迎引导（11.4b；对齐 iOS hasCompletedOnboarding，协议同意后、首启一次）

    /** 是否已看过首启 4 页欢迎引导（默认 false → 首启展示一次）。 */
    val hasCompletedOnboarding: Flow<Boolean> =
        dataStore.data.map { it[KEY_COMPLETED_ONBOARDING] ?: false }

    suspend fun completeOnboarding() {
        dataStore.edit { it[KEY_COMPLETED_ONBOARDING] = true }
    }

    // MARK: - 后台可靠性引导（13.7a；首次开启依赖后台的功能时主动弹一次，关了不再弹）

    /** 是否已弹过 HyperOS 后台可靠性引导（默认 false → 首次开启后台功能时弹一次；设备本地，不进备份）。 */
    val hasPromptedReliability: Flow<Boolean> =
        dataStore.data.map { it[KEY_PROMPTED_RELIABILITY] ?: false }

    suspend fun markReliabilityPrompted() {
        dataStore.edit { it[KEY_PROMPTED_RELIABILITY] = true }
    }

    // MARK: - 高级模式（15.2-P1 批0 / P1-24；对齐 iOS SettingsView.swift:22 @AppStorage("advancedModeEnabled")）

    /**
     * 高级模式开关（默认 false=设置首屏隐藏高级分组，新用户不被高级项淹没）。纯可见性 gate，
     * 不影响既有设置的运行。设备本地（=iOS UserDefaults 语义），不进备份。
     */
    val advancedModeEnabled: Flow<Boolean> =
        dataStore.data.map { it[KEY_ADVANCED_MODE] ?: false }
            .onEach { cachedAdvancedModeEnabled = it }

    suspend fun setAdvancedModeEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ADVANCED_MODE] = enabled }
    }

    // MARK: - 外观（11.4a；对齐 iOS appearanceMode + 安卓特有 Material You 动态取色开关）

    /** 深浅模式（默认跟随系统，对齐 iOS `AppearanceMode` 默认 .system）。 */
    val appearanceMode: Flow<AppearanceMode> =
        dataStore.data.map { AppearanceMode.fromRaw(it[KEY_APPEARANCE_MODE]) }
            .onEach { cachedAppearanceMode = it }

    /**
     * Material You 动态取色开关（安卓特有）。**Fable-5 Phase 0 起默认关**=品牌陶土玫调色板，
     * Monet 降为 opt-in「跟随壁纸」（设计语言 §1.5）。老用户曾显式开过的仍保留其选择（DataStore 有存值）。
     */
    val useDynamicColor: Flow<Boolean> =
        dataStore.data.map { it[KEY_USE_DYNAMIC_COLOR] ?: false }
            .onEach { cachedUseDynamicColor = it }

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        dataStore.edit { it[KEY_APPEARANCE_MODE] = mode.raw }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_USE_DYNAMIC_COLOR] = enabled }
    }

    // MARK: - 界面「脸」（琉璃第二张脸·2026-09-04·见 FABLE5_THEME_LIULI_PROPOSAL.md §7.1）

    /**
     * 界面「脸」（默认琉璃 [AppSkin.DEFAULT]·用户 2026-09-28 拍板）。与深浅模式正交；用户在外观设置切换。设备本地（=iOS UserDefaults 语义）。
     * DataStore key 沿用历史串 `"theme_palette"`（不迁移·老值 `"qinghua"` 由 [AppSkin.fromRaw] 回退默认脸）。
     */
    val appSkin: Flow<AppSkin> =
        dataStore.data.map { AppSkin.fromRaw(it[KEY_THEME_PALETTE]) }
            .onEach { cachedAppSkin = it }

    suspend fun setAppSkin(skin: AppSkin) {
        dataStore.edit { it[KEY_THEME_PALETTE] = skin.raw }
    }

    /**
     * 悬浮底栏背景不透明度（过渡丝滑化·A1；卷二退役 UI 滑杆并锁定黄金值 0.90f）。
     */
    val bottomNavOpacity: Flow<Float> =
        dataStore.data.map { it[KEY_BOTTOM_NAV_OPACITY] ?: DEFAULT_BOTTOM_NAV_OPACITY }
            .onEach { cachedBottomNavOpacity = it }

    suspend fun setBottomNavOpacity(opacity: Float) {
        dataStore.edit { it[KEY_BOTTOM_NAV_OPACITY] = opacity }
    }

    /** 一次性幂等迁移（卷二）：移除历史旧滑杆值使读侧统一回落黄金值 0.90f。 */
    suspend fun migrateBottomNavOpacityV1Once() {
        dataStore.edit { p ->
            if (p[KEY_BOTTOM_NAV_OPACITY_MIGRATED_V1] == true) return@edit
            p.remove(KEY_BOTTOM_NAV_OPACITY)
            p[KEY_BOTTOM_NAV_OPACITY_MIGRATED_V1] = true
        }
    }

    /** 上下文日志首页上次停留的分段（四期·图纸四·设备本地·不进备份）；取值 = `LogHomeTab.raw`，空串 = 从没选过。 */
    val contextLogHomeTab: Flow<String> =
        dataStore.data.map { it[KEY_CONTEXT_LOG_HOME_TAB] ?: "" }

    suspend fun setContextLogHomeTab(raw: String) {
        dataStore.edit { it[KEY_CONTEXT_LOG_HOME_TAB] = raw }
    }

    /** 是否已跑完存量官方原住民水彩肖像一次性补齐（卷一图纸 §3.4）。 */
    suspend fun isNativePortraitsBackfilled(): Boolean =
        dataStore.data.first()[KEY_NATIVE_PORTRAITS_BACKFILLED_V1] ?: false

    suspend fun markNativePortraitsBackfilled() {
        dataStore.edit { it[KEY_NATIVE_PORTRAITS_BACKFILLED_V1] = true }
    }

    companion object {
        /** Mirrors iOS `UserAgreementView.currentVersion`. Bump to re-prompt all users. */
        const val CURRENT_AGREEMENT_VERSION = "1.1"
        private val KEY_AGREEMENT_VERSION = stringPreferencesKey("accepted_agreement_version")
        private val KEY_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        private val KEY_PROMPTED_RELIABILITY = booleanPreferencesKey("has_prompted_reliability")
        private val KEY_ADVANCED_MODE = booleanPreferencesKey("advanced_mode_enabled")
        private val KEY_APPEARANCE_MODE = stringPreferencesKey("appearance_mode")
        private val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        private val KEY_THEME_PALETTE = stringPreferencesKey("theme_palette")
        /** 暖陶悬浮底栏黄金默认不透明度（卷二锁定 0.90f）。 */
        const val DEFAULT_BOTTOM_NAV_OPACITY = 0.90f
        private val KEY_BOTTOM_NAV_OPACITY = floatPreferencesKey("bottom_nav_opacity")
        private val KEY_BOTTOM_NAV_OPACITY_MIGRATED_V1 = booleanPreferencesKey("bottom_nav_opacity_migrated_v1")
        private val KEY_CONTEXT_LOG_HOME_TAB = stringPreferencesKey("context_log_home_tab")
        private val KEY_NATIVE_PORTRAITS_BACKFILLED_V1 = booleanPreferencesKey("native_portraits_backfilled_v1")
    }
}
