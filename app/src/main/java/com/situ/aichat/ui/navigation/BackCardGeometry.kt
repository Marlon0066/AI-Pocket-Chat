package com.situ.aichat.ui.navigation

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 全局三层空间丝滑转场与预测返回几何参数（纯函数·零 Android 依赖·零 Compose 状态·T1 直测）。
 * 图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §3.1 / §4.2 / §4.3 / §4.4；
 * 2026-12-09 卷一升级：非 Tab 转场统一采用解析临界阻尼弹簧曲线 `AppMotion.NavCalmSpring`（时长与几何公式锁定不变）。
 */
internal object BackCardSpec {
    const val PUSH_MS = 300
    const val THEATER_ENTER_MS = 280
    const val BASE_COMMIT_MS = 260
    const val TAB_FADE_MS = 160
    const val HOLD_MS = 325
    const val COMMIT_SAFETY_MS = 16
    /** 出场占位终点透明度：必须 ≠ 1f，否则 Transition 时长坍缩为 0（PITFALLS §1d）。 */
    const val HOLD_EXIT_ALPHA = 0.999f

    const val PARALLAX_FACTOR = 0.28f
    const val PEEL_CORNER_DP = 22f
    const val SHEET_CORNER_DP = 26f
    const val SHEET_DOCK_FRACTION = 0.12f
    const val SHEET_BACK_SCALE = 0.965f
    const val THEATER_ENTER_SCALE = 1.04f
    const val THEATER_EXIT_SCALE = 1.04f
    const val THEATER_BACK_SCALE = 0.97f
    const val THEATER_FADE_RATE = 1.15f
    const val STATUS_BAR_SWITCH_PROGRESS = 0.35f

    const val EDGE_SHADOW_BLUR_DP = 18f
    const val CONTACT_BLUR_DP = 4f
    const val EDGE_SHADOW_OFFSET_DP = 6f
    const val CONTACT_ALPHA_RATIO = 0.35f
    const val RIM_DP = 1f
}

internal enum class NavTransitionFamily { TabCrossfade, LateralParallax, VerticalSheet, TheaterVeil }

internal fun isVerticalSheetRoute(route: String?): Boolean = when {
    route == null -> false
    route == "momentCompose" || route == "diaryCompose" || route.startsWith("diaryCompose/") -> true
    route == "character/new" || route.startsWith("character/edit/") -> true
    route == "userProfile/edit" || route.startsWith("memoryEdit/") -> true
    route == "redeemCode" || route == "apiConfig/scan" || route.startsWith("petAdoption/") -> true
    else -> false
}

internal fun isTheaterRoute(route: String?): Boolean =
    route == "world" || route?.startsWith("voiceCall/") == true || route?.startsWith("starfield/") == true

/** 唯一路由转场归类入口（push / 按钮 pop / 手势返回共用，严禁第二处手写判断·图纸 §3.1）。 */
internal fun resolveTransitionFamily(
    fromRoute: String?,
    toRoute: String?,
    isPop: Boolean,
    isGesture: Boolean,
    topRoutes: Set<String>,
): NavTransitionFamily {
    if (!isGesture && fromRoute != null && toRoute != null && fromRoute in topRoutes && toRoute in topRoutes) {
        return NavTransitionFamily.TabCrossfade
    }
    if (isTheaterRoute(fromRoute) || isTheaterRoute(toRoute)) return NavTransitionFamily.TheaterVeil
    val foregroundRoute = if (isPop) fromRoute else toRoute
    return if (isVerticalSheetRoute(foregroundRoute)) NavTransitionFamily.VerticalSheet else NavTransitionFamily.LateralParallax
}

/** 暗纱与侧影浓度表（按脸 × 深浅锁定·图纸 §4.3）。 */
internal enum class BackStageTone(
    val parallaxVeil: Float,
    val sheetVeil: Float,
    val theaterVeil: Float,
    val edgeShadow: Float,
) {
    LiuliLight(0.10f, 0.12f, 0.22f, 0.26f),
    LiuliDark(0.28f, 0.36f, 0.42f, 0.55f),
    ClayLight(0.10f, 0.12f, 0.22f, 0.20f),
    ClayDark(0.28f, 0.36f, 0.42f, 0.58f),
    ;

    companion object {
        fun of(liuli: Boolean, dark: Boolean): BackStageTone = when {
            liuli && dark -> LiuliDark
            liuli -> LiuliLight
            dark -> ClayDark
            else -> ClayLight
        }
    }
}

internal enum class BackCardRole { Closing, Entering }
internal enum class BackCardPhase { Gesture, Committed, Cancelled }

internal data class CardTransform(
    val scale: Float = 1f,
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val alpha: Float = 1f,
    val topLeftCornerPx: Float = 0f,
    val topRightCornerPx: Float = 0f,
    val bottomRightCornerPx: Float = 0f,
    val bottomLeftCornerPx: Float = 0f,
    val edgeEmergence: Float = 0f,
) {
    val hasClip: Boolean get() = topLeftCornerPx > 0f || topRightCornerPx > 0f || bottomRightCornerPx > 0f || bottomLeftCornerPx > 0f
}

internal data class TransitionFrame(
    val closing: CardTransform,
    val entering: CardTransform,
    val veilAlpha: Float,
    val useScrimForVeil: Boolean,
    val drawStageUnderEntering: Boolean,
)

internal fun commitDurationMs(releaseProgress: Float): Int {
    val rp = releaseProgress.coerceIn(0f, 1f)
    val desired = ((1f - 0.45f * rp) * BackCardSpec.BASE_COMMIT_MS).roundToInt()
    val budget = ((1f - rp) * BackCardSpec.HOLD_MS - BackCardSpec.COMMIT_SAFETY_MS).roundToInt()
    return max(0, min(desired, budget))
}

internal fun effectiveBackProgress(phase: BackCardPhase, progress: Float, clock: Float): Float {
    val rp = progress.coerceIn(0f, 1f)
    val c = clock.coerceIn(0f, 1f)
    return when (phase) {
        BackCardPhase.Gesture -> rp
        BackCardPhase.Cancelled -> (rp * (1f - c)).coerceIn(0f, 1f)
        BackCardPhase.Committed -> lerp(rp, 1f, c).coerceIn(0f, 1f)
    }
}

internal fun resolveStatusBarLight(progress: Float, closingLight: Boolean, enteringLight: Boolean): Boolean =
    if (progress >= BackCardSpec.STATUS_BAR_SWITCH_PROGRESS) enteringLight else closingLight

@Suppress("UNUSED_PARAMETER") // rightEdge 有意忽略：左/右双缘严格同向（图纸 §4.4 / §5 E1 / §7 T1-2）
internal fun familyFrame(
    family: NavTransitionFamily,
    progress: Float,
    width: Float,
    height: Float,
    peelCornerPx: Float,
    sheetCornerPx: Float,
    tone: BackStageTone,
    rightEdge: Boolean = false,
): TransitionFrame {
    val p = progress.coerceIn(0f, 1f)
    val inFlight = p > 0f && p < 1f
    val arch = if (inFlight) sin(p * PI).toFloat().coerceIn(0f, 1f) else 0f
    return when (family) {
        NavTransitionFamily.LateralParallax -> {
            val leftR = arch * peelCornerPx
            TransitionFrame(
                closing = CardTransform(translationX = p * width, topLeftCornerPx = leftR, bottomLeftCornerPx = leftR, edgeEmergence = arch),
                entering = CardTransform(translationX = -BackCardSpec.PARALLAX_FACTOR * (1f - p) * width),
                veilAlpha = tone.parallaxVeil * (1f - p),
                useScrimForVeil = false,
                drawStageUnderEntering = false,
            )
        }
        NavTransitionFamily.VerticalSheet -> {
            val topR = if (inFlight) min(1f, p / BackCardSpec.SHEET_DOCK_FRACTION) * sheetCornerPx else 0f
            TransitionFrame(
                closing = CardTransform(translationY = p * height, topLeftCornerPx = topR, topRightCornerPx = topR, edgeEmergence = arch),
                entering = CardTransform(scale = lerp(BackCardSpec.SHEET_BACK_SCALE, 1f, p)),
                veilAlpha = tone.sheetVeil * (1f - p),
                useScrimForVeil = false,
                drawStageUnderEntering = inFlight,
            )
        }
        NavTransitionFamily.TheaterVeil -> TransitionFrame(
            closing = CardTransform(scale = lerp(1f, BackCardSpec.THEATER_EXIT_SCALE, p), alpha = (1f - BackCardSpec.THEATER_FADE_RATE * p).coerceIn(0f, 1f)),
            entering = CardTransform(scale = lerp(BackCardSpec.THEATER_BACK_SCALE, 1f, p)),
            veilAlpha = arch * tone.theaterVeil,
            useScrimForVeil = true,
            drawStageUnderEntering = inFlight,
        )
        NavTransitionFamily.TabCrossfade -> TransitionFrame(CardTransform(alpha = 1f - p), CardTransform(alpha = p), 0f, false, false)
    }
}

internal fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
