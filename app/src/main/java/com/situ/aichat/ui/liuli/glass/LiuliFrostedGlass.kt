package com.situ.aichat.ui.liuli.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 纯 `TINT_ONLY` 轻兜底玻璃（API ≤ 12、无宿主弹层或停录底栏）：
 * 顺序：影（形状外）→ 按形状裁 → 不透明垫底 → 染色 → 顶部高光带（缓存 Brush）→ 内容 → 顶沿 1px 高光 → 白色细边。
 * 零 `BlurEffect` / `ColorMatrix` / `rememberGraphicsLayer` / `onGloballyPositioned`。
 */
internal fun Modifier.liuliTintFallbackGlass(
    shape: RoundedCornerShape,
    dark: Boolean,
    role: LiuliGlassRole,
    softFloatingShadow: Boolean = false,
): Modifier {
    val tint = liuliFallbackTint(dark)
    val underlay = liuliFallbackUnderlay(dark)
    val sheen = if (dark) LiuliGlassSpec.sheenDark else LiuliGlassSpec.sheenLight
    val specular = if (dark) LiuliGlassSpec.specularDark else LiuliGlassSpec.specularLight
    val rim = if (dark) LiuliGlassSpec.rimDark else LiuliGlassSpec.rimLight
    return this
        .shadow(liuliGlassElevation(role, softFloating = softFloatingShadow), shape, clip = false)
        .graphicsLayer {
            this.shape = shape
            clip = true
        }
        .drawWithCache {
            val sheenBrush = Brush.verticalGradient(0f to sheen, LiuliGlassSpec.SHEEN_STOP to Color.Transparent)
            val outline = shape.createOutline(size, layoutDirection, this)
            val rimStroke = Stroke(LiuliGlassSpec.rimWidth.toPx() * 2)
            onDrawWithContent {
                // 先铺不透明垫底，否则半透明染色会把形状下面的投影透上来（卷一复核 R1 🔴-1）。
                drawRect(color = underlay)
                drawRect(color = tint)
                drawRect(brush = sheenBrush)
                drawContent()
                drawRect(color = specular, topLeft = Offset.Zero, size = size.copy(height = 1f))
                // 细边：沿形状描 2 × rimWidth 宽，裁后可见 rimWidth。
                drawOutline(outline, color = rim, style = rimStroke)
            }
        }
}
