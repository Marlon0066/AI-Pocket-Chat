package com.situ.aichat.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.util.BundledArt
import com.situ.aichat.util.BundledArtStore
import com.situ.aichat.util.EmptyArtKey

/**
 * 通用内嵌水彩插画渲染组件（[BundledArtStore] 暖读 + 异步降采样加载）。
 *
 * 区分「加载中（[placeholder]）」与「加载失败/缺图（[fallback]）」两态，命中内存缓存时首帧直出无闪烁。
 */
@Composable
fun BundledArtImage(
    assetPath: String,
    maxEdgeDp: Dp,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    contentDescription: String? = null,
    alpha: Float = 1f,
    placeholder: @Composable () -> Unit = {},
    fallback: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val maxEdgePx = with(LocalDensity.current) { maxEdgeDp.roundToPx().coerceAtLeast(1) }
    val peeked = remember(assetPath, maxEdgePx) { BundledArtStore.peek(assetPath, maxEdgePx) }
    var bitmap by remember(assetPath, maxEdgePx) { mutableStateOf(peeked) }
    var loaded by remember(assetPath, maxEdgePx) { mutableStateOf(peeked != null) }

    LaunchedEffect(assetPath, maxEdgePx) {
        if (bitmap == null) {
            bitmap = BundledArtStore.load(context, assetPath, maxEdgePx)
            loaded = true
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val bmp = bitmap
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                alpha = alpha,
                modifier = Modifier.fillMaxSize(),
            )
            loaded -> fallback()
            else -> placeholder()
        }
    }
}

/**
 * 双脸空态水彩静物容器（供卷二 8 处空态共用，卷一先建好骨架）。
 *
 * 深色模式下在静物背后铺一层居中径向暖雾柔晕，浅色模式不画晕；缺图时无缝回退 [fallback]。
 */
@Composable
fun BundledEmptyArt(
    key: EmptyArtKey,
    fallback: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = AppTheme.colors.isDark
    val glowColor = AppTheme.colors.accent.primary.copy(alpha = 0.16f)
    Box(
        modifier = modifier
            .size(124.dp)
            .drawBehind {
                if (isDark) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = center,
                            radius = size.minDimension * 0.5f,
                        ),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        BundledArtImage(
            assetPath = BundledArt.emptyStateAssetPath(key),
            maxEdgeDp = 116.dp,
            modifier = Modifier.size(116.dp),
            contentScale = ContentScale.Fit,
            contentDescription = null,
            fallback = fallback,
        )
    }
}
