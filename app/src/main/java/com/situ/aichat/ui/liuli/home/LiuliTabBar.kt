package com.situ.aichat.ui.liuli.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppBottomNavItem
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.glass.LiuliGlassRole
import com.situ.aichat.ui.liuli.glass.liuliGlass
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay

/** 同心选中指示器 testTag（几何断言与选脸判别用·无语义）。 */
internal const val LIULI_TAB_PILL_TAG = "liuli_tab_pill"

private const val TAP_LENS_PULSE_PEAK = 0.72f
private const val RESTING_PLATTER_FADE = 0.82f
private const val DRAG_HOVER_SCALE = 1.08f
private const val TAB_PRESS_SCALE = 0.96f
private const val ICON_POP_SCALE = 1.13f
private const val DRAG_COMMIT_FALLBACK_MS = 400L

/**
 * 琉璃同心轻浮底栏（双脸底栏同心琉璃与液态透镜重构 §4.2）：
 * - 外胶囊 60dp 高、左右 20dp 对齐卡片边缘，挂轻浮柔影 `liuliGlass(..., softFloatingShadow = true)`；
 * - 内轨四边等距 4dp（高 52dp ≥ 48dp 触达），嵌同心 26dp 圆角指示器；
 * - 静动分离：静止态纯绘制同心柔光浮面（零第二层玻璃嵌套），仅按住横滑或点击切页瞬间唤醒液态透镜；
 * - 单手按住横滑切换 Tab：跨槽微震、边缘橡皮筋阻力、松手单次提交导航，原滚动缩丸已退役。
 */
@Composable
fun LiuliTabBar(items: List<AppBottomNavItem>, modifier: Modifier = Modifier) {
    val dark = LocalIsDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val haptics = LocalAppHaptics.current
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val latestItems by rememberUpdatedState(items)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)

    var isDragging by remember { mutableStateOf(false) }
    var needsPillSyncFromDrag by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var dragHoverIndex by remember { mutableIntStateOf(selectedIndex) }
    var dragVelocity by remember { mutableFloatStateOf(0f) }
    var pendingDragCommitIndex by remember { mutableIntStateOf(-1) }
    val effectiveSelectedIndex = if (pendingDragCommitIndex in items.indices) pendingDragCommitIndex else selectedIndex

    // 兜底：若调用方拒绝导航（或静态状态未改），超时后释放 pending，避免指示器停在未落地的槽。
    LaunchedEffect(pendingDragCommitIndex) {
        if (pendingDragCommitIndex >= 0) {
            delay(DRAG_COMMIT_FALLBACK_MS)
            if (latestSelectedIndex != pendingDragCommitIndex) pendingDragCommitIndex = -1
        }
    }

    val pillPosition = remember { Animatable(selectedIndex.toFloat()) }
    var firstSettle by remember { mutableStateOf(true) }
    LaunchedEffect(isDragging, effectiveSelectedIndex, reduceMotion) {
        if (isDragging) return@LaunchedEffect
        if (firstSettle) {
            firstSettle = false; needsPillSyncFromDrag = false
            pillPosition.snapTo(effectiveSelectedIndex.toFloat())
            return@LaunchedEffect
        }
        if (needsPillSyncFromDrag) {
            pillPosition.snapTo(dragFraction); needsPillSyncFromDrag = false
        }
        if (reduceMotion) pillPosition.snapTo(effectiveSelectedIndex.toFloat())
        else pillPosition.animateTo(effectiveSelectedIndex.toFloat(), AppMotion.calmSpring())
    }

    val tapLensPulse = remember { Animatable(0f) }
    var firstPulse by remember { mutableStateOf(true) }
    LaunchedEffect(selectedIndex) {
        if (firstPulse) { firstPulse = false; return@LaunchedEffect }
        if (pendingDragCommitIndex == selectedIndex) {
            pendingDragCommitIndex = -1; tapLensPulse.snapTo(0f); return@LaunchedEffect
        }
        pendingDragCommitIndex = -1
        if (!isDragging && !reduceMotion) {
            tapLensPulse.snapTo(TAP_LENS_PULSE_PEAK)
            tapLensPulse.animateTo(0f, AppMotion.calmSpring())
        } else {
            tapLensPulse.snapTo(0f)
        }
    }

    val dragLensAnim by animateFloatAsState(
        targetValue = if (isDragging && !reduceMotion) 1f else 0f,
        animationSpec = AppMotion.effectFastSpring(),
        label = "liuliTabDragLens",
    )
    val lensProgress = if (reduceMotion) 0f else maxOf(dragLensAnim, tapLensPulse.value)
    // 松手到 LaunchedEffect 完成 snapTo(dragFraction) 的空窗帧继续锁定 dragFraction，彻底消除 1 帧回跳旧槽闪烁。
    val activeFraction = if (isDragging || needsPillSyncFromDrag) dragFraction else pillPosition.value
    val visualActiveIndex = if (isDragging) dragHoverIndex else effectiveSelectedIndex

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = LiuliHomeGeometry.tabBarSide, end = LiuliHomeGeometry.tabBarSide, bottom = LiuliHomeGeometry.tabBarBottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(LiuliHomeGeometry.tabBar)) {
            // 外壳 60dp 同心玻璃底与内轨分离为兄弟层：静止态严格 4dp 同心居中，唤醒态水滴透镜微胀与软影不被外壳 clip 切平。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .liuliGlass(LiuliShapes.pill, dark = dark, role = LiuliGlassRole.Bar, softFloatingShadow = true),
            )
            BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(LiuliHomeGeometry.tabBarInset)) {
                val railWidth = maxWidth
                val railWidthPx = constraints.maxWidth.toFloat()
                // 静止无缩放的同心内轨挂横滑手势（严守 PITFALLS §1d，不置于 graphicsLayer 缩放内）。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liuliTabBarDragGesture(
                            railWidthPx = railWidthPx,
                            tabCount = items.size,
                            haptics = haptics,
                            onDragStart = { frac, slot ->
                                isDragging = true; needsPillSyncFromDrag = true; pendingDragCommitIndex = -1
                                dragFraction = frac; dragHoverIndex = slot; dragVelocity = 0f
                            },
                            onDragMove = { frac, slot, vel ->
                                dragFraction = frac; dragHoverIndex = slot; dragVelocity = vel
                            },
                            onDragCommit = { finalSlot ->
                                isDragging = false; dragVelocity = 0f
                                val current = latestSelectedIndex
                                val list = latestItems
                                if (finalSlot != current && finalSlot in list.indices) {
                                    pendingDragCommitIndex = finalSlot
                                    list[finalSlot].onClick()
                                } else {
                                    pendingDragCommitIndex = -1
                                }
                            },
                            onDragCancel = { isDragging = false; dragVelocity = 0f; pendingDragCommitIndex = -1 },
                        ),
                ) {
                    if (items.isNotEmpty()) {
                        val slotWidth = railWidth / items.size
                        val (sx, sy) = tabPillScaleForMotion(lensProgress, dragVelocity, reduceMotion)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(x = (slotWidth * activeFraction).roundToPx(), y = 0) }
                                .width(slotWidth)
                                .fillMaxHeight()
                                .graphicsLayer { scaleX = sx; scaleY = sy }
                                .testTag(LIULI_TAB_PILL_TAG),
                        ) {
                            Box(Modifier.matchParentSize().liuliTabRestingPlatter(dark, alpha = 1f - lensProgress * RESTING_PLATTER_FADE))
                            if (lensProgress > 0.01f) {
                                LiuliTabAwakenedLens(dark = dark, lensProgress = lensProgress)
                            }
                        }
                    }
                    Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                        items.forEachIndexed { index, item ->
                            LiuliTabSlot(
                                item = item,
                                dark = dark,
                                visualActive = index == visualActiveIndex,
                                dragHovered = isDragging && index == visualActiveIndex,
                                isDragging = isDragging,
                                reduceMotion = reduceMotion,
                                onClick = { pendingDragCommitIndex = -1; haptics.selection(); item.onClick() },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiuliTabSlot(
    item: AppBottomNavItem,
    dark: Boolean,
    visualActive: Boolean,
    dragHovered: Boolean,
    isDragging: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val labelColor by animateColorAsState(
        targetValue = if (visualActive) AppTheme.colors.accent.text else LiuliTheme.onGlass.secondary,
        animationSpec = if (reduceMotion) snap() else AppMotion.effectMediumSpring(),
        label = "liuliTabColor",
    )
    val slotScale by animateFloatAsState(
        targetValue = when {
            reduceMotion -> 1f
            dragHovered -> DRAG_HOVER_SCALE
            !isDragging && pressed -> TAB_PRESS_SCALE
            else -> 1f
        },
        animationSpec = AppMotion.calmSpring(),
        label = "liuliTabSlotScale",
    )
    val iconScale = remember { Animatable(1f) }
    var firstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(item.selected) {
        if (firstComposition) { firstComposition = false; return@LaunchedEffect }
        if (item.selected && !isDragging && !reduceMotion) {
            iconScale.snapTo(ICON_POP_SCALE)
            iconScale.animateTo(1f, AppMotion.livelySpring())
        } else {
            iconScale.snapTo(1f)
        }
    }
    Column(
        modifier = modifier
            .selectable(item.selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .graphicsLayer { scaleX = slotScale; scaleY = slotScale },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value }, contentAlignment = Alignment.Center) {
            if (visualActive) {
                LiuliTabGradientIcon(item.selectedIcon, dark, LiuliHomeGeometry.tabIcon)
            } else {
                Icon(item.icon, contentDescription = null, tint = LiuliTheme.onGlass.secondary, modifier = Modifier.size(LiuliHomeGeometry.tabIcon))
            }
            LiuliTabBadge(
                count = item.badgeCount,
                dark = dark,
                modifier = Modifier.align(Alignment.TopEnd).offset(LiuliHomeGeometry.badgeOffsetX, LiuliHomeGeometry.badgeOffsetY),
            )
        }
        Spacer(Modifier.height(LiuliHomeGeometry.tabLabelGap))
        Text(
            text = item.label,
            style = if (visualActive) AppTypography.navLabelSelected else AppTypography.navLabel,
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
