package com.situ.aichat.ui.liuli.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.ui.components.BundledArtImage
import com.situ.aichat.ui.components.contentMaxWidth
import com.situ.aichat.ui.designsystem.AppNavIcons
import com.situ.aichat.ui.designsystem.AppPanelIcons
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.Palette
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTileTone
import com.situ.aichat.ui.liuli.designsystem.liuliAccentFill
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.home.LiuliIconTile
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import com.situ.aichat.util.BundledArt

private val PRIMARY_BUTTON_PADDING = PaddingValues(horizontal = 18.dp, vertical = 12.dp)

/** 首启欢迎引导五页卡面子组件（琉璃脸·Haze 2.1 卷一 §4.4）：全自绘图标 + 半透明卡 + 渐变徽标。 */
@Composable
private fun LiuliOnboardingPage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .contentMaxWidth()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun LiuliOnboardingHeroArt(
    pageIndex: Int,
    compact: Boolean,
    fallback: @Composable () -> Unit = {},
) {
    val assetPath = BundledArt.onboardingAssetPath(pageIndex) ?: return
    val colors = AppTheme.colors
    val maxWidth = if (compact) 224.dp else 264.dp
    val corner = if (compact) 18.dp else 22.dp
    val maxEdge = if (compact) 240.dp else 280.dp
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .clip(shape)
            .background(colors.surface.sunken)
            .border(0.75.dp, colors.surface.stroke, shape),
        contentAlignment = Alignment.Center,
    ) {
        BundledArtImage(
            assetPath = assetPath,
            maxEdgeDp = maxEdge,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            contentDescription = null,
            fallback = fallback,
        )
    }
}

@Composable
internal fun LiuliWelcomePage() {
    val colors = AppTheme.colors
    LiuliOnboardingPage {
        LiuliOnboardingHeroArt(
            pageIndex = 0,
            compact = false,
            fallback = {
                Box(
                    modifier = Modifier.size(96.dp).liuliAccentFill(RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppNavIcons.Chat, contentDescription = null, tint = Palette.White, modifier = Modifier.size(44.dp))
                }
            },
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = AppTypography.titleLarge.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.W700),
            color = colors.text.primary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = AppTypography.titleMedium,
            color = colors.accent.text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_description),
            style = AppTypography.listPreview,
            color = colors.text.secondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun LiuliExperiencePage() {
    val dark = LocalIsDarkTheme.current
    LiuliOnboardingPage {
        LiuliOnboardingHeroArt(pageIndex = 1, compact = true)
        Spacer(Modifier.height(14.dp))
        LiuliOnboardingPageTitle(R.string.onboarding_experience_title, R.string.onboarding_experience_subtitle)
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LiuliFeatureCard(AppNavIcons.Contacts, LiuliTileTone.Lilac, R.string.onboarding_feature_multi_character_title, R.string.onboarding_feature_multi_character_detail, dark)
            LiuliFeatureCard(AppNavIcons.Chat, LiuliTileTone.Sky, R.string.onboarding_feature_chat_title, R.string.onboarding_feature_chat_detail, dark)
            LiuliFeatureCard(AppPanelIcons.Call, LiuliTileTone.Mint, R.string.onboarding_feature_voice_title, R.string.onboarding_feature_voice_detail, dark)
        }
    }
}

@Composable
internal fun LiuliGrowthPage() {
    val dark = LocalIsDarkTheme.current
    LiuliOnboardingPage {
        LiuliOnboardingHeroArt(pageIndex = 2, compact = true)
        Spacer(Modifier.height(14.dp))
        LiuliOnboardingPageTitle(R.string.onboarding_growth_title, R.string.onboarding_growth_subtitle)
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.group, dark).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LiuliHighlightRow("🌱", R.string.onboarding_growth_personality_title, R.string.onboarding_growth_personality_detail)
            LiuliHighlightRow("💝", R.string.onboarding_growth_relationship_title, R.string.onboarding_growth_relationship_detail)
            LiuliHighlightRow("🧠", R.string.onboarding_growth_memory_title, R.string.onboarding_growth_memory_detail)
            LiuliHighlightRow("📸", R.string.onboarding_growth_social_title, R.string.onboarding_growth_social_detail)
        }
    }
}

@Composable
internal fun LiuliStartPage(onContinue: () -> Unit) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    LiuliOnboardingPage {
        LiuliOnboardingHeroArt(pageIndex = 3, compact = true)
        Spacer(Modifier.height(14.dp))
        LiuliOnboardingPageTitle(R.string.onboarding_start_title, R.string.onboarding_start_subtitle)
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.group, dark).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LiuliStepRow(1, R.string.onboarding_step_1)
            LiuliStepRow(2, R.string.onboarding_step_2)
            LiuliStepRow(3, R.string.onboarding_step_3)
        }
        Spacer(Modifier.height(18.dp))
        LiuliButton(
            onClick = onContinue,
            style = LiuliButtonStyle.Prominent,
            contentPadding = PRIMARY_BUTTON_PADDING,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.onboarding_start_button), style = AppTypography.bodyEmphasis) }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.onboarding_disclaimer),
            style = AppTypography.caption,
            color = colors.text.secondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun LiuliReliabilityPage(onGoToSettings: () -> Unit, onLater: () -> Unit) {
    val colors = AppTheme.colors
    val dark = LocalIsDarkTheme.current
    LiuliOnboardingPage {
        LiuliOnboardingHeroArt(pageIndex = 4, compact = true)
        Spacer(Modifier.height(14.dp))
        LiuliOnboardingPageTitle(R.string.onboarding_reliability_title, R.string.onboarding_reliability_subtitle)
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.group, dark).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LiuliHighlightRow("🔋", R.string.bg_battery_title, R.string.bg_battery_desc)
            LiuliHighlightRow("🚀", R.string.bg_autostart_title, R.string.bg_autostart_desc)
        }
        Spacer(Modifier.height(18.dp))
        LiuliButton(
            onClick = onGoToSettings,
            style = LiuliButtonStyle.Prominent,
            contentPadding = PRIMARY_BUTTON_PADDING,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.bg_action_open_settings), style = AppTypography.bodyEmphasis) }
        Spacer(Modifier.height(6.dp))
        LiuliButton(onClick = onLater, style = LiuliButtonStyle.Text, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.onboarding_reliability_later))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.onboarding_reliability_footnote),
            style = AppTypography.caption,
            color = colors.text.secondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ColumnScope.LiuliOnboardingPageTitle(titleRes: Int, subtitleRes: Int) {
    val colors = AppTheme.colors
    Text(
        text = stringResource(titleRes),
        style = AppTypography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
        color = colors.text.primary,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = stringResource(subtitleRes),
        style = AppTypography.listPreview,
        color = colors.text.secondary,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun LiuliFeatureCard(icon: ImageVector, tone: LiuliTileTone, titleRes: Int, detailRes: Int, dark: Boolean) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.medium, dark).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiuliIconTile(icon = icon, tone = tone)
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(titleRes), style = AppTypography.bodyEmphasis, color = colors.text.primary)
            Text(stringResource(detailRes), style = AppTypography.secondary, color = colors.text.secondary)
        }
    }
}

@Composable
private fun LiuliHighlightRow(emoji: String, titleRes: Int, detailRes: Int) {
    val colors = AppTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(emoji, fontSize = 24.sp, modifier = Modifier.width(34.dp), textAlign = TextAlign.Center)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(titleRes), style = AppTypography.bodyEmphasis, color = colors.text.primary)
            Text(stringResource(detailRes), style = AppTypography.secondary, color = colors.text.secondary)
        }
    }
}

@Composable
private fun LiuliStepRow(step: Int, textRes: Int) {
    val colors = AppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(modifier = Modifier.size(28.dp).liuliAccentFill(CircleShape), contentAlignment = Alignment.Center) {
            Text("$step", color = Palette.White, style = AppTypography.label.copy(fontWeight = FontWeight.Bold))
        }
        Text(stringResource(textRes), style = AppTypography.listPreview, color = colors.text.primary)
    }
}
