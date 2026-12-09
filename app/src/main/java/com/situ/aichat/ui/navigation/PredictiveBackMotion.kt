package com.situ.aichat.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * 全局三层空间转场与预测返回状态机（图纸 §3.2）：统一跟踪手势会话 [BackCardSession]、非手势转场
 * [RegularTransitionSession]、底栏同步帧 [HomeBarFrame] 与状态栏 35% 阈值翻转注册表。绝不调用 navigate / popBackStack。
 */

private const val TAG = "BackCard"

@Stable
internal class BackCardSession(
    val closingId: String,
    val enteringId: String,
    val closingRoute: String?,
    val enteringRoute: String?,
    val family: NavTransitionFamily,
    val rightEdge: Boolean,
) {
    var phase by mutableStateOf(BackCardPhase.Gesture)
    var progress by mutableFloatStateOf(0f)
    val clock = Animatable(0f)

    fun update(event: NavigationEvent) { progress = event.progress.coerceIn(0f, 1f) }
    fun effectiveProgress(): Float = effectiveBackProgress(phase, progress, clock.value)
    fun roleOf(entryId: String): BackCardRole? = when (entryId) {
        closingId -> BackCardRole.Closing
        enteringId -> BackCardRole.Entering
        else -> null
    }
}

@Stable
internal class RegularTransitionSession(
    val upperId: String,
    val lowerId: String,
    val upperRoute: String?,
    val lowerRoute: String?,
    val family: NavTransitionFamily,
    val isPop: Boolean,
    val durationMs: Int,
    private val initialUncovered: Float,
    private val progressLookup: () -> Float?,
) {
    val uncoveredProgress: Float get() = (progressLookup() ?: initialUncovered).coerceIn(0f, 1f)
}

@Stable
internal class PredictiveBackMotion(
    private val navController: NavController,
    private val dispatcher: NavigationEventDispatcher,
    private val scope: CoroutineScope,
    val reduceMotion: Boolean,
    private val topRoutes: Set<String> = emptySet(),
) {
    var session: BackCardSession? by mutableStateOf(null); private set
    var regularSession: RegularTransitionSession? by mutableStateOf(null); private set
    private var settledEntryId: String? by mutableStateOf(navController.currentBackStackEntry?.id)
    private var settledRoute: String? by mutableStateOf(navController.currentBackStackEntry?.destination?.route)
    private val poppedIds = mutableStateMapOf<String, Unit>()
    private val lightStatusMap = mutableStateMapOf<String, Boolean>()
    private val cardProgressMap = mutableStateMapOf<String, State<Float>>()
    var defaultLightStatusBars: Boolean = true
    var applyWindowLightStatusBars: ((Boolean) -> Unit)? = null
    val hasActiveGestureSession: Boolean get() = session != null
    val hasActiveTransition: Boolean get() = session != null || regularSession != null

    fun registerCardProgress(entryId: String, state: State<Float>) {
        cardProgressMap[entryId] = state
    }

    fun cardProgressOf(entryId: String): State<Float>? = cardProgressMap[entryId]

    fun syncSettledEntries(visibleEntries: List<NavBackStackEntry>) {
        if (session != null || regularSession != null) return
        val composeEntries = visibleEntries.filter { it.destination.navigatorName == "composable" }
        if (composeEntries.size == 1) {
            settledEntryId = composeEntries[0].id; settledRoute = composeEntries[0].destination.route
        } else if (settledEntryId == null) markSettledToCurrent()
    }

    private fun markSettledToCurrent() {
        val cur = navController.currentBackStackEntry
        settledEntryId = cur?.id; settledRoute = cur?.destination?.route
    }

    fun onPredictiveSeek(closing: NavBackStackEntry, entering: NavBackStackEntry, swipeEdge: Int) {
        if (reduceMotion) return
        val current = session
        if (current != null && current.phase == BackCardPhase.Gesture && current.closingId == closing.id) return
        regularSession = null
        val closingRoute = closing.destination.route
        val enteringRoute = entering.destination.route
        val family = resolveTransitionFamily(closingRoute, enteringRoute, isPop = true, isGesture = true, topRoutes = topRoutes)
        val event = (dispatcher.transitionState.value as? NavigationEventTransitionState.InProgress)?.latestEvent
        val created = BackCardSession(closing.id, entering.id, closingRoute, enteringRoute, family, swipeEdge == NavigationEvent.EDGE_RIGHT)
            .also { s -> event?.let(s::update) }
        session = created
        syncGestureStatusBar(created)
        Log.d(TAG, "gesture $closingRoute -> $enteringRoute family=$family edge=${if (created.rightEdge) "R" else "L"}")
    }

    fun onRegularTransition(upper: NavBackStackEntry, lower: NavBackStackEntry, family: NavTransitionFamily, isPop: Boolean, durationMs: Int) {
        if (reduceMotion || family == NavTransitionFamily.TabCrossfade) return
        if (session != null || upper.id == lower.id || poppedIds.containsKey(upper.id)) return
        val cur = regularSession
        if (cur != null && cur.upperId == upper.id && cur.lowerId == lower.id && cur.isPop == isPop) return
        val created = RegularTransitionSession(
            upperId = upper.id, lowerId = lower.id, upperRoute = upper.destination.route,
            lowerRoute = lower.destination.route, family = family, isPop = isPop,
            durationMs = durationMs, initialUncovered = if (isPop) 0f else 1f,
            progressLookup = { cardProgressMap[upper.id]?.value },
        )
        regularSession = created
        syncRegularStatusBar(created)
    }

    fun clearRegularTransition(target: RegularTransitionSession) {
        if (regularSession === target) {
            regularSession = null
            markSettledToCurrent()
            applyWindowLightStatusBars?.invoke(currentEntryLightStatusBars(defaultLightStatusBars))
        }
    }

    fun onTransitionState(state: NavigationEventTransitionState) {
        val s = session?.takeIf { it.phase == BackCardPhase.Gesture } ?: return
        when (state) {
            is NavigationEventTransitionState.InProgress ->
                if (state.direction == NavigationEventTransitionState.TRANSITIONING_BACK) {
                    s.update(state.latestEvent)
                    syncGestureStatusBar(s)
                }
            NavigationEventTransitionState.Idle -> finish(s)
        }
    }

    private fun finish(s: BackCardSession) {
        if (navController.currentBackStackEntry?.id != s.closingId) {
            s.phase = BackCardPhase.Committed
            poppedIds[s.closingId] = Unit
            val dur = commitDurationMs(s.progress)
            scope.launch {
                if (dur > 0) s.clock.animateTo(1f, tween(dur, easing = AppMotion.NavCalmSpring)) else s.clock.snapTo(1f)
                applyWindowLightStatusBars?.invoke(lightStatusFor(s.enteringId, defaultLightStatusBars))
                if (session === s) { session = null; markSettledToCurrent() }
            }
        } else {
            s.phase = BackCardPhase.Cancelled
            val dur = (s.progress * BackCardSpec.HOLD_MS).toInt()
            scope.launch {
                if (dur > 0) s.clock.animateTo(1f, tween(dur, easing = AppMotion.NavCalmSpring)) else s.clock.snapTo(1f)
                applyWindowLightStatusBars?.invoke(lightStatusFor(s.closingId, defaultLightStatusBars))
                if (session === s) session = null
            }
        }
    }

    fun registerLightStatusBars(entryId: String, light: Boolean) {
        lightStatusMap[entryId] = light
        session?.let(::syncGestureStatusBar) ?: regularSession?.let(::syncRegularStatusBar)
    }

    fun lightStatusFor(entryId: String, defaultLight: Boolean): Boolean = lightStatusMap[entryId] ?: defaultLight

    fun currentEntryLightStatusBars(defaultLight: Boolean): Boolean =
        navController.currentBackStackEntry?.id?.let { lightStatusFor(it, defaultLight) } ?: defaultLight

    fun syncGestureStatusBar(s: BackCardSession) {
        val target = resolveStatusBarLight(
            progress = s.effectiveProgress(),
            closingLight = lightStatusFor(s.closingId, defaultLightStatusBars),
            enteringLight = lightStatusFor(s.enteringId, defaultLightStatusBars),
        )
        applyWindowLightStatusBars?.invoke(target)
    }

    fun syncRegularStatusBar(r: RegularTransitionSession) {
        val progress = if (r.isPop) r.uncoveredProgress else 1f - r.uncoveredProgress
        val closingId = if (r.isPop) r.upperId else r.lowerId
        val enteringId = if (r.isPop) r.lowerId else r.upperId
        val target = resolveStatusBarLight(
            progress = progress,
            closingLight = lightStatusFor(closingId, defaultLightStatusBars),
            enteringLight = lightStatusFor(enteringId, defaultLightStatusBars),
        )
        applyWindowLightStatusBars?.invoke(target)
    }

    fun forget(entryId: String) {
        poppedIds.remove(entryId); lightStatusMap.remove(entryId); cardProgressMap.remove(entryId)
        if (regularSession?.upperId == entryId) {
            regularSession = null
            markSettledToCurrent()
            applyWindowLightStatusBars?.invoke(currentEntryLightStatusBars(defaultLightStatusBars))
        }
    }

    fun isHidden(entryId: String): Boolean {
        if (!poppedIds.containsKey(entryId)) return false
        val s = session ?: return true
        if (s.closingId != entryId || s.phase != BackCardPhase.Committed) return true
        val p = s.effectiveProgress()
        return p >= 1f || (s.family == NavTransitionFamily.TheaterVeil && (1f - BackCardSpec.THEATER_FADE_RATE * p) <= 0f)
    }

    fun homeBarFrame(currentRoute: String?, routes: Set<String> = topRoutes): HomeBarFrame {
        val s = session
        if (s != null) {
            val closingInTop = s.closingRoute != null && s.closingRoute in routes
            val enteringInTop = s.enteringRoute != null && s.enteringRoute in routes
            return when {
                closingInTop && enteringInTop -> HomeBarFrame(true, if (s.phase == BackCardPhase.Committed) s.enteringRoute else s.closingRoute)
                enteringInTop -> homeBarFrameForUncovered(s.family, s.effectiveProgress(), s.enteringRoute)
                else -> HomeBarFrame(visible = false, activeTabRoute = null)
            }
        }
        regularSession?.let { r ->
            val inTop = r.lowerRoute != null && r.lowerRoute in routes && (r.upperRoute == null || r.upperRoute !in routes)
            return if (inTop) homeBarFrameForUncovered(r.family, r.uncoveredProgress, r.lowerRoute, visible = true)
            else HomeBarFrame(visible = false, activeTabRoute = null)
        }
        val curEntry = navController.currentBackStackEntry
        val prevSettledId = settledEntryId
        if (!reduceMotion && curEntry != null && prevSettledId != null && curEntry.id != prevSettledId) {
            val isPop = navController.previousBackStackEntry?.id != prevSettledId
            val from = settledRoute; val to = curEntry.destination.route
            val family = resolveTransitionFamily(from, to, isPop = isPop, isGesture = false, topRoutes = routes)
            if (family != NavTransitionFamily.TabCrossfade) {
                val lower = if (isPop) to else from; val upper = if (isPop) from else to
                val inTop = lower != null && lower in routes && (upper == null || upper !in routes)
                return if (inTop) homeBarFrameForUncovered(family, if (isPop) 0f else 1f, lower, visible = true)
                else HomeBarFrame(visible = false, activeTabRoute = null)
            }
        }
        val vis = currentRoute != null && currentRoute in routes
        return HomeBarFrame(visible = vis, activeTabRoute = if (vis) currentRoute else null)
    }

    /** 无进度读取的底栏可见性与激活 Tab 判据（仅依赖离散会话/路由结构，彻底消除 120Hz derivedStateOf 空转）。 */
    fun homeBarStructure(currentRoute: String?, routes: Set<String> = topRoutes): Pair<Boolean, String?> {
        val s = session
        if (s != null) {
            val closingInTop = s.closingRoute != null && s.closingRoute in routes
            val enteringInTop = s.enteringRoute != null && s.enteringRoute in routes
            return when {
                closingInTop && enteringInTop ->
                    true to (if (s.phase == BackCardPhase.Committed) s.enteringRoute else s.closingRoute)
                enteringInTop -> true to s.enteringRoute
                else -> false to null
            }
        }
        regularSession?.let { r ->
            val inTop = r.lowerRoute != null && r.lowerRoute in routes && (r.upperRoute == null || r.upperRoute !in routes)
            return if (inTop) true to r.lowerRoute else false to null
        }
        val curEntry = navController.currentBackStackEntry
        val prevSettledId = settledEntryId
        if (!reduceMotion && curEntry != null && prevSettledId != null && curEntry.id != prevSettledId) {
            val isPop = navController.previousBackStackEntry?.id != prevSettledId
            val from = settledRoute; val to = curEntry.destination.route
            val family = resolveTransitionFamily(from, to, isPop = isPop, isGesture = false, topRoutes = routes)
            if (family != NavTransitionFamily.TabCrossfade) {
                val lower = if (isPop) to else from; val upper = if (isPop) from else to
                val inTop = lower != null && lower in routes && (upper == null || upper !in routes)
                return if (inTop) true to lower else false to null
            }
        }
        val vis = currentRoute != null && currentRoute in routes
        return vis to (if (vis) currentRoute else null)
    }

    @Composable
    fun isHomeBarActive(currentRoute: String?, routes: Set<String> = topRoutes): Boolean {
        val active by remember(this, currentRoute, routes) {
            derivedStateOf { homeBarStructure(currentRoute, routes).first }
        }
        return active
    }

    /**
     * 当前是否处于「非 Tab 互切」的活跃导航转场中（含手势返回、非手势 Push/Pop 及首帧未决过渡帧）。
     * - `TabCrossfade` 恒返回 `false`；
     * - `reduceMotion = true` 且无活跃会话时恒返回 `false`（绝不滞留真值）。
     */
    fun isNonTabTransitionActive(currentRoute: String?, routes: Set<String> = topRoutes): Boolean {
        if (session != null || regularSession != null) return true
        if (reduceMotion) return false
        val curEntry = navController.currentBackStackEntry ?: return false
        val prevSettledId = settledEntryId ?: return false
        if (curEntry.id == prevSettledId) return false
        val isPop = navController.previousBackStackEntry?.id != prevSettledId
        val from = settledRoute
        val to = curEntry.destination.route
        val family = resolveTransitionFamily(from, to, isPop = isPop, isGesture = false, topRoutes = routes)
        return family != NavTransitionFamily.TabCrossfade
    }

    /**
     * 外层主页玻璃宿主（[com.situ.aichat.ui.liuli.home.LiuliHomeHost]）的取景门控：
     * 仅在底栏可见且非 Tab↔Detail 转场期开启（Tab 静止 / Tab 互切 = true；Push Frame 0 即关、Pop 落定才开，单次翻转）。
     */
    @Composable
    fun isHomeGlassCaptureActive(currentRoute: String?, routes: Set<String> = topRoutes): Boolean {
        val active by remember(this, currentRoute, routes) {
            derivedStateOf {
                homeBarStructure(currentRoute, routes).first && !isNonTabTransitionActive(currentRoute, routes)
            }
        }
        return active
    }

    /** 全局导航转场期玻璃降载信号（喂 `ProvideLiuliGlassMotion`）；带 [currentEntryId] 覆盖同路由模板跳页。 */
    @Composable
    fun isGlassMotionActive(
        currentRoute: String?,
        routes: Set<String> = topRoutes,
        currentEntryId: String? = null,
    ): Boolean {
        val active by remember(this, currentRoute, routes, currentEntryId) {
            derivedStateOf { isNonTabTransitionActive(currentRoute, routes) }
        }
        return active
    }
}

@Composable
internal fun rememberPredictiveBackMotion(navController: NavController, topRoutes: Set<String> = emptySet()): PredictiveBackMotion {
    val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current) {
        "PredictiveBackMotion requires a NavigationEventDispatcherOwner"
    }.navigationEventDispatcher
    val view = LocalView.current
    val appIsDark = AppTheme.colors.isDark
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val controller = remember(view) { view.context.findWindowActivity()?.window?.let { WindowCompat.getInsetsController(it, view) } }
    val statusApplier = remember(controller) {
        controller?.let { c -> { light: Boolean -> c.isAppearanceLightStatusBars = light } }
    }
    val motion = remember(navController, dispatcher, scope, reduceMotion, topRoutes) {
        PredictiveBackMotion(navController, dispatcher, scope, reduceMotion, topRoutes)
    }
    SideEffect {
        motion.defaultLightStatusBars = !appIsDark
        motion.applyWindowLightStatusBars = statusApplier
    }
    LaunchedEffect(motion, navController) {
        navController.visibleEntries.collect { motion.syncSettledEntries(it) }
    }
    LaunchedEffect(motion, dispatcher) { dispatcher.transitionState.collect { motion.onTransitionState(it) } }
    LaunchedEffect(motion) {
        snapshotFlow {
            motion.session?.let { s -> s to s.effectiveProgress() }
                ?: motion.regularSession?.let { r -> r to r.uncoveredProgress }
        }.collect { pair ->
            when (val active = pair?.first) {
                is BackCardSession -> motion.syncGestureStatusBar(active)
                is RegularTransitionSession -> motion.syncRegularStatusBar(active)
            }
        }
    }
    return motion
}

internal val LocalPredictiveBackMotion = staticCompositionLocalOf<PredictiveBackMotion?> { null }

internal tailrec fun Context.findWindowActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findWindowActivity()
    else -> null
}
