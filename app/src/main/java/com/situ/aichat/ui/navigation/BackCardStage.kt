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

internal fun DrawScope.drawBackCardStage(style: BackCardStageStyle) {
    val glows = style.glows
    if (glows != null) drawLiuliAmbient(style.base, glows) else drawRect(style.base)
}

internal fun DrawScope.drawBackStageVeil(style: BackCardStageStyle, alpha: Float, useScrim: Boolean) {
    if (alpha > 0f) drawRect(color = if (useScrim) style.scrim else style.tint, alpha = alpha.coerceIn(0f, 1f))
}

/**
 * 转场前景边缘影尺寸缓存（图纸 2026-11-29 §4.5 #3 / L8）：
 * 退役每帧全屏路径模糊，改用 GPU 线性渐变条带 + 圆角径向扇面（宽度锁定 26dp = 8 + 18）。
 */
internal class BackCardShadowPaints(density: Density) {
    val shadowSpanPx: Float = with(density) {
        (BackCardSpec.EDGE_SHADOW_OFFSET_DP + BackCardSpec.EDGE_SHADOW_BLUR_DP).dp.toPx()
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
    paints: BackCardShadowPaints,
    applyCardTranslation: Boolean,
) {
    val k = (card.edgeEmergence * card.alpha).coerceIn(0f, 1f)
    if (k <= 0f) return
    val span = paints.shadowSpanPx
    if (span <= 0f) return
    val peakAlpha = (style.tone.edgeShadow * k * (1f + BackCardSpec.CONTACT_ALPHA_RATIO * 0.5f)).coerceIn(0f, 1f)
    if (peakAlpha <= 0f) return

    val base = style.tint
    val left = if (applyCardTranslation) card.translationX else 0f
    val top = if (applyCardTranslation) card.translationY else 0f
    val c0 = base.copy(alpha = 0f)
    val c1 = base.copy(alpha = SHADOW_ALPHA_MID_OUT * peakAlpha)
    val c2 = base.copy(alpha = SHADOW_ALPHA_MID_IN * peakAlpha)
    val c3 = base.copy(alpha = peakAlpha)

    when (family) {
        NavTransitionFamily.LateralParallax -> {
            val rTop = card.topLeftCornerPx.coerceAtLeast(0f)
            val rBot = card.bottomLeftCornerPx.coerceAtLeast(0f)
            val stripH = (size.height - rTop - rBot).coerceAtLeast(0f)
            if (stripH > 0f) {
                val stripBrush = Brush.horizontalGradient(
                    SHADOW_STOP_OUTER to c0,
                    SHADOW_STOP_MID_OUT to c1,
                    SHADOW_STOP_MID_IN to c2,
                    SHADOW_STOP_EDGE to c3,
                    startX = left - span,
                    endX = left,
                )
                drawRect(
                    brush = stripBrush,
                    topLeft = Offset(left - span, top + rTop),
                    size = Size(span, stripH),
                )
            }
            if (rTop > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    center = Offset(left + rTop, top + rTop),
                    cornerRadius = rTop,
                    span = span,
                    c0 = c0, c1 = c1, c2 = c2, c3 = c3,
                    clipLeft = left - span, clipTop = top - span,
                    clipRight = left + rTop, clipBottom = top + rTop,
                )
            }
            if (rBot > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    center = Offset(left + rBot, top + size.height - rBot),
                    cornerRadius = rBot,
                    span = span,
                    c0 = c0, c1 = c1, c2 = c2, c3 = c3,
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
                val stripBrush = Brush.verticalGradient(
                    SHADOW_STOP_OUTER to c0,
                    SHADOW_STOP_MID_OUT to c1,
                    SHADOW_STOP_MID_IN to c2,
                    SHADOW_STOP_EDGE to c3,
                    startY = top - span,
                    endY = top,
                )
                drawRect(
                    brush = stripBrush,
                    topLeft = Offset(left + rLeft, top - span),
                    size = Size(stripW, span),
                )
            }
            if (rLeft > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    center = Offset(left + rLeft, top + rLeft),
                    cornerRadius = rLeft,
                    span = span,
                    c0 = c0, c1 = c1, c2 = c2, c3 = c3,
                    clipLeft = left - span, clipTop = top - span,
                    clipRight = left + rLeft, clipBottom = top + rLeft,
                )
            }
            if (rRight > CORNER_SHADOW_MIN_PX) {
                drawCornerShadowFan(
                    center = Offset(left + size.width - rRight, top + rRight),
                    cornerRadius = rRight,
                    span = span,
                    c0 = c0, c1 = c1, c2 = c2, c3 = c3,
                    clipLeft = left + size.width - rRight, clipTop = top - span,
                    clipRight = left + size.width + span, clipBottom = top + rRight,
                )
            }
        }
        else -> return
    }
}

private fun DrawScope.drawCornerShadowFan(
    center: Offset,
    cornerRadius: Float,
    span: Float,
    c0: Color,
    c1: Color,
    c2: Color,
    c3: Color,
    clipLeft: Float,
    clipTop: Float,
    clipRight: Float,
    clipBottom: Float,
) {
    val outerRadius = cornerRadius + span
    val inner = cornerRadius / outerRadius
    val radialSpan = 1f - inner
    val brush = Brush.radialGradient(
        inner to c3,
        (inner + (1f - SHADOW_STOP_MID_IN) * radialSpan) to c2,
        (inner + (1f - SHADOW_STOP_MID_OUT) * radialSpan) to c1,
        1f to c0,
        center = center,
        radius = outerRadius,
    )
    clipRect(left = clipLeft, top = clipTop, right = clipRight, bottom = clipBottom) {
        drawCircle(brush = brush, radius = outerRadius, center = center)
    }
}

internal fun DrawScope.drawForegroundEdgeRim(style: BackCardStageStyle, family: NavTransitionFamily, card: CardTransform, rimPath: Path) {
    val rim = style.rim ?: return
    val emergence = card.edgeEmergence.coerceIn(0f, 1f)
    if (emergence <= 0f) return
    val rimPx = BackCardSpec.RIM_DP.dp.toPx()
    val i = rimPx / 2f; val w = size.width; val h = size.height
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
    drawPath(rimPath, color = rim, alpha = emergence, style = Stroke(width = rimPx))
}
