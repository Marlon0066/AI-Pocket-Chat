package com.situ.aichat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.designsystem.AppFeatureIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.util.BundledArt

/** 双脸共用的 3:4 精装世界书模板封面缩略件（54×72dp + 0.75dp 细边；无图回退原书本图标）。 */
@Composable
fun WorldBookCoverThumb(templateId: String, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val assetPath = BundledArt.worldBookCoverAssetPath(templateId)
    val fallbackIcon: @Composable () -> Unit = {
        Icon(AppFeatureIcons.Worldbook, contentDescription = null, tint = colors.accent.text, modifier = Modifier.size(22.dp))
    }

    Box(
        modifier = modifier
            .size(width = 54.dp, height = 72.dp)
            .clip(shape)
            .background(colors.surface.sunken)
            .border(0.75.dp, colors.surface.stroke, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (assetPath != null) {
            BundledArtImage(
                assetPath = assetPath,
                maxEdgeDp = 96.dp,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                contentDescription = null,
                fallback = fallbackIcon,
            )
        } else {
            fallbackIcon()
        }
    }
}
