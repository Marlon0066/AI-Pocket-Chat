package com.situ.aichat.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.navigation.NavBackStackEntry
import com.situ.aichat.ui.components.AppMotion
import kotlin.math.roundToInt

/*
 * NavHost 四个非手势常规转场（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §3.1 / §3.2 / §4.2 / §4.4）：
 * 1. TabCrossfade：主栏互切 160ms 交叉淡入淡出；
 * 2. LateralParallax：主干详情页推入 300ms / 按钮返回 260ms，纯视差（-28%）+ AppMotion.NavCalmSpring，零 fade 消除文字重影；
 * 3. VerticalSheet：10 条便签创作/工具页自下而上托起（300ms）/ 关闭向下收落（260ms），底页 0.965 微缩；
 * 4. TheaterVeil：3 条 3D 世界/剧场页微缩柔和淡入（280ms）/ 退出（260ms），零横滑防撕裂。
 */

internal fun AnimatedContentTransitionScope<NavBackStackEntry>.appEnterTransition(
    topLevelRoutes: Set<String>,
    motion: PredictiveBackMotion? = null,
): EnterTransition {
    if (motion?.reduceMotion == true) return EnterTransition.None
    val from = initialState.destination.route
    val to = targetState.destination.route
    val family = resolveTransitionFamily(from, to, isPop = false, isGesture = false, topRoutes = topLevelRoutes)
    if (family != NavTransitionFamily.TabCrossfade) {
        val dur = if (family == NavTransitionFamily.TheaterVeil) BackCardSpec.THEATER_ENTER_MS else BackCardSpec.PUSH_MS
        motion?.onRegularTransition(upper = targetState, lower = initialState, family = family, isPop = false, durationMs = dur)
    }
    return when (family) {
        NavTransitionFamily.TabCrossfade -> fadeIn(tween(BackCardSpec.TAB_FADE_MS))
        NavTransitionFamily.LateralParallax ->
            slideInHorizontally(tween(BackCardSpec.PUSH_MS, easing = AppMotion.NavCalmSpring)) { it }
        NavTransitionFamily.VerticalSheet ->
            slideInVertically(tween(BackCardSpec.PUSH_MS, easing = AppMotion.NavCalmSpring)) { it }
        NavTransitionFamily.TheaterVeil -> {
            val spec = tween<Float>(BackCardSpec.THEATER_ENTER_MS, easing = AppMotion.NavCalmSpring)
            scaleIn(spec, initialScale = BackCardSpec.THEATER_ENTER_SCALE) + fadeIn(spec)
        }
    }
}

internal fun AnimatedContentTransitionScope<NavBackStackEntry>.appExitTransition(
    topLevelRoutes: Set<String>,
    motion: PredictiveBackMotion? = null,
): ExitTransition {
    if (motion?.reduceMotion == true) return ExitTransition.None
    val family = resolveTransitionFamily(
        fromRoute = initialState.destination.route,
        toRoute = targetState.destination.route,
        isPop = false,
        isGesture = false,
        topRoutes = topLevelRoutes,
    )
    return when (family) {
        NavTransitionFamily.TabCrossfade -> fadeOut(tween(BackCardSpec.TAB_FADE_MS))
        NavTransitionFamily.LateralParallax ->
            slideOutHorizontally(tween(BackCardSpec.PUSH_MS, easing = AppMotion.NavCalmSpring)) {
                -(it * BackCardSpec.PARALLAX_FACTOR).roundToInt()
            }
        NavTransitionFamily.VerticalSheet ->
            fadeOut(tween(BackCardSpec.PUSH_MS, easing = LinearEasing), targetAlpha = BackCardSpec.HOLD_EXIT_ALPHA)
        NavTransitionFamily.TheaterVeil ->
            fadeOut(tween(BackCardSpec.THEATER_ENTER_MS, easing = LinearEasing), targetAlpha = BackCardSpec.HOLD_EXIT_ALPHA)
    }
}

internal fun AnimatedContentTransitionScope<NavBackStackEntry>.appPopEnterTransition(
    topLevelRoutes: Set<String>,
    motion: PredictiveBackMotion? = null,
): EnterTransition {
    if (motion?.reduceMotion == true) return EnterTransition.None
    val family = resolveTransitionFamily(
        fromRoute = initialState.destination.route,
        toRoute = targetState.destination.route,
        isPop = true,
        isGesture = false,
        topRoutes = topLevelRoutes,
    )
    return when (family) {
        NavTransitionFamily.TabCrossfade -> fadeIn(tween(BackCardSpec.TAB_FADE_MS))
        NavTransitionFamily.LateralParallax ->
            slideInHorizontally(tween(BackCardSpec.BASE_COMMIT_MS, easing = AppMotion.NavCalmSpring)) {
                -(it * BackCardSpec.PARALLAX_FACTOR).roundToInt()
            }
        NavTransitionFamily.VerticalSheet,
        NavTransitionFamily.TheaterVeil ->
            fadeIn(tween(BackCardSpec.BASE_COMMIT_MS, easing = LinearEasing), initialAlpha = 1f)
    }
}

internal fun AnimatedContentTransitionScope<NavBackStackEntry>.appPopExitTransition(
    topLevelRoutes: Set<String>,
    motion: PredictiveBackMotion? = null,
): ExitTransition {
    if (motion?.reduceMotion == true) return ExitTransition.None
    val from = initialState.destination.route
    val to = targetState.destination.route
    val family = resolveTransitionFamily(from, to, isPop = true, isGesture = false, topRoutes = topLevelRoutes)
    if (family != NavTransitionFamily.TabCrossfade) {
        motion?.onRegularTransition(
            upper = initialState,
            lower = targetState,
            family = family,
            isPop = true,
            durationMs = BackCardSpec.BASE_COMMIT_MS,
        )
    }
    return when (family) {
        NavTransitionFamily.TabCrossfade -> fadeOut(tween(BackCardSpec.TAB_FADE_MS))
        NavTransitionFamily.LateralParallax ->
            slideOutHorizontally(tween(BackCardSpec.BASE_COMMIT_MS, easing = AppMotion.NavCalmSpring)) { it }
        NavTransitionFamily.VerticalSheet ->
            slideOutVertically(tween(BackCardSpec.BASE_COMMIT_MS, easing = AppMotion.NavCalmSpring)) { it }
        NavTransitionFamily.TheaterVeil -> {
            val spec = tween<Float>(BackCardSpec.BASE_COMMIT_MS, easing = AppMotion.NavCalmSpring)
            scaleOut(spec, targetScale = BackCardSpec.THEATER_EXIT_SCALE) + fadeOut(spec)
        }
    }
}
