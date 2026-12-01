package com.situ.aichat.ui.ourdays

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.components.BundledArtImage
import com.situ.aichat.util.BundledArt
import com.situ.aichat.util.StampArt

/**
 * 我们的日子日页纪念印章选择规则（纯函数·T1 锁定）：
 * 纪念日/初见日/生日/节日优先盖红陶爱心火漆印；非纪念的线下见面日盖金色压花印；普通日常不盖章。
 */
internal fun ourDayStampArt(emphasized: Boolean, hasMeeting: Boolean): StampArt? = when {
    emphasized -> StampArt.WAX_HEART
    hasMeeting -> StampArt.BOTANICAL_GOLD
    else -> null
}

/** 双脸共用的日页 44dp 纪念印章件（纯装饰，对 TalkBack 透明）。 */
@Composable
internal fun OurDayStampBadge(
    emphasized: Boolean,
    hasMeeting: Boolean,
    modifier: Modifier = Modifier,
) {
    val stamp = ourDayStampArt(emphasized = emphasized, hasMeeting = hasMeeting) ?: return
    val rotation = if (stamp == StampArt.WAX_HEART) -6f else 5f
    BundledArtImage(
        assetPath = BundledArt.stampAssetPath(stamp),
        maxEdgeDp = 56.dp,
        modifier = modifier
            .size(44.dp)
            .graphicsLayer { rotationZ = rotation },
        contentScale = ContentScale.Fit,
        contentDescription = null,
    )
}
