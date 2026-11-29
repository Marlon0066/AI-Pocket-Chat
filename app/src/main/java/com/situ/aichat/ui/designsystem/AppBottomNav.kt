package com.situ.aichat.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion

/** 底部导航一项。[icon]=未选线稿；[selectedIcon]=选中实心（默认回落 [icon]）；[badgeCount]>0 显自绘角标。 */
data class AppBottomNavItem(
    val icon: ImageVector,
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val badgeCount: Int = 0,
    val selectedIcon: ImageVector = icon,
)

internal const val APP_BOTTOM_NAV_PILL_TAG = "app_bottom_nav_pill"

private val BAR_HEIGHT = 60.dp
private val INNER_PILL_SHAPE = RoundedCornerShape(26.dp)
private val ICON_SIZE = 22.dp
private val LABEL_GAP = 2.dp
private val BADGE_HEIGHT = 16.dp
private val BADGE_SIDE_PADDING = 4.dp
private val BADGE_RING_WIDTH = 1.5.dp
private val BADGE_OFFSET_X = 7.dp
private val BADGE_OFFSET_Y = (-3).dp

/** 悬浮底栏在导航栏 inset 之上占的高度（底距 12 + 胶囊 60 + 上方呼吸 12 = 84dp，与琉璃脸对齐）。 */
val AppBottomNavHeight: Dp = 84.dp

/**
 * Fable-5 暖陶底部导航 = 60dp 同心圆悬浮胶囊栏（双脸底栏同心琉璃与液态透镜重构 §4.4）。
 * 外胶囊（[AppShapes.full]·[AppColors.surface] raised + 0.5dp stroke·保留 [opacity] 调节）内四周均留 4dp，
 * 嵌 52dp 高、26dp 同心圆角陶土内囊（[AppColors.accent] container + 顶沿 1px 釉光）+ 双态图标 + 自绘角标。
 */
@Composable
fun AppBottomNav(items: List<AppBottomNavItem>, modifier: Modifier = Modifier, opacity: Float = 1f) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val animIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (reduceMotion) snap() else AppMotion.calmSpring(),
        label = "navPillSlide",
    )
    val topGlaze = Color.White.copy(alpha = if (colors.isDark) 0.07f else 0.75f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, bottom = AppSpacing.m),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .clip(AppShapes.full)
                .background(colors.surface.raised.copy(alpha = opacity))
                .border(0.5.dp, colors.surface.stroke, AppShapes.full)
                .padding(AppSpacing.xs),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                if (items.isNotEmpty()) {
                    val slotWidth = maxWidth / items.size
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(x = (slotWidth * animIndex).roundToPx(), y = 0) }
                            .width(slotWidth)
                            .fillMaxHeight()
                            .clip(INNER_PILL_SHAPE)
                            .drawBehind {
                                drawRect(colors.accent.container)
                                drawLine(topGlaze, Offset(0f, 0.5f), Offset(size.width, 0.5f), strokeWidth = 1f)
                            }
                            .testTag(APP_BOTTOM_NAV_PILL_TAG),
                    )
                }
                Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    items.forEach { item ->
                        AppBottomNavTab(
                            item = item,
                            reduceMotion = reduceMotion,
                            onClick = { haptics.selection(); item.onClick() },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBottomNavTab(item: AppBottomNavItem, reduceMotion: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val contentColor by animateColorAsState(
        targetValue = if (item.selected) colors.accent.onContainer else colors.text.secondary,
        animationSpec = if (reduceMotion) snap() else AppMotion.effectMediumSpring(),
        label = "navTabColor",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.95f else 1f,
        animationSpec = AppMotion.calmSpring(),
        label = "navTabPress",
    )
    val iconScale = remember { Animatable(1f) }
    var firstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(item.selected) {
        if (firstComposition) { firstComposition = false; return@LaunchedEffect }
        if (item.selected && !reduceMotion) {
            iconScale.snapTo(1.13f)
            iconScale.animateTo(1f, AppMotion.livelySpring())
        } else {
            iconScale.snapTo(1f)
        }
    }
    Column(
        modifier = modifier
            .selectable(item.selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value }, contentAlignment = Alignment.Center) {
            Icon(if (item.selected) item.selectedIcon else item.icon, null, tint = contentColor, modifier = Modifier.size(ICON_SIZE))
            if (item.badgeCount > 0) {
                AppBottomNavBadge(item.badgeCount, Modifier.align(Alignment.TopEnd).offset(BADGE_OFFSET_X, BADGE_OFFSET_Y))
            }
        }
        Spacer(Modifier.height(LABEL_GAP))
        Text(
            text = item.label,
            style = if (item.selected) AppTypography.navLabelSelected else AppTypography.navLabel,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppBottomNavBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val colors = AppTheme.colors
    val label = if (count > 99) "99+" else count.toString()
    Box(
        modifier = modifier
            .background(colors.surface.raised, AppShapes.full)
            .padding(BADGE_RING_WIDTH)
            .defaultMinSize(minWidth = BADGE_HEIGHT, minHeight = BADGE_HEIGHT)
            .height(BADGE_HEIGHT)
            .clip(AppShapes.full)
            .drawBehind {
                drawRect(Brush.linearGradient(listOf(colors.accent.deepStart, colors.accent.deepEnd), Offset.Zero, Offset(size.width, size.height)))
            }
            .padding(horizontal = BADGE_SIDE_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AppTypography.caption.copy(fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.SemiBold),
            color = colors.accent.onDeep,
            maxLines = 1,
            softWrap = false,
        )
    }
}
