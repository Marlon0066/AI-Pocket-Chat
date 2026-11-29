package com.situ.aichat.ui.navigation

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withTranslation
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

internal class BackCardShadowPaints(density: Density) {
    val edgeOffsetPx: Float = with(density) { BackCardSpec.EDGE_SHADOW_OFFSET_DP.dp.toPx() }
    val soft: Paint = blurPaint(with(density) { BackCardSpec.EDGE_SHADOW_BLUR_DP.dp.toPx() })
    val contact: Paint = blurPaint(with(density) { BackCardSpec.CONTACT_BLUR_DP.dp.toPx() })
    val nativePath: android.graphics.Path = android.graphics.Path()
    private val radii = FloatArray(8)

    fun setRoundRectPath(left: Float, top: Float, right: Float, bottom: Float, c: CardTransform) {
        radii[0] = c.topLeftCornerPx; radii[1] = c.topLeftCornerPx
        radii[2] = c.topRightCornerPx; radii[3] = c.topRightCornerPx
        radii[4] = c.bottomRightCornerPx; radii[5] = c.bottomRightCornerPx
        radii[6] = c.bottomLeftCornerPx; radii[7] = c.bottomLeftCornerPx
        nativePath.rewind()
        nativePath.addRoundRect(left, top, right, bottom, radii, android.graphics.Path.Direction.CW)
    }

    private fun blurPaint(radius: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
    }
}

internal fun DrawScope.drawForegroundEdgeShadow(
    style: BackCardStageStyle,
    family: NavTransitionFamily,
    card: CardTransform,
    paints: BackCardShadowPaints,
    applyCardTranslation: Boolean,
) {
    val k = (card.edgeEmergence * card.alpha).coerceIn(0f, 1f)
    if (k <= 0f) return
    val (dx, dy) = when (family) {
        NavTransitionFamily.LateralParallax -> -paints.edgeOffsetPx to 0f
        NavTransitionFamily.VerticalSheet -> 0f to -paints.edgeOffsetPx
        else -> return
    }
    val left = if (applyCardTranslation) card.translationX else 0f
    val top = if (applyCardTranslation) card.translationY else 0f
    paints.setRoundRectPath(left, top, left + size.width, top + size.height, card)
    val softAlpha = style.tone.edgeShadow * k
    paints.soft.color = style.tint.copy(alpha = softAlpha).toArgb()
    paints.contact.color = style.tint.copy(alpha = softAlpha * BackCardSpec.CONTACT_ALPHA_RATIO).toArgb()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.withTranslation(dx, dy) { drawPath(paints.nativePath, paints.soft) }
        native.drawPath(paints.nativePath, paints.contact)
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
