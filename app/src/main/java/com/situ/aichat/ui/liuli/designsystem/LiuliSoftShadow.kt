package com.situ.aichat.ui.liuli.designsystem

import android.graphics.BlurMaskFilter
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// 锁定参数（图纸 2026-12-02 §4.2 / §9 ①，对标高斯半平面 0.5·erfc(d/(σ√2)) 核定，逐位照抄）
private const val HALO_SPAN_MULTIPLIER = 2.0f
private const val HALO_ALPHA_EDGE = 0.50f
private const val HALO_STOP_MID_IN = 0.28f
private const val HALO_ALPHA_MID_IN = 0.27f
private const val HALO_STOP_MID_OUT = 0.60f
private const val HALO_ALPHA_MID_OUT = 0.09f
private const val HALO_STOP_OUTER = 1.00f
private const val RADIAL_INNER_EPS = 0.0005f
private const val DROP_SPAN_BLUR_MULTIPLIER = 1.8f
private const val DROP_PEAK_RATIO = 0.26f
private const val DROP_WIDTH_BLUR_PAD = 0.6f
private const val DROP_STOP_MID_IN = 0.35f
private const val DROP_ALPHA_MID_IN = 0.55f
private const val DROP_STOP_MID_OUT = 0.70f
private const val DROP_ALPHA_MID_OUT = 0.18f

private class ShadowStrip(val brush: Brush, val topLeft: Offset, val size: Size)
private class ShadowCorner(val brush: Brush, val center: Offset, val radius: Float, val l: Float, val t: Float, val r: Float, val b: Float)
private class ShadowDrop(val brush: Brush, val center: Offset, val radius: Float, val scaleY: Float, val l: Float, val t: Float, val r: Float, val b: Float)

/** 预构于 `drawWithCache` 的纯 GPU 外轮廓渐变柔影缓存（绘制期 0 对象分配、0 `BlurMaskFilter`、0 `ClipOp.Difference`）。 */
internal class LiuliOuterShadowCache private constructor(
    private val strips: List<ShadowStrip>,
    private val corners: List<ShadowCorner>,
    private val drop: ShadowDrop?,
) {
    fun draw(scope: DrawScope) = with(scope) {
        for (i in strips.indices) strips[i].let { drawRect(it.brush, it.topLeft, it.size) }
        for (i in corners.indices) corners[i].let { c -> clipRect(c.l, c.t, c.r, c.b) { drawCircle(c.brush, c.radius, c.center) } }
        drop?.let { d ->
            clipRect(d.l, d.t, d.r, d.b) { scale(scaleX = 1f, scaleY = d.scaleY, pivot = d.center) { drawCircle(d.brush, d.radius, d.center) } }
        }
    }

    companion object {
        fun build(
            size: Size, rTL: Float, rTR: Float, rBR: Float, rBL: Float,
            color: Color, offsetYPx: Float, blurPx: Float, drawTop: Boolean, drawBottom: Boolean,
        ): LiuliOuterShadowCache? {
            if (color.alpha <= 0f || blurPx <= 0f || size.width <= 0f || size.height <= 0f) return null
            val w = size.width; val h = size.height; val maxR = minOf(w, h) / 2f
            val tl = if (drawTop) rTL.coerceIn(0f, maxR) else 0f
            val tr = if (drawTop) rTR.coerceIn(0f, maxR) else 0f
            val br = if (drawBottom) rBR.coerceIn(0f, maxR) else 0f
            val bl = if (drawBottom) rBL.coerceIn(0f, maxR) else 0f
            val span = blurPx * HALO_SPAN_MULTIPLIER
            val cEdge = color.copy(alpha = color.alpha * HALO_ALPHA_EDGE)
            val cMidIn = color.copy(alpha = color.alpha * HALO_ALPHA_MID_IN)
            val cMidOut = color.copy(alpha = color.alpha * HALO_ALPHA_MID_OUT)
            val cZero = color.copy(alpha = 0f)
            val strips = ArrayList<ShadowStrip>(4)
            if (drawTop && w - tl - tr > 0f) strips += ShadowStrip(
                Brush.verticalGradient(0f to cZero, (1f - HALO_STOP_MID_OUT) to cMidOut, (1f - HALO_STOP_MID_IN) to cMidIn, 1f to cEdge, startY = -span, endY = 0f),
                Offset(tl, -span), Size(w - tl - tr, span),
            )
            if (drawBottom && w - bl - br > 0f) strips += ShadowStrip(
                Brush.verticalGradient(0f to cEdge, HALO_STOP_MID_IN to cMidIn, HALO_STOP_MID_OUT to cMidOut, HALO_STOP_OUTER to cZero, startY = h, endY = h + span),
                Offset(bl, h), Size(w - bl - br, span),
            )
            if (h - tl - bl > 0f) strips += ShadowStrip(
                Brush.horizontalGradient(0f to cZero, (1f - HALO_STOP_MID_OUT) to cMidOut, (1f - HALO_STOP_MID_IN) to cMidIn, 1f to cEdge, startX = -span, endX = 0f),
                Offset(-span, tl), Size(span, h - tl - bl),
            )
            if (h - tr - br > 0f) strips += ShadowStrip(
                Brush.horizontalGradient(0f to cEdge, HALO_STOP_MID_IN to cMidIn, HALO_STOP_MID_OUT to cMidOut, HALO_STOP_OUTER to cZero, startX = w, endX = w + span),
                Offset(w, tr), Size(span, h - tr - br),
            )
            val corners = ArrayList<ShadowCorner>(4)
            if (drawTop) {
                corners += corner(Offset(tl, tl), tl, span, cEdge, cMidIn, cMidOut, cZero, -span, -span, tl, tl)
                corners += corner(Offset(w - tr, tr), tr, span, cEdge, cMidIn, cMidOut, cZero, w - tr, -span, w + span, tr)
            }
            if (drawBottom) {
                corners += corner(Offset(w - br, h - br), br, span, cEdge, cMidIn, cMidOut, cZero, w - br, h - br, w + span, h + span)
                corners += corner(Offset(bl, h - bl), bl, span, cEdge, cMidIn, cMidOut, cZero, -span, h - bl, bl, h + span)
            }
            val drop = if (offsetYPx > 0f && drawBottom) {
                val dropSpan = offsetYPx + blurPx * DROP_SPAN_BLUR_MULTIPLIER
                val dropAlpha = color.alpha * DROP_PEAK_RATIO * (offsetYPx / blurPx).coerceIn(0f, 1f)
                val halfW = w / 2f + blurPx * DROP_WIDTH_BLUR_PAD
                if (dropAlpha > 0f && halfW > 0f && dropSpan > 0f) {
                    val center = Offset(w / 2f, h)
                    ShadowDrop(
                        Brush.radialGradient(
                            0f to color.copy(alpha = dropAlpha),
                            DROP_STOP_MID_IN to color.copy(alpha = dropAlpha * DROP_ALPHA_MID_IN),
                            DROP_STOP_MID_OUT to color.copy(alpha = dropAlpha * DROP_ALPHA_MID_OUT),
                            1f to cZero, center = center, radius = halfW,
                        ),
                        center, halfW, dropSpan / halfW, -blurPx, h, w + blurPx, h + dropSpan,
                    )
                } else null
            } else null
            return LiuliOuterShadowCache(strips, corners, drop)
        }

        private fun corner(
            center: Offset, r: Float, span: Float,
            cEdge: Color, cMidIn: Color, cMidOut: Color, cZero: Color,
            l: Float, t: Float, ri: Float, b: Float,
        ): ShadowCorner {
            val outer = r + span
            val brush = if (r > 0f) {
                val inner = r / outer; val s = 1f - inner
                val transparentEnd = (inner - RADIAL_INNER_EPS).coerceAtLeast(0f)
                Brush.radialGradient(
                    0f to Color.Transparent, transparentEnd to Color.Transparent,
                    inner to cEdge, (inner + HALO_STOP_MID_IN * s) to cMidIn,
                    (inner + HALO_STOP_MID_OUT * s) to cMidOut, 1f to cZero,
                    center = center, radius = outer,
                )
            } else {
                Brush.radialGradient(
                    0f to cEdge, HALO_STOP_MID_IN to cMidIn, HALO_STOP_MID_OUT to cMidOut, HALO_STOP_OUTER to cZero,
                    center = center, radius = outer,
                )
            }
            return ShadowCorner(brush, center, outer, l, t, ri, b)
        }
    }
}

/** 分段卡阴影绘制委托（`LiuliCardSegment` 专用，零 `BlurMaskFilter` / `ClipOp.Difference`）。 */
internal fun DrawScope.drawLiuliSegmentOuterShadow(cache: LiuliOuterShadowCache?) { cache?.draw(this) }

/** 纯 GPU 外轮廓渐变柔影（替代逐帧 `BlurMaskFilter + ClipOp.Difference`；`Outline.Generic` 保留原路径模糊兜底）。 */
internal fun Modifier.liuliGpuOuterShadow(shape: Shape, color: Color, offsetY: Dp, blur: Dp): Modifier = drawWithCache {
    if (color.alpha <= 0f || blur <= 0.dp || size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}
    val offsetYPx = offsetY.toPx(); val blurPx = blur.toPx()
    when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Rectangle -> {
            val cache = LiuliOuterShadowCache.build(size, 0f, 0f, 0f, 0f, color, offsetYPx, blurPx, drawTop = true, drawBottom = true)
            onDrawBehind { cache?.draw(this) }
        }
        is Outline.Rounded -> {
            val rr = outline.roundRect
            val cache = LiuliOuterShadowCache.build(
                size, minOf(rr.topLeftCornerRadius.x, rr.topLeftCornerRadius.y), minOf(rr.topRightCornerRadius.x, rr.topRightCornerRadius.y),
                minOf(rr.bottomRightCornerRadius.x, rr.bottomRightCornerRadius.y), minOf(rr.bottomLeftCornerRadius.x, rr.bottomLeftCornerRadius.y),
                color, offsetYPx, blurPx, drawTop = true, drawBottom = true,
            )
            onDrawBehind { cache?.draw(this) }
        }
        is Outline.Generic -> {
            val inside = Path().apply { addOutline(outline) }
            val shadow = Path().apply { addOutline(outline); translate(Offset(0f, offsetYPx)) }
            val paint = Paint().apply { this.color = color; nativePaint.maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL) }
            onDrawBehind { clipPath(inside, ClipOp.Difference) { drawIntoCanvas { it.drawPath(shadow, paint) } } }
        }
    }
}
