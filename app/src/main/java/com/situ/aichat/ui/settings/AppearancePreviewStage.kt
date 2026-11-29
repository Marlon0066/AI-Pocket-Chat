package com.situ.aichat.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.AppearanceMode
import com.situ.aichat.data.model.GlassTier
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.DarkAppColors
import com.situ.aichat.ui.designsystem.LightAppColors
import com.situ.aichat.ui.designsystem.LiuliDarkAppColors
import com.situ.aichat.ui.designsystem.LiuliLightAppColors
import com.situ.aichat.ui.designsystem.grainSurface
import com.situ.aichat.ui.liuli.designsystem.LiuliAmbientSpec
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.drawLiuliAmbient
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial

private val STAGE_HEIGHT = 136.dp
private val STAGE_SHAPE = RoundedCornerShape(20.dp)
private val BUBBLE_SHAPE = RoundedCornerShape(12.dp)

/**
 * 外观页顶部实时迷你效果橱窗（双脸共享·卷二 §4.6）：
 * 随 [skin] / [mode] / [glassTier] 实时渲染背景（琉璃晨光/暮夜微光晕或暖陶釉纸底）、
 * 顶部迷你悬浮条与左 AI / 右用户示例气泡。零引用 Haze 库（§9 隔离红线）。
 */
@Composable
internal fun AppearancePreviewStage(
    skin: AppSkin,
    mode: AppearanceMode,
    glassTier: GlassTier,
    modifier: Modifier = Modifier,
) {
    val effectiveDark = when (mode) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    val previewColors = when (skin) {
        AppSkin.LIULI -> if (effectiveDark) LiuliDarkAppColors else LiuliLightAppColors
        AppSkin.CLAY -> if (effectiveDark) DarkAppColors else LightAppColors
    }
    val isLiuli = skin == AppSkin.LIULI
    val badgeText = if (isLiuli) {
        stringResource(R.string.appearance_preview_liuli_badge, stringResource(glassTier.labelRes()))
    } else {
        stringResource(R.string.appearance_preview_clay_badge)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(STAGE_HEIGHT)
            .clip(STAGE_SHAPE)
            .border(1.dp, previewColors.surface.stroke, STAGE_SHAPE),
    ) {
        if (isLiuli) {
            val glows = LiuliAmbientSpec.glows(effectiveDark)
            Canvas(Modifier.fillMaxSize()) {
                drawLiuliAmbient(previewColors.surface.base, glows)
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(previewColors.surface.base)
                    .grainSurface(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 顶部迷你悬浮条：琉璃按 glassTier 调透明度模拟磨砂/标准/通透，暖陶走温润釉纸条
            val barAlpha = when {
                !isLiuli -> 0.92f
                glassTier == GlassTier.FROSTED -> if (effectiveDark) 0.88f else 0.92f
                glassTier == GlassTier.STANDARD -> if (effectiveDark) 0.72f else 0.78f
                else -> if (effectiveDark) 0.56f else 0.64f
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isLiuli) {
                            Modifier
                                .clip(LiuliShapes.pill)
                                .background(previewColors.surface.raised.copy(alpha = barAlpha))
                                .border(0.75.dp, previewColors.surface.stroke, LiuliShapes.pill)
                        } else {
                            Modifier
                                .clip(AppShapes.full)
                                .background(previewColors.surface.raised.copy(alpha = barAlpha))
                                .border(0.75.dp, previewColors.surface.stroke, AppShapes.full)
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.appearance_preview_title),
                    style = AppTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = previewColors.text.primary,
                )
                Text(
                    badgeText,
                    style = AppTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = previewColors.accent.text,
                )
            }

            // 左对齐 AI 气泡
            Box(
                modifier = Modifier
                    .then(
                        if (isLiuli) {
                            Modifier.liuliCardMaterial(BUBBLE_SHAPE, effectiveDark)
                        } else {
                            Modifier
                                .clip(BUBBLE_SHAPE)
                                .background(previewColors.bubble.ai)
                                .border(0.75.dp, previewColors.bubble.aiStroke, BUBBLE_SHAPE)
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    stringResource(R.string.appearance_preview_ai_msg),
                    style = AppTypography.secondary.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = previewColors.text.primary,
                )
            }

            // 右对齐用户气泡
            val userStops = listOfNotNull(
                previewColors.bubble.userStart,
                previewColors.bubble.userMid,
                previewColors.bubble.userEnd,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(BUBBLE_SHAPE)
                    .background(Brush.linearGradient(userStops))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    stringResource(R.string.appearance_preview_user_msg),
                    style = AppTypography.secondary.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = previewColors.bubble.onUser,
                )
            }
        }
    }
}
