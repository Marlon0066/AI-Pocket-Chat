package com.situ.aichat.ui.pet

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetCoatSpec
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetGrowthStage
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppDialog
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppSwitch
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/**
 * 暖陶脸外观与质感抽屉（复用共用内容体 [PetAppearanceSheetContent] + `AppSheet` + `AppSwitch`）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PetAppearanceSheet(
    species: PetSpecies,
    growthStage: PetGrowthStage,
    selectedFinish: PetFinish,
    selectedCoatId: String,
    auraEnabled: Boolean,
    onSelectFinish: (PetFinish) -> Unit,
    onSelectCoat: (String) -> Unit,
    onToggleAura: () -> Unit,
    onDismiss: () -> Unit,
    legacyOriginalSpecies: PetSpecies? = null,
    onRestoreLegacySpecies: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    var confirmRestore by remember { mutableStateOf(false) }

    AppSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.pet_appearance_title),
        onClose = onDismiss,
    ) {
        PetAppearanceSheetContent(
            species = species,
            growthStage = growthStage,
            selectedFinish = selectedFinish,
            selectedCoatId = selectedCoatId,
            cardShape = AppShapes.medium,
            cardFill = colors.surface.sunken,
            cardStroke = colors.surface.stroke,
            primaryTextColor = colors.text.primary,
            secondaryTextColor = colors.text.secondary,
            onSelectFinish = onSelectFinish,
            onSelectCoat = onSelectCoat,
            auraSwitch = {
                AppSwitch(checked = auraEnabled, onCheckedChange = { onToggleAura() })
            },
            legacyOriginalSpecies = legacyOriginalSpecies,
            onRequestRestoreLegacy = if (legacyOriginalSpecies != null && onRestoreLegacySpecies != null) {
                { confirmRestore = true }
            } else {
                null
            },
        )
    }

    if (confirmRestore && legacyOriginalSpecies != null && onRestoreLegacySpecies != null) {
        AppDialog(
            onDismissRequest = { confirmRestore = false },
            title = stringResource(R.string.pet_legacy_restore_title),
            body = stringResource(R.string.pet_legacy_restore_subtitle, legacyOriginalSpecies.displayName),
            confirmText = "恢复为${legacyOriginalSpecies.displayName}",
            onConfirm = {
                confirmRestore = false
                onRestoreLegacySpecies()
                onDismiss()
            },
            dismissText = "再想想",
            onDismiss = { confirmRestore = false },
        )
    }
}

/**
 * 暖陶与琉璃两张脸共用的外观抽屉内容体：
 * - 区块 1：3 物理质感（植绒毛绒 / 哑光瓷偶 / 琉璃镜面）等宽分段卡（高 ≥ 56dp）；
 * - 区块 2：当前物种 3–4 套专属毛色等宽卡（28dp 双色斜拼渐变圆点 + 选中勾标，高 ≥ 64dp）；
 * - 区块 3：仅 `SPECIAL` 满级显示星光光环开关，由调用方填入 `AppSwitch` 或 `LiuliSwitch`；
 * - 区块 4：历史满级被旧版强制变种的老宠物，底部显示免费「恢复原物种」礼遇卡。
 */
@Composable
internal fun PetAppearanceSheetContent(
    species: PetSpecies,
    growthStage: PetGrowthStage,
    selectedFinish: PetFinish,
    selectedCoatId: String,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onSelectFinish: (PetFinish) -> Unit,
    onSelectCoat: (String) -> Unit,
    auraSwitch: @Composable () -> Unit,
    legacyOriginalSpecies: PetSpecies? = null,
    onRequestRestoreLegacy: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val coats = PetAppearanceCatalog.coatsFor(species)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.screenGutter)
            .padding(top = AppSpacing.l)
            .navigationBarsPadding()
            .padding(bottom = AppSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xl),
    ) {
        // 区块 1 · 潮玩质感
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text(
                text = stringResource(R.string.pet_appearance_section_finish),
                style = AppTypography.label,
                color = secondaryTextColor,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.s),
            ) {
                PetFinish.entries.forEach { finish ->
                    val isSelected = finish == selectedFinish
                    val borderWidth = if (isSelected) 1.5.dp else 0.5.dp
                    val borderColor = if (isSelected) colors.accent.primary else cardStroke
                    val bgColor = if (isSelected) colors.accent.container else cardFill
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clip(cardShape)
                            .background(bgColor)
                            .border(borderWidth, borderColor, cardShape)
                            .semantics { selected = isSelected }
                            .clickable(role = Role.RadioButton) {
                                haptics.selection()
                                onSelectFinish(finish)
                            }
                            .padding(horizontal = AppSpacing.s, vertical = AppSpacing.m),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(petFinishLabelRes(finish)),
                            style = AppTypography.secondary,
                            color = if (isSelected) colors.accent.text else primaryTextColor,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 区块 2 · 专属毛色
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text(
                text = stringResource(R.string.pet_appearance_section_coat),
                style = AppTypography.label,
                color = secondaryTextColor,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.s),
            ) {
                coats.forEach { coat ->
                    CoatPaletteCard(
                        coat = coat,
                        isSelected = coat.id == selectedCoatId,
                        cardShape = cardShape,
                        cardFill = cardFill,
                        cardStroke = cardStroke,
                        primaryTextColor = primaryTextColor,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.selection()
                            onSelectCoat(coat.id)
                        },
                    )
                }
            }
        }

        // 区块 3 · SPECIAL 满级星光光环独立开关（非 SPECIAL 隐藏）
        if (growthStage == PetGrowthStage.SPECIAL) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(cardFill)
                    .border(0.5.dp, cardStroke, cardShape)
                    .padding(horizontal = AppSpacing.l, vertical = AppSpacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.m),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    Text(
                        text = stringResource(R.string.pet_appearance_aura_title),
                        style = AppTypography.label,
                        color = primaryTextColor,
                    )
                    Text(
                        text = stringResource(R.string.pet_appearance_aura_subtitle),
                        style = AppTypography.caption,
                        color = secondaryTextColor,
                    )
                }
                auraSwitch()
            }
        }

        // 区块 4 · 老变种宠免费恢复原物种礼遇卡
        if (legacyOriginalSpecies != null && onRequestRestoreLegacy != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.accent.container)
                    .border(0.5.dp, colors.accent.primary.copy(alpha = 0.35f), cardShape)
                    .padding(horizontal = AppSpacing.l, vertical = AppSpacing.m),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.s),
            ) {
                Text(
                    text = stringResource(R.string.pet_legacy_restore_title),
                    style = AppTypography.label,
                    color = colors.accent.text,
                )
                Text(
                    text = stringResource(R.string.pet_legacy_restore_subtitle, legacyOriginalSpecies.displayName),
                    style = AppTypography.caption,
                    color = secondaryTextColor,
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(AppShapes.full)
                        .background(colors.accent.primary)
                        .clickable(role = Role.Button) {
                            haptics.selection()
                            onRequestRestoreLegacy()
                        }
                        .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "恢复为${legacyOriginalSpecies.displayName}",
                        style = AppTypography.secondary,
                        color = colors.accent.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoatPaletteCard(
    coat: PetCoatSpec,
    isSelected: Boolean,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryTextColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val borderWidth = if (isSelected) 1.5.dp else 0.5.dp
    val borderColor = if (isSelected) colors.accent.primary else cardStroke
    val bgColor = if (isSelected) colors.accent.container else cardFill

    Box(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(cardShape)
            .background(bgColor)
            .border(borderWidth, borderColor, cardShape)
            .semantics { selected = isSelected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.s),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(coat.primaryHex), Color(coat.secondaryHex))))
                    .border(0.5.dp, cardStroke, CircleShape),
            )
            Text(
                text = stringResource(petCoatLabelRes(coat.species, coat.id)),
                style = AppTypography.caption,
                color = if (isSelected) colors.accent.text else primaryTextColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isSelected) {
            Icon(
                imageVector = AppActionIcons.Check,
                contentDescription = null,
                tint = colors.accent.text,
                modifier = Modifier.align(Alignment.TopEnd).size(14.dp),
            )
        }
    }
}

@StringRes
internal fun petFinishLabelRes(finish: PetFinish): Int = when (finish) {
    PetFinish.FLOCKED -> R.string.pet_finish_flocked
    PetFinish.PORCELAIN -> R.string.pet_finish_porcelain
    PetFinish.VINYL -> R.string.pet_finish_vinyl
}

@StringRes
internal fun petCoatLabelRes(species: PetSpecies, coatId: String): Int = when (species) {
    PetSpecies.CAT -> when (coatId) {
        "silver" -> R.string.pet_coat_cat_silver
        "calico" -> R.string.pet_coat_cat_calico
        "snow" -> R.string.pet_coat_cat_snow
        else -> R.string.pet_coat_cat_ginger
    }
    PetSpecies.DOG -> when (coatId) {
        "bichon" -> R.string.pet_coat_dog_bichon
        "corgi" -> R.string.pet_coat_dog_corgi
        "golden" -> R.string.pet_coat_dog_golden
        else -> R.string.pet_coat_dog_shiba
    }
    PetSpecies.RABBIT -> when (coatId) {
        "almond" -> R.string.pet_coat_rabbit_almond
        "mist" -> R.string.pet_coat_rabbit_mist
        else -> R.string.pet_coat_rabbit_snowlop
    }
    PetSpecies.HAMSTER -> when (coatId) {
        "triline" -> R.string.pet_coat_hamster_triline
        "silverfox" -> R.string.pet_coat_hamster_silverfox
        else -> R.string.pet_coat_hamster_pudding
    }
    PetSpecies.DRAGON -> when (coatId) {
        "peach" -> R.string.pet_coat_dragon_peach
        "starlight" -> R.string.pet_coat_dragon_starlight
        else -> R.string.pet_coat_dragon_matcha
    }
    PetSpecies.UNICORN -> when (coatId) {
        "lavender" -> R.string.pet_coat_unicorn_lavender
        "dawnrose" -> R.string.pet_coat_unicorn_dawnrose
        else -> R.string.pet_coat_unicorn_pearl
    }
    PetSpecies.SPIRIT -> when (coatId) {
        "amber" -> R.string.pet_coat_spirit_amber
        "moonlilac" -> R.string.pet_coat_spirit_moonlilac
        else -> R.string.pet_coat_spirit_dewdrop
    }
}
