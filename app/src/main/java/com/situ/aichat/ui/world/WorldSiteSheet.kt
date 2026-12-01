package com.situ.aichat.ui.world

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.BundledArtImage
import com.situ.aichat.ui.components.CharacterAvatar
import com.situ.aichat.ui.components.clickableScale
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.world.continent.ContinentSite
import com.situ.aichat.ui.world.WorldSceneColors.ActEnd
import com.situ.aichat.ui.world.WorldSceneColors.ActStart
import com.situ.aichat.util.BundledArt
import com.situ.aichat.util.StampArt

/** 站点卡入/出场缓动（demo:L38 字面量·带过冲 1.2）。 */
private val SheetEasing = CubicBezierEasing(0.3f, 1.2f, 0.4f, 1f)

/**
 * 底部站点卡（W9b 图纸 §4.6·demo:L35-46 全值）：暖纸面 18dp 圆角·标题 16sp SemiBold + 正文 13sp/行高 22sp·
 * 右上 ✕ 48dp 触达。入/出场 translateY 130%→0（320ms 过冲）·reduceMotion 无位移仅淡入。
 *
 * **W9d 加法**（§4.7·取代 W9c 单 `action`）：[actions]（≤2·`label to onClick`·默认空 = 9b 行为字节不变）——
 * 首个 = 主样式渐变胶囊（与 9c 字节等价）；第二个 = 幽灵胶囊（透明底 + #BE8A76 描边·主钮右 10dp）。
 *
 * **战役 B 🟡-1 修正**（复核 R1·§4.3 幽灵按钮）：[firstActionGhost]=true 时首个动作也走幽灵渲染——用于
 * 「仅送 TA 离开一个动作」的自建居民卡，让破坏性动作不冒充主 CTA（默认 false = 既有全部调用点零改）。
 */
private data class SheetSnapshot(
    val site: ContinentSite,
    val actions: List<Pair<String, () -> Unit>>,
    val firstActionGhost: Boolean,
    val leadingAvatar: Pair<String, String?>?,
    val wonderArtAssetPath: String?,
)

@Composable
internal fun WorldSiteSheet(
    site: ContinentSite?,
    reduceMotion: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    actions: List<Pair<String, () -> Unit>> = emptyList(),
    firstActionGhost: Boolean = false,
    leadingAvatar: Pair<String, String?>? = null,
    wonderArtAssetPath: String? = null,
) {
    var lastShown by remember { mutableStateOf<SheetSnapshot?>(null) }
    if (site != null) {
        lastShown = SheetSnapshot(site, actions, firstActionGhost, leadingAvatar, wonderArtAssetPath)
    }
    val shown = lastShown

    AnimatedVisibility(
        visible = site != null,
        modifier = modifier,
        enter = if (reduceMotion) {
            fadeIn(tween(150, easing = AppMotion.EaseInOut))
        } else {
            slideInVertically(tween(320, easing = SheetEasing), initialOffsetY = { (it * 1.3f).toInt() })
        },
        exit = if (reduceMotion) {
            fadeOut(tween(150, easing = AppMotion.EaseInOut))
        } else {
            slideOutVertically(tween(320, easing = SheetEasing), targetOffsetY = { (it * 1.3f).toInt() })
        },
    ) {
        if (shown != null) {
            SheetCard(
                site = shown.site,
                actions = shown.actions,
                firstActionGhost = shown.firstActionGhost,
                leadingAvatar = shown.leadingAvatar,
                wonderArtAssetPath = shown.wonderArtAssetPath,
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun SheetCard(
    site: ContinentSite,
    actions: List<Pair<String, () -> Unit>>,
    firstActionGhost: Boolean,
    leadingAvatar: Pair<String, String?>?,
    wonderArtAssetPath: String?,
    onClose: () -> Unit,
) {
    val closeCd = stringResource(R.string.world_sheet_close)
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(WorldSceneColors.sheetSurface)
            .semantics { paneTitle = site.name },
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            if (wonderArtAssetPath != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WorldSceneColors.sheetSurface)
                        .border(
                            0.75.dp,
                            WorldSceneColors.sheetBody.copy(alpha = 0.12f),
                            RoundedCornerShape(12.dp),
                        ),
                ) {
                    BundledArtImage(
                        assetPath = wonderArtAssetPath,
                        maxEdgeDp = 360.dp,
                        contentScale = ContentScale.Crop,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                    BundledArtImage(
                        assetPath = BundledArt.stampAssetPath(StampArt.POSTAGE_SKY),
                        maxEdgeDp = 42.dp,
                        contentScale = ContentScale.Fit,
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 8.dp, bottom = 8.dp)
                            .size(38.dp)
                            .rotate(-6f),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            if (leadingAvatar != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(end = 36.dp),
                ) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .border(2.dp, WorldSceneColors.gold.copy(alpha = 0.72f), CircleShape),
                    ) {
                        CharacterAvatar(
                            name = leadingAvatar.first,
                            avatarPath = leadingAvatar.second,
                            size = 52.dp,
                        )
                    }
                    Text(
                        site.name,
                        color = WorldSceneColors.sheetTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    site.name,
                    color = WorldSceneColors.sheetTitle,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                site.body,
                color = WorldSceneColors.sheetBody,
                fontSize = 13.sp,
                lineHeight = 22.sp,
                modifier = Modifier.padding(
                    top = if (leadingAvatar != null) 8.dp else 4.dp,
                    end = if (wonderArtAssetPath != null || leadingAvatar != null) 0.dp else 32.dp,
                ),
            )
            if (actions.isNotEmpty()) {
                Row(Modifier.padding(top = 10.dp)) {
                    ActionButton(actions[0].first, actions[0].second, ghost = firstActionGhost)
                    actions.getOrNull(1)?.let {
                        Box(Modifier.width(10.dp))
                        ActionButton(it.first, it.second, ghost = true)
                    }
                }
            }
        }
        val closeBoxModifier = if (wonderArtAssetPath != null) {
            // 明信片内缩为 top=14dp / end=18dp；48dp 触达盒取 top=12dp / end=16dp，
            // 使居中的 28dp 磨砂圆钮正好落在明信片右上角内侧 8dp×8dp（与右下邮票 8dp 边距镜像对称，不骑框边）。
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 16.dp)
                .size(48.dp)
                .clickableScale(role = Role.Button, onClick = onClose)
        } else {
            Modifier
                .align(Alignment.TopEnd)
                .size(48.dp)
                .clickableScale(role = Role.Button, onClick = onClose)
        }
        Box(closeBoxModifier) {
            if (wonderArtAssetPath != null) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(WorldSceneColors.sheetSurface.copy(alpha = 0.90f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.60f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "✕",
                        color = WorldSceneColors.sheetClose,
                        fontSize = 15.sp,
                        modifier = Modifier.semantics { contentDescription = closeCd },
                    )
                }
            } else {
                Text(
                    "✕",
                    color = WorldSceneColors.sheetClose,
                    fontSize = 18.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .semantics { contentDescription = closeCd },
                )
            }
        }
    }
}

/**
 * 站点卡动作胶囊（§4.6/§4.7）：[ghost]=false = 主样式（135° 渐变 #C99A86→#BE8A76·文字 #2E2925·白高光叠层·
 * demo 大陆 sheet .act 字节等价）；[ghost]=true = 幽灵胶囊（透明底 + 描边 1.5dp #BE8A76·文字 #8A5A48）。
 * 均 13sp SemiBold·内边距 18/8·clickableScale + 48dp 触达。
 */
@Composable
private fun ActionButton(label: String, onClick: () -> Unit, ghost: Boolean) {
    Box(
        Modifier
            .sizeIn(minHeight = 48.dp)
            .clickableScale(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        val body: @Composable () -> Unit = {
            Text(
                label,
                color = if (ghost) WorldSceneColors.ghostText else WorldSceneColors.sheetTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        if (ghost) {
            Box(Modifier.clip(AppShapes.full).border(1.5.dp, WorldSceneColors.ghostStroke, AppShapes.full)) { body() }
        } else {
            Box(Modifier.clip(AppShapes.full).background(Brush.linearGradient(listOf(ActStart, ActEnd)))) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(Brush.linearGradient(0f to Color.White.copy(alpha = 0.28f), 0.42f to Color.Transparent)),
                )
                body()
            }
        }
    }
}
