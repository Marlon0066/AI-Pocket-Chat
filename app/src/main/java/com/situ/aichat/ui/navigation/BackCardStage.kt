package com.situ.aichat.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.designsystem.AppElevation
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.liuli.designsystem.LiuliAmbientSpec
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LocalAppSkin
import com.situ.aichat.ui.liuli.designsystem.drawLiuliAmbient

/* 三层空间转场的舞台底、景深暗纱、前景侧影与琉璃玻璃亮边（图纸 §4.3 / §4.4·零硬编码色值）。 */

@Immutable
internal data class BackCardStageStyle(
    val base: Color, val glows: List<Color>?, val tint: Color, val scrim: Color, val rim: Color?, val tone: BackStageTone,
)

@Composable
internal fun rememberBackCardStageStyle(): BackCardStageStyle {
    val colors = AppTheme.colors
    val liuli = LocalAppSkin.current == AppSkin.LIULI
    return remember(colors, liuli) {
        val dark = colors.isDark
        val tint = when {
            dark -> colors.surface.scrim
            liuli -> LiuliMaterials.cardShadow(dark = false).copy(alpha = 1f)
            else -> AppElevation.shadowInk
        }
        BackCardStageStyle(
            base = colors.surface.base, glows = if (liuli) LiuliAmbientSpec.glows(dark) else null,
            tint = tint, scrim = colors.surface.scrim,
            rim = if (liuli) LiuliMaterials.cardRim(dark) else null, tone = BackStageTone.of(liuli = liuli, dark = dark),
        )
    }
}

internal data class CachedAmbientGlow(val center: Offset, val radius: Float, val brush: Brush)

internal fun DrawScope.drawBackCardStage(style: BackCardStageStyle, cache: BackCardDrawCache? = null) {
    val cachedGlows = cache?.ambientGlows
    if (cachedGlows != null) {
        drawRect(style.base)
        cachedGlows.forEach { g -> drawCircle(brush = g.brush, radius = g.radius, center = g.center) }
        return
    }
    val glows = style.glows
    if (glows != null) drawLiuliAmbient(style.base, glows) else drawRect(style.base)
}

internal fun DrawScope.drawBackStageVeil(style: BackCardStageStyle, alpha: Float, useScrim: Boolean) {
    if (alpha > 0f) drawRect(color = if (useScrim) style.scrim else style.tint, alpha = alpha.coerceIn(0f, 1f))
}

/**
 * 转场绘制着色器缓存（卷一 §4.2 #5）：
 * 在 `drawWithCache` 内一次构建单位 alpha 水平/竖直条带渐变、舞台柔光径向渐变及单槽圆角径向渐变，
 * 绘制期仅经 `translate` + `alpha` 复用，消除每帧原生 `LinearGradient`/`RadialGradient` 着色器分配。
 */
internal class BackCardDrawCache(
    density: Density,
    style: BackCardStageStyle,
    canvasSize: Size,
) {
    val shadowSpanPx: Float = with(density) {
        (BackCardSpec.EDGE_SHADOW_OFFSET_DP + BackCardSpec.EDGE_SHADOW_BLUR_DP).dp.toPx()
    }
    private val tint = style.tint
    private val c0 = tint.copy(alpha = 0f)
    private val c1 = tint.copy(alpha = SHADOW_ALPHA_MID_OUT)
    private val c2 = tint.copy(alpha = SHADOW_ALPHA_MID_IN)
    private val c3 = tint.copy(alpha = 1f)

    val unitHStripBrush: Brush = Brush.horizontalGradient(
        SHADOW_STOP_OUTER to c0,
        SHADOW_STOP_MID_OUT to c1,
        SHADOW_STOP_MID_IN to c2,
        SHADOW_STOP_EDGE to c3,
        startX = 0f,
        endX = shadowSpanPx.coerceAtLeast(1f),
    )

    val unitVStripBrush: Brush = Brush.verticalGradient(
        SHADOW_STOP_OUTER to c0,
        SHADOW_STOP_MID_OUT to c1,
        SHADOW_STOP_MID_IN to c2,
        SHADOW_STOP_EDGE to c3,
        startY = 0f,
        endY = shadowSpanPx.coerceAtLeast(1f),
    )

    val ambientGlows: List<CachedAmbientGlow>? = style.glows
        ?.takeIf { canvasSize.width > 0f && canvasSize.height > 0f }
        ?.let { glows ->
            val radius = LiuliAmbientSpec.RADIUS_FRACTION * canvasSize.width
            glows.mapIndexed { i, c ->
                val center = Offset(
                    LiuliAmbientSpec.centers[i].x * canvasSize.width,
                    LiuliAmbientSpec.centers[i].y * canvasSize.height,
                )
                CachedAmbientGlow(
                    center = center,
                    radius = radius,
                    brush = Brush.radialGradient(colors = listOf(c, c.copy(alpha = 0f)), center = center, radius = radius),
                )
            }
        }

    private var lastCornerRadius = -1f
    private var lastCornerBrush: Brush? = null

    fun unitCornerBrush(cornerRadius: Float): Brush {
        val existing = lastCornerBrush
        if (existing != null && cornerRadius == lastCornerRadius) return existing
        val outerRadius = cornerRadius + shadowSpanPx
        val inner = cornerRadius / outerRadius
        val radialSpan = 1f - inner
        val built = Brush.radialGradient(
            inner to c3,
            (inner + (1f - SHADOW_STOP_MID_IN) * radialSpan) to c2,
            (inner + (1f - SHADOW_STOP_MID_OUT) * radialSpan) to c1,
            1f to c0,
            center = Offset.Zero,
            radius = outerRadius,
        )
        lastCornerRadius = cornerRadius
        lastCornerBrush = built
        return built
    }
}

private const val SHADOW_STOP_OUTER = 0.00f
private const val SHADOW_STOP_MID_OUT = 0.38f
private const val SHADOW_STOP_MID_IN = 0.76f
private const val SHADOW_STOP_EDGE = 1.00f
private const val SHADOW_ALPHA_MID_OUT = 0.14f
private const val SHADOW_ALPHA_MID_IN = 0.52f
private const val CORNER_SHADOW_MIN_PX = 0.5f

internal fun DrawScope.drawForegroundEdgeShadow(
    style: BackCardStageStyle,
    family: NavTransitionFamily,
    card: CardTransform,
    cache: BackCardDrawCache,
    applyCardTranslation: Boolean,
) {
    val k = (card.edgeEmergence * card.alpha).coerceIn(0f, 1f)
    if (k <= 0f) return
    val span = cache.shadowSpanPx
    if (span <= 0f) return
    val peakAlpha = (style.tone.edgeShadow * k * (1f + BackCardSpec.CONTACT_ALPHA_RATIO * 0.5f)).coerceIn(0f, 1f)
    if (peakAlpha <= 0f) return

    val left = if (applyCardTranslation) card.translationX else 0f
    val top = if (applyCardTranslation) card.translationY else 0f

    when (family) {
        NavTransitionFamily.LateralParallax -> {
            val rTop = card.topLeftCornerPx.coerceAtLeast(0f)
            val rBot = card.bottomLeftCornerPx.coerceAtLeast(0f)
            val stripH = (size.height - rTop - rBot).coerceAtLeast(0f)
            if (stripH > 0f) {
                translate(left = left - span, top = top + rTop) {
                    drawRect(brush = cache.unitHStripBrush, size = Size(span, stripH), alpha = peakAlpha)
                }
            }
            if (rTop > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    cache = cache,
                    center = Offset(left + rTop, top + rTop),
                    cornerRadius = rTop,
                    span = span,
                    peakAlpha = peakAlpha,
                    clipLeft = left - span, clipTop = top - span,
                    clipRight = left + rTop, clipBottom = top + rTop,
                )
            }
            if (rBot > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    cache = cache,
                    center = Offset(left + rBot, top + size.height - rBot),
                    cornerRadius = rBot,
                    span = span,
                    peakAlpha = peakAlpha,
                    clipLeft = left - span, clipTop = top + size.height - rBot,
                    clipRight = left + rBot, clipBottom = top + size.height + span,
                )
            }
        }
        NavTransitionFamily.VerticalSheet -> {
            val rLeft = card.topLeftCornerPx.coerceAtLeast(0f)
            val rRight = card.topRightCornerPx.coerceAtLeast(0f)
            val stripW = (size.width - rLeft - rRight).coerceAtLeast(0f)
            if (stripW > 0f) {
                translate(left = left + rLeft, top = top - span) {
                    drawRect(brush = cache.unitVStripBrush, size = Size(stripW, span), alpha = peakAlpha)
                }
            }
            if (rLeft > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    cache = cache,
                    center = Offset(left + rLeft, top + rLeft),
                    cornerRadius = rLeft,
                    span = span,
                    peakAlpha = peakAlpha,
                    clipLeft = left - span, clipTop = top - span,
                    clipRight = left + rLeft, clipBottom = top + rLeft,
                )
            }
            if (rRight > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    cache = cache,
                    center = Offset(left + size.width - rRight, top + rRight),
                    cornerRadius = rRight,
                    span = span,
                    peakAlpha = peakAlpha,
                    clipLeft = left + size.width - rRight, clipTop = top - span,
                    clipRight = left + size.width + span, clipBottom = top + rRight,
                )
            }
        }
        else -> return
    }
}

private fun DrawScope.drawCornerShadowFan(
    cache: BackCardDrawCache,
    center: Offset,
    cornerRadius: Float,
    span: Float,
    peakAlpha: Float,
    clipLeft: Float,
    clipTop: Float,
    clipRight: Float,
    clipBottom: Float,
) {
    val outerRadius = cornerRadius + span
    val brush = cache.unitCornerBrush(cornerRadius)
    clipRect(left = clipLeft, top = clipTop, right = clipRight, bottom = clipBottom) {
        translate(left = center.x, top = center.y) {
            drawCircle(brush = brush, radius = outerRadius, center = Offset.Zero, alpha = peakAlpha)
        }
    }
}

internal fun DrawScope.drawForegroundEdgeRim(
    style: BackCardStageStyle,
    family: NavTransitionFamily,
    card: CardTransform,
    rimPath: Path,
    rimStroke: Stroke = Stroke(width = BackCardSpec.RIM_DP.dp.toPx()),
) {
    val rim = style.rim ?: return
    val emergence = card.edgeEmergence.coerceIn(0f, 1f)
    if (emergence <= 0f) return
    val i = rimStroke.width / 2f; val w = size.width; val h = size.height
    rimPath.rewind()
    when (family) {
        NavTransitionFamily.LateralParallax -> {
            val r = card.topLeftCornerPx.coerceAtLeast(0f)
            if (r > 0f) {
                rimPath.arcTo(Rect(i, h - i - 2f * r, i + 2f * r, h - i), 90f, 90f, true)
                rimPath.lineTo(i, i + r)
                rimPath.arcTo(Rect(i, i, i + 2f * r, i + 2f * r), 180f, 90f, false)
            } else { rimPath.moveTo(i, h); rimPath.lineTo(i, 0f) }
        }
        NavTransitionFamily.VerticalSheet -> {
            val r = card.topLeftCornerPx.coerceAtLeast(0f)
            if (r > 0f) {
                rimPath.arcTo(Rect(i, i, i + 2f * r, i + 2f * r), 180f, 90f, true)
                rimPath.lineTo(w - i - r, i)
                rimPath.arcTo(Rect(w - i - 2f * r, i, w - i, i + 2f * r), 270f, 90f, false)
            } else { rimPath.moveTo(0f, i); rimPath.lineTo(w, i) }
        }
        else -> return
    }
    drawPath(rimPath, color = rim, alpha = emergence, style = rimStroke)
}
