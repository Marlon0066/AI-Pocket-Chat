package com.situ.aichat.ui.liuli.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliAmbientBackground
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.settings.LiuliBackgroundReliabilityScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val LIULI_ONBOARDING_SCREEN_TAG = "liuli_onboarding_screen"

private const val PAGE_COUNT = 5
private const val RELIABILITY_PAGE = 4
private const val LAST_HINT_PAGE = 2
private const val SWIPE_HINT_DELAY_MS = 1200L
private const val SWIPE_HINT_FADE_MS = 320
private const val SWIPE_HINT_HALF_CYCLE_MS = 750
private const val SWIPE_HINT_SECOND_DELAY_MS = 160
private val SWIPE_HINT_SLOT_HEIGHT = 22.dp

/**
 * 首启五页欢迎引导（琉璃脸·Haze 2.1 卷一 §4.4）：晨光柔晕底 + 5 页 [HorizontalPager] + 滑页呼吸雪佛龙 +
 * 胶囊页码指示器 + 第 5 页「去设置」分支互换 [LiuliBackgroundReliabilityScreen]。
 */
@Composable
fun LiuliOnboardingScreen(onComplete: () -> Unit) {
    // pagerState 留在分支外：切入后台保障屏后返回不丢第 5 页位置。
    val pagerState = rememberPagerState { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    var showReliabilitySetup by rememberSaveable { mutableStateOf(false) }

    if (showReliabilitySetup) {
        BackHandler { showReliabilitySetup = false }
        LiuliBackgroundReliabilityScreen(onBack = { showReliabilitySetup = false })
    } else {
        Box(Modifier.fillMaxSize().testTag(LIULI_ONBOARDING_SCREEN_TAG)) {
            LiuliAmbientBackground(Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { page ->
                    when (page) {
                        0 -> LiuliWelcomePage()
                        1 -> LiuliExperiencePage()
                        2 -> LiuliGrowthPage()
                        3 -> LiuliStartPage(
                            onContinue = {
                                scope.launch {
                                    if (reduceMotion) {
                                        pagerState.scrollToPage(RELIABILITY_PAGE)
                                    } else {
                                        pagerState.animateScrollToPage(RELIABILITY_PAGE)
                                    }
                                }
                            },
                        )
                        else -> LiuliReliabilityPage(
                            onGoToSettings = { showReliabilitySetup = true },
                            onLater = onComplete,
                        )
                    }
                }
                LiuliSwipeHintSlot(pagerState = pagerState, reduceMotion = reduceMotion)
                LiuliPageIndicator(
                    count = PAGE_COUNT,
                    current = pagerState.currentPage,
                    reduceMotion = reduceMotion,
                )
            }
        }
    }
}

@Composable
private fun LiuliPageIndicator(count: Int, current: Int, reduceMotion: Boolean) {
    val unselectedColor = AppTheme.colors.text.secondary.copy(alpha = 0.24f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val selected = index == current
            val width by animateDpAsState(
                targetValue = if (selected) 22.dp else 8.dp,
                animationSpec = if (reduceMotion) snap() else AppMotion.calmSpring(),
                label = "liuliOnboardingDotWidth",
            )
            Box(
                modifier = Modifier
                    .size(width = width, height = 8.dp)
                    .clip(CircleShape)
                    .then(
                        if (selected) Modifier.background(LiuliMaterials.accentHorizontalBrush)
                        else Modifier.background(unselectedColor),
                    ),
            )
        }
    }
}

@Composable
private fun LiuliSwipeHintSlot(pagerState: PagerState, reduceMotion: Boolean) {
    val onHintPage = pagerState.currentPage <= LAST_HINT_PAGE
    val dragging = pagerState.isScrollInProgress
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage, dragging) {
        settled = false
        if (onHintPage && !dragging) {
            delay(SWIPE_HINT_DELAY_MS)
            settled = true
        }
    }
    val showHint = onHintPage && !dragging && (reduceMotion || settled)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(SWIPE_HINT_SLOT_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        LiuliSwipeHintChevrons(visible = showHint, reduceMotion = reduceMotion)
    }
}

@Composable
private fun LiuliSwipeHintChevrons(visible: Boolean, reduceMotion: Boolean) {
    val containerAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else SWIPE_HINT_FADE_MS),
        label = "liuliSwipeHintFade",
    )
    if (containerAlpha <= 0.01f) return
    val color = AppTheme.colors.accent.primary
    Row(
        modifier = Modifier.graphicsLayer { alpha = containerAlpha },
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiuliSwipeHintChevron(color = color, reduceMotion = reduceMotion, startDelayMillis = 0)
        LiuliSwipeHintChevron(color = color, reduceMotion = reduceMotion, startDelayMillis = SWIPE_HINT_SECOND_DELAY_MS)
    }
}

@Composable
private fun LiuliSwipeHintChevron(color: Color, reduceMotion: Boolean, startDelayMillis: Int) {
    val driftDp: Float
    val tipAlpha: Float
    if (reduceMotion) {
        driftDp = 0f
        tipAlpha = 0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "liuliSwipeHintChevron")
        val spec = infiniteRepeatable<Float>(
            animation = tween(durationMillis = SWIPE_HINT_HALF_CYCLE_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(startDelayMillis),
        )
        val drift by transition.animateFloat(initialValue = 0f, targetValue = 6f, animationSpec = spec, label = "drift")
        val fade by transition.animateFloat(initialValue = 0.3f, targetValue = 1f, animationSpec = spec, label = "fade")
        driftDp = drift
        tipAlpha = fade
    }
    Canvas(
        modifier = Modifier
            .size(width = 11.dp, height = 16.dp)
            .graphicsLayer { translationX = driftDp.dp.toPx() },
    ) {
        val stroke = 2.3f.dp.toPx()
        val x0 = size.width * 0.28f
        val xTip = size.width * 0.72f
        val yTop = size.height * 0.2f
        val yMid = size.height * 0.5f
        val yBot = size.height * 0.8f
        drawLine(color, Offset(x0, yTop), Offset(xTip, yMid), strokeWidth = stroke, cap = StrokeCap.Round, alpha = tipAlpha)
        drawLine(color, Offset(xTip, yMid), Offset(x0, yBot), strokeWidth = stroke, cap = StrokeCap.Round, alpha = tipAlpha)
    }
}
