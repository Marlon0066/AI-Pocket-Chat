package com.situ.aichat.ui.liuli.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.ui.designsystem.Palette
import com.situ.aichat.ui.liuli.designsystem.LiuliPalette
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LocalGlassTier
import com.situ.aichat.ui.liuli.glass.LiuliGlassEngine
import com.situ.aichat.ui.liuli.glass.LocalLiuliGlassHost
import com.situ.aichat.ui.liuli.glass.liuliLens
import com.situ.aichat.ui.liuli.glass.liuliLensUsesHaze
import com.situ.aichat.ui.liuli.glass.resolveGlassEngine

/** 唤醒态液态透镜叠层 testTag（仅 `lensProgress > 0.01f` 时挂载，静止态绝不入树）。 */
internal const val LIULI_TAB_LENS_TAG = "liuli_tab_lens"

private val BADGE_SIDE_PADDING = 4.dp
private val BADGE_FONT_SIZE = 10.sp
private val BADGE_RING_WIDTH = 1.5.dp

/** 静止态同心柔光浮面顶色（单源，供 UI 与对比度看门共用·§4.2 / §9）。 */
internal fun liuliTabRestingPlatterTop(dark: Boolean): Color =
    if (dark) Palette.DuskIrisText.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.90f)

/** 静止态同心柔光浮面底色（单源，供 UI 与对比度看门共用·§4.2 / §9）。 */
internal fun liuliTabRestingPlatterBottom(dark: Boolean): Color =
    if (dark) Palette.DuskIris.copy(alpha = 0.08f) else Palette.DawnBase.copy(alpha = 0.76f)

/** 琉璃底栏选中态实心图标 135° 渐变色站（单源，供 UI 与对比度看门共用·§4.2 / §9）。 */
internal fun liuliTabActiveIconStops(dark: Boolean): List<Color> =
    if (dark) listOf(Palette.DuskIris, Palette.DuskIrisText, Palette.DuskInk)
    else listOf(Palette.DawnIrisText, Palette.DawnOrchid, Palette.DawnRose)

/** 静止态同心柔光浮面：纯绘制，零玻璃嵌套、零内投影，彻底消灭静止态深色卡片文字穿透（§4.2）。 */
internal fun Modifier.liuliTabRestingPlatter(dark: Boolean, alpha: Float): Modifier {
    val top = liuliTabRestingPlatterTop(dark)
    val bottom = liuliTabRestingPlatterBottom(dark)
    val bottomShade = if (dark) Color.Black.copy(alpha = 0.18f) else Palette.DawnIris.copy(alpha = 0.06f)
    val topSpecular = if (dark) Color.White.copy(alpha = 0.24f) else Color.White
    val rim = if (dark) Color.White.copy(alpha = 0.14f) else Palette.DawnIris.copy(alpha = 0.09f)
    return this
        .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
        .clip(LiuliShapes.tabInnerPill)
        .drawBehind {
            drawRect(Brush.verticalGradient(listOf(top, bottom)))
            val shadeH = 4.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, bottomShade), size.height - shadeH, size.height),
                topLeft = Offset(0f, size.height - shadeH),
                size = Size(size.width, shadeH),
            )
            drawRect(color = topSpecular, topLeft = Offset.Zero, size = Size(size.width, 1f))
            // 画 1dp 描边经外层 clip 裁掉外半边，呈现精确内侧 0.5dp 发丝边。
            drawOutline(LiuliShapes.tabInnerPill.createOutline(size, layoutDirection, this), rim, style = Stroke(1.dp.toPx()))
        }
}

/** 唤醒态液态透镜叠层（仅 `lensProgress > 0.01f` 挂载）：Haze 走 [liuliLens] 真折射，否则顶左高光兜底，统叠棱镜边。 */
@Composable
internal fun BoxScope.LiuliTabAwakenedLens(dark: Boolean, lensProgress: Float) {
    if (lensProgress <= 0.01f) return
    val host = LocalLiuliGlassHost.current
    val engine = if (host == null) LiuliGlassEngine.TINT_ONLY else resolveGlassEngine(LocalGlassTier.current, Build.VERSION.SDK_INT)
    val useHaze = liuliLensUsesHaze(hasHost = host != null, engine = engine)
    Box(
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer { alpha = lensProgress.coerceIn(0f, 1f) }
            .then(if (useHaze) Modifier.liuliLens(LiuliShapes.tabInnerPill, dark = dark) else Modifier.liuliAwakenedFallbackLens(dark))
            .liuliLensPrismEdge(dark)
            .testTag(LIULI_TAB_LENS_TAG),
    )
}

/** 非 Haze 引擎唤醒态透镜兜底：顶左径向高光 + 通透微白底。 */
private fun Modifier.liuliAwakenedFallbackLens(dark: Boolean): Modifier = this
    .clip(LiuliShapes.tabInnerPill)
    .drawBehind {
        val colors = if (dark) {
            listOf(Color.White.copy(alpha = 0.28f), Palette.DuskIrisText.copy(alpha = 0.08f), LiuliPalette.stageGlow.copy(alpha = 0.06f))
        } else {
            listOf(Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.16f), Palette.DawnOrchid.copy(alpha = 0.08f))
        }
        drawRect(
            brush = Brush.radialGradient(
                colors = colors,
                center = Offset(size.width * 0.32f, size.height * 0.18f),
                radius = maxOf(size.width, size.height).coerceAtLeast(1f) * 0.9f,
            ),
        )
    }

/** 唤醒态透镜棱镜高光细边（左冷蓝 → 中透明 → 右暖玫 + 顶沿 1.5px 亮白迎光）。 */
private fun Modifier.liuliLensPrismEdge(dark: Boolean): Modifier {
    val leftPrism = LiuliPalette.stageGlow.copy(alpha = if (dark) 0.30f else 0.28f)
    val rightPrism = Palette.DawnRose.copy(alpha = if (dark) 0.30f else 0.26f)
    val topSpec = Color.White.copy(alpha = if (dark) 0.48f else 0.95f)
    return drawWithContent {
        drawContent()
        drawRect(color = topSpec, topLeft = Offset.Zero, size = Size(size.width, 1.5f))
        drawOutline(
            outline = LiuliShapes.tabInnerPill.createOutline(size, layoutDirection, this),
            brush = Brush.horizontalGradient(0f to leftPrism, 0.32f to Color.Transparent, 0.68f to Color.Transparent, 1f to rightPrism),
            style = Stroke(2.dp.toPx()),
        )
    }
}

/** 琉璃选中态实心图标：离屏合成 + 135° 渐变 SrcIn 着色，兼容 EvenOdd 镂空与分层 fillAlpha。 */
@Composable
internal fun LiuliTabGradientIcon(icon: ImageVector, dark: Boolean, size: Dp) {
    val stops = liuliTabActiveIconStops(dark)
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = Color.Black,
        modifier = Modifier
            .size(size)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.linearGradient(stops, Offset.Zero, Offset(this.size.width, this.size.height)),
                    blendMode = BlendMode.SrcIn,
                )
            },
    )
}

/** 琉璃底栏角标：复用 [LiuliCountPill] 外包 1.5dp 隔离描边，切边清晰不压碎图标轮廓。 */
@Composable
internal fun LiuliTabBadge(count: Int, dark: Boolean, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val ring = if (dark) Palette.DuskRaised.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.92f)
    Box(
        modifier = modifier.background(ring, LiuliShapes.pill).padding(BADGE_RING_WIDTH),
        contentAlignment = Alignment.Center,
    ) {
        LiuliCountPill(count, LiuliHomeGeometry.badge, BADGE_SIDE_PADDING, BADGE_FONT_SIZE)
    }
}
