package com.situ.aichat.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.situ.aichat.ui.chat.ChatWallpaper
import com.situ.aichat.ui.designsystem.AppTheme

/**
 * 预测返回状态栏深浅图标登记与共用系统栏效应（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §0.2-4 / §2.1 / §3.2-4）：
 * - 默认所有路由静止态 `lightStatusBars = !AppTheme.colors.isDark`；
 * - 自定义顶栏明暗的页面经 [RegisterPredictiveBackLightStatusBars] 实时登记，手势揭开跨越 35% 阈值时平滑可逆切换；
 * - 页面 `onDispose` 时若正处于活跃手势会话则不抢写系统栏，避免松手瞬间二次闪跳。
 */
@Composable
internal fun RegisterPredictiveBackLightStatusBars(lightStatusBars: Boolean) {
    val motion = LocalPredictiveBackMotion.current
    val entryId = LocalNavEntryId.current
    if (motion != null && entryId != null) {
        SideEffect { motion.registerLightStatusBars(entryId, lightStatusBars) }
    }
}

/** 暖陶与琉璃聊天屏共用的系统栏效应（壁纸自适应 + 线下见面恒暗舞台强制浅图标 + 导航栏去对比遮罩）。 */
@Composable
internal fun ChatSystemBarsEffect(chatWallpaper: ChatWallpaper?, offlineChrome: Boolean) {
    val barView = LocalView.current
    val appIsDark = AppTheme.colors.isDark
    val motion = LocalPredictiveBackMotion.current
    val engage = chatWallpaper != null || offlineChrome
    val topDark = if (offlineChrome) true else (chatWallpaper?.topDark == true)
    val bottomDark = if (offlineChrome) true else (chatWallpaper?.bottomDark == true)
    RegisterPredictiveBackLightStatusBars(if (engage) !topDark else !appIsDark)

    DisposableEffect(chatWallpaper?.topDark, chatWallpaper?.bottomDark, appIsDark, offlineChrome) {
        if (!engage) return@DisposableEffect onDispose {}
        val window = barView.context.findWindowActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, barView) }
        val prevNavContrast = window?.isNavigationBarContrastEnforced
        if (window != null && controller != null) {
            if (motion?.hasActiveTransition != true) {
                controller.isAppearanceLightStatusBars = !topDark
            }
            controller.isAppearanceLightNavigationBars = !bottomDark
            window.isNavigationBarContrastEnforced = false
        }
        onDispose {
            if (window != null && controller != null) {
                if (motion?.hasActiveTransition != true) {
                    controller.isAppearanceLightStatusBars = motion?.currentEntryLightStatusBars(!appIsDark) ?: !appIsDark
                }
                controller.isAppearanceLightNavigationBars = !appIsDark
                if (prevNavContrast != null) window.isNavigationBarContrastEnforced = prevNavContrast
            }
        }
    }
}

/** 恒暗全屏剧场（3D 世界 / 记忆星空）共用的系统栏浅色图标效应。 */
@Composable
internal fun DarkImmersiveSystemBarsEffect() {
    val view = LocalView.current
    val appIsDark = AppTheme.colors.isDark
    val motion = LocalPredictiveBackMotion.current
    RegisterPredictiveBackLightStatusBars(lightStatusBars = false)

    DisposableEffect(view, appIsDark) {
        val window = view.context.findWindowActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        if (motion?.hasActiveTransition != true) {
            controller?.isAppearanceLightStatusBars = false
        }
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (controller != null) {
                if (motion?.hasActiveTransition != true) {
                    val fallback = prevStatus ?: !appIsDark
                    controller.isAppearanceLightStatusBars = motion?.currentEntryLightStatusBars(fallback) ?: fallback
                }
                if (prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
            }
        }
    }
}
