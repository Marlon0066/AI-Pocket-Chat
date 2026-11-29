package com.situ.aichat.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import com.situ.aichat.ui.designsystem.AppBottomNavItem
import com.situ.aichat.ui.liuli.home.SkinnedBottomNav

internal const val SYNCED_HOME_BAR_TAG = "synced_home_bottom_bar"

internal data class HomeBarFrame(
    val visible: Boolean,
    val activeTabRoute: String?,
    val translationXFraction: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val clipRightFraction: Float = 1f,
    val clipBottomFraction: Float = 1f,
)

internal fun homeBarFrameForUncovered(
    family: NavTransitionFamily,
    uncoveredProgress: Float,
    activeTabRoute: String?,
    visible: Boolean = true,
): HomeBarFrame {
    if (!visible) return HomeBarFrame(visible = false, activeTabRoute = activeTabRoute)
    val u = uncoveredProgress.coerceIn(0f, 1f)
    return when (family) {
        NavTransitionFamily.LateralParallax -> HomeBarFrame(true, activeTabRoute, translationXFraction = -BackCardSpec.PARALLAX_FACTOR * (1f - u), clipRightFraction = u)
        NavTransitionFamily.VerticalSheet -> HomeBarFrame(true, activeTabRoute, scale = lerp(BackCardSpec.SHEET_BACK_SCALE, 1f, u), clipBottomFraction = u)
        NavTransitionFamily.TheaterVeil -> HomeBarFrame(
            visible = true,
            activeTabRoute = activeTabRoute,
            scale = lerp(BackCardSpec.THEATER_BACK_SCALE, 1f, u),
            alpha = ((u - BackCardSpec.STATUS_BAR_SWITCH_PROGRESS) / (1f - BackCardSpec.STATUS_BAR_SWITCH_PROGRESS)).coerceIn(0f, 1f),
        )
        NavTransitionFamily.TabCrossfade -> HomeBarFrame(true, activeTabRoute)
    }
}

internal data class HomeTabSpec(
    val route: String,
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int = 0,
    val selectedIcon: ImageVector = icon,
)

/**
 * 与首页同进同退的悬浮底栏包装（图纸 §0.2-2 / §3.2-3 / §4.4）：
 * 继续住在 LiuliHomeHost.bottomBar（overlay 槽）保住琉璃真毛玻璃取景；Tab ↔ Detail 全程与首页同源平移/缩放，
 * 并由外层满屏容器按详情页前缘动态 clipRect 裁切遮挡（上下留足空间使胶囊软影零裁切·PITFALLS §1d）。
 */
@Composable
internal fun SyncedHomeBottomBar(
    motion: PredictiveBackMotion,
    currentRoute: String?,
    topRoutes: Set<String>,
    tabs: List<HomeTabSpec>,
    opacity: Float,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible by remember(motion, currentRoute, topRoutes) {
        derivedStateOf { motion.homeBarFrame(currentRoute, topRoutes).visible }
    }
    if (!visible) return

    val activeTabRoute by remember(motion, currentRoute, topRoutes) {
        derivedStateOf { motion.homeBarFrame(currentRoute, topRoutes).activeTabRoute }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithContent {
                val f = motion.homeBarFrame(currentRoute, topRoutes)
                if (!f.visible || f.alpha <= 0f) return@drawWithContent
                val right = (f.clipRightFraction * size.width).coerceIn(0f, size.width)
                val bottom = (f.clipBottomFraction * size.height).coerceIn(0f, size.height)
                if (right <= 0f || bottom <= 0f) return@drawWithContent
                if (f.clipRightFraction < 1f || f.clipBottomFraction < 1f) {
                    clipRect(left = 0f, top = 0f, right = right, bottom = bottom) { this@drawWithContent.drawContent() }
                } else {
                    drawContent()
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = motion.homeBarFrame(currentRoute, topRoutes)
                    translationX = f.translationXFraction * size.width
                    scaleX = f.scale; scaleY = f.scale; alpha = f.alpha
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.fillMaxWidth().testTag(SYNCED_HOME_BAR_TAG)) {
                SkinnedBottomNav(
                    items = tabs.map { tab ->
                        AppBottomNavItem(tab.icon, tab.label, tab.route == activeTabRoute, { onSelectTab(tab.route) }, tab.badgeCount, tab.selectedIcon)
                    },
                    opacity = opacity,
                )
            }
        }
    }
}
