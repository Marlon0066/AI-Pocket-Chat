package com.situ.aichat.ui.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.situ.aichat.ui.components.AppMotion

/* 全局三层空间转场的页面卡片包装（图纸 §3.2 / §4.4）：兼容手势返回与非手势转场，静止期像素零变化。 */

internal val LocalNavEntryId = staticCompositionLocalOf<String?> { null }

internal val BackCardHoldEnter: EnterTransition =
    fadeIn(tween(BackCardSpec.HOLD_MS, easing = LinearEasing), initialAlpha = 1f)
private val BackCardHoldExit: ExitTransition =
    fadeOut(tween(BackCardSpec.HOLD_MS, easing = LinearEasing), targetAlpha = BackCardSpec.HOLD_EXIT_ALPHA)

internal fun AnimatedContentTransitionScope<NavBackStackEntry>.backCardHoldExit(motion: PredictiveBackMotion, swipeEdge: Int): ExitTransition {
    motion.onPredictiveSeek(closing = initialState, entering = targetState, swipeEdge = swipeEdge)
    return BackCardHoldExit
}

internal fun NavGraphBuilder.backCardComposable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(route = route, arguments = arguments) { entry ->
        PredictiveBackCard(entryId = entry.id, visibilityScope = this) { content(entry) }
    }
}

@Immutable
private data class PixelCornerShape(val tl: Float, val tr: Float, val br: Float, val bl: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(tl), CornerRadius(tr), CornerRadius(br), CornerRadius(bl)))
}

private data class CardRenderSlice(val family: NavTransitionFamily, val role: BackCardRole, val fromGesture: Boolean, val frame: TransitionFrame)

private fun PredictiveBackMotion.resolveSlice(entryId: String, w: Float, h: Float, peelPx: Float, sheetPx: Float, tone: BackStageTone): CardRenderSlice? {
    session?.let { s ->
        val role = s.roleOf(entryId) ?: return null
        return CardRenderSlice(s.family, role, true, familyFrame(s.family, s.effectiveProgress(), w, h, peelPx, sheetPx, tone, s.rightEdge))
    }
    val r = regularSession ?: return null
    val role = if (entryId == r.upperId) BackCardRole.Closing else if (entryId == r.lowerId) BackCardRole.Entering else return null
    return CardRenderSlice(r.family, role, false, familyFrame(r.family, r.uncoveredProgress, w, h, peelPx, sheetPx, tone))
}

@Composable
private fun PredictiveBackCard(entryId: String, visibilityScope: AnimatedVisibilityScope, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNavEntryId provides entryId) {
        val motion = LocalPredictiveBackMotion.current ?: run { content(); return@CompositionLocalProvider }
        DisposableEffect(motion, entryId) { onDispose { motion.forget(entryId) } }
        motion.regularSession?.takeIf { it.upperId == entryId }?.let { regular ->
            val transition = visibilityScope.transition
            val animProgress = transition.animateFloat(
                transitionSpec = { tween(regular.durationMs, easing = AppMotion.EaseOutQuint) },
                label = "navUncovered",
            ) { state -> if (state == EnterExitState.Visible) 0f else 1f }
            SideEffect { regular.progressState = animProgress }
            val expectedEnd = if (regular.isPop) EnterExitState.PostExit else EnterExitState.Visible
            val settled = !transition.isRunning && transition.currentState == expectedEnd && transition.targetState == expectedEnd
            LaunchedEffect(regular, settled) { if (settled) motion.clearRegularTransition(regular) }
        }
        val stage = rememberBackCardStageStyle()
        val density = LocalDensity.current
        val peelPx = with(density) { BackCardSpec.PEEL_CORNER_DP.dp.toPx() }
        val sheetPx = with(density) { BackCardSpec.SHEET_CORNER_DP.dp.toPx() }
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val shadowPaints by lazy { BackCardShadowPaints(this) }
                onDrawWithContent {
                    val slice = motion.resolveSlice(entryId, size.width, size.height, peelPx, sheetPx, stage.tone)
                    if (slice != null && slice.role == BackCardRole.Entering && slice.frame.drawStageUnderEntering) drawBackCardStage(stage)
                    if (slice != null && slice.role == BackCardRole.Closing) drawForegroundEdgeShadow(stage, slice.family, slice.frame.closing, shadowPaints, slice.fromGesture)
                    drawContent()
                    if (slice != null && slice.role == BackCardRole.Entering) drawBackStageVeil(stage, slice.frame.veilAlpha, slice.frame.useScrimForVeil)
                }
            },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { if (!motion.isHidden(entryId)) placeable.place(0, 0) }
                    }
                    .graphicsLayer {
                        val slice = motion.resolveSlice(entryId, size.width, size.height, peelPx, sheetPx, stage.tone)
                        val t = if (slice != null) (if (slice.role == BackCardRole.Closing) slice.frame.closing else slice.frame.entering) else null
                        if (slice != null && t != null && (slice.fromGesture || (slice.role == BackCardRole.Entering && slice.family != NavTransitionFamily.LateralParallax))) {
                            scaleX = t.scale; scaleY = t.scale; translationX = t.translationX; translationY = t.translationY; alpha = t.alpha
                        } else { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f; alpha = 1f }
                        if (slice != null && slice.role == BackCardRole.Closing && t != null && t.hasClip) {
                            shape = PixelCornerShape(t.topLeftCornerPx, t.topRightCornerPx, t.bottomRightCornerPx, t.bottomLeftCornerPx); clip = true
                        } else { shape = RectangleShape; clip = false }
                    }
                    .drawBehind {
                        val slice = motion.resolveSlice(entryId, size.width, size.height, peelPx, sheetPx, stage.tone)
                        if (slice != null && slice.family != NavTransitionFamily.TheaterVeil && (slice.fromGesture || slice.role == BackCardRole.Closing)) drawRect(stage.base)
                    }
                    .drawWithCache {
                        val rimPath = Path()
                        onDrawWithContent {
                            drawContent()
                            val slice = motion.resolveSlice(entryId, size.width, size.height, peelPx, sheetPx, stage.tone)
                            if (slice != null && slice.role == BackCardRole.Closing) drawForegroundEdgeRim(stage, slice.family, slice.frame.closing, rimPath)
                        }
                    },
            ) { content() }
        }
    }
}
