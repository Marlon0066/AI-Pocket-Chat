package com.situ.aichat.ui.pet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.navigation.LocalPredictiveBackMotion
import com.situ.aichat.ui.navigation.RegisterPredictiveBackLightStatusBars
import com.situ.aichat.ui.navigation.findWindowActivity

/**
 * 全屏 3D 宠物舞台系统状态栏/导航栏明暗图标自适应 + 预测返回登记 + 离页复原（对照 `ChatSystemBarsEffect`）。
 * [stageIsDark] = true（深色主题或深夜时段影棚）切浅色系统栏图标；亮舞台切深色图标；离开页时按预测返回手势状态安全还原。
 */
@Composable
internal fun PetHabitatSystemBarsEffect(stageIsDark: Boolean) {
    val view = LocalView.current
    val appIsDark = AppTheme.colors.isDark
    val motion = LocalPredictiveBackMotion.current
    val lightIcons = !stageIsDark

    RegisterPredictiveBackLightStatusBars(lightStatusBars = lightIcons)

    DisposableEffect(view, stageIsDark, appIsDark) {
        val window = view.context.findWindowActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevNavContrast = window?.isNavigationBarContrastEnforced
        if (window != null && controller != null) {
            if (motion?.hasActiveGestureSession != true) {
                controller.isAppearanceLightStatusBars = lightIcons
            }
            controller.isAppearanceLightNavigationBars = lightIcons
            window.isNavigationBarContrastEnforced = false
        }
        onDispose {
            if (window != null && controller != null) {
                if (motion?.hasActiveGestureSession != true) {
                    controller.isAppearanceLightStatusBars =
                        motion?.currentEntryLightStatusBars(!appIsDark) ?: !appIsDark
                }
                controller.isAppearanceLightNavigationBars = !appIsDark
                if (prevNavContrast != null) {
                    window.isNavigationBarContrastEnforced = prevNavContrast
                }
            }
        }
    }
}
