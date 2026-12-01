package com.situ.aichat.ui.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCatalog
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetWalkDuration
import com.situ.aichat.pet.metadata
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography

/** 暖陶版出门散步准备底片（15/30 分两档 + 独行/AI 同行 + 可选行囊零食）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalkStartSheet(
    pet: CharacterPetEntity,
    characterName: String,
    onConfirm: (duration: PetWalkDuration, companionName: String?, snackItemId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    var duration by remember { mutableStateOf(PetWalkDuration.EXPLORE) }
    var withCompanion by remember { mutableStateOf(false) }
    var snackId by remember { mutableStateOf<String?>(null) }

    AppSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.pet_walk_sheet_title),
        onClose = onDismiss,
    ) {
        WalkStartSheetBody(
            pet = pet,
            characterName = characterName,
            duration = duration,
            withCompanion = withCompanion,
            snackId = snackId,
            cardShape = AppShapes.medium,
            cardFill = colors.surface.sunken,
            cardStroke = colors.surface.stroke,
            primaryText = colors.text.primary,
            secondaryText = colors.text.secondary,
            onDurationChange = { duration = it },
            onWithCompanionChange = { withCompanion = it },
            onSnackChange = { snackId = it },
            ctaSlot = {
                AppButton(
                    onClick = {
                        haptics.heavy()
                        onConfirm(duration, if (withCompanion) characterName.ifBlank { null } else null, snackId)
                    },
                    style = AppButtonStyle.Primary,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.pet_walk_start_cta))
                }
            },
        )
    }
}

/** 暖陶与琉璃共用出门准备内容体（不依赖暖陶 `AppButton`/`AppSheet`，由调用方传入外壳与主按钮）。 */
@Composable
internal fun WalkStartSheetBody(
    pet: CharacterPetEntity,
    characterName: String,
    duration: PetWalkDuration,
    withCompanion: Boolean,
    snackId: String?,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    secondaryText: Color,
    onDurationChange: (PetWalkDuration) -> Unit,
    onWithCompanionChange: (Boolean) -> Unit,
    onSnackChange: (String?) -> Unit,
    ctaSlot: @Composable () -> Unit,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val ownedSnacks: List<Pair<PetItem, Int>> = remember(pet.petMetadataJson) {
        val inv = pet.metadata.petInventory
        inv.owned.entries.mapNotNull { (id, qty) ->
            val item = PetItemCatalog.find(id)
            if (item != null && item.category == PetItemCategory.FOOD && qty > 0) item to qty else null
        }.sortedBy { it.first.price }
    }
    val caregiver = characterName.ifBlank { "TA" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.screenGutter)
            .padding(top = AppSpacing.m)
            .navigationBarsPadding()
            .padding(bottom = AppSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.l),
    ) {
        // 区块 1 · 散步时长（15 / 30 分）
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text(stringResource(R.string.pet_walk_duration_section), style = AppTypography.label, color = secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                WalkOptionCard(
                    title = stringResource(R.string.pet_walk_duration_15),
                    subtitle = "轻松散心 · 轻量收获",
                    selected = duration == PetWalkDuration.SHORT,
                    minHeight = 56.dp,
                    cardShape = cardShape,
                    cardFill = cardFill,
                    cardStroke = cardStroke,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    modifier = Modifier.weight(1f),
                    onClick = { haptics.selection(); onDurationChange(PetWalkDuration.SHORT) },
                )
                WalkOptionCard(
                    title = stringResource(R.string.pet_walk_duration_30),
                    subtitle = "深度探索 · 丰厚拾宝",
                    selected = duration == PetWalkDuration.EXPLORE,
                    minHeight = 56.dp,
                    cardShape = cardShape,
                    cardFill = cardFill,
                    cardStroke = cardStroke,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    modifier = Modifier.weight(1f),
                    onClick = { haptics.selection(); onDurationChange(PetWalkDuration.EXPLORE) },
                )
            }
        }

        // 区块 2 · 谁带它出门
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
            Text(stringResource(R.string.pet_walk_companion_section), style = AppTypography.label, color = secondaryText)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                WalkOptionCard(
                    title = stringResource(R.string.pet_walk_companion_solo),
                    subtitle = "独自闲逛世界地标",
                    selected = !withCompanion,
                    minHeight = 52.dp,
                    cardShape = cardShape,
                    cardFill = cardFill,
                    cardStroke = cardStroke,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    modifier = Modifier.weight(1f),
                    onClick = { haptics.selection(); onWithCompanionChange(false) },
                )
                WalkOptionCard(
                    title = stringResource(R.string.pet_walk_companion_with, caregiver),
                    subtitle = "心情额外 +4 · 双人游记",
                    selected = withCompanion,
                    minHeight = 52.dp,
                    cardShape = cardShape,
                    cardFill = cardFill,
                    cardStroke = cardStroke,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    modifier = Modifier.weight(1f),
                    onClick = { haptics.selection(); onWithCompanionChange(true) },
                )
            }
        }

        // 区块 3 · 行囊零食（仅背包有零食时显示）
        if (ownedSnacks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.s)) {
                Text(stringResource(R.string.pet_walk_snack_section), style = AppTypography.label, color = secondaryText)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.s),
                ) {
                    WalkSnackChip(
                        label = stringResource(R.string.pet_walk_snack_none),
                        selected = snackId == null,
                        cardFill = cardFill,
                        cardStroke = cardStroke,
                        primaryText = primaryText,
                        onClick = { haptics.selection(); onSnackChange(null) },
                    )
                    ownedSnacks.forEach { (item, qty) ->
                        WalkSnackChip(
                            label = "${item.name} ×$qty (+8心情)",
                            selected = snackId == item.id,
                            cardFill = cardFill,
                            cardStroke = cardStroke,
                            primaryText = primaryText,
                            onClick = { haptics.selection(); onSnackChange(if (snackId == item.id) null else item.id) },
                        )
                    }
                }
            }
        }

        if (pet.metadata.dailyWalkCount >= 3) {
            Text(
                text = stringResource(R.string.pet_walk_leisure_hint),
                style = AppTypography.caption,
                color = colors.accent.text,
            )
        }

        ctaSlot()
    }
}

@Composable
private fun WalkOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    minHeight: androidx.compose.ui.unit.Dp,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    secondaryText: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val borderWidth = if (selected) 1.5.dp else 0.5.dp
    val borderColor = if (selected) colors.accent.primary else cardStroke
    val bgColor = if (selected) colors.accent.container else cardFill
    Column(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(cardShape)
            .background(bgColor)
            .border(borderWidth, borderColor, cardShape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = AppSpacing.m, vertical = AppSpacing.s),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = AppTypography.secondary, fontWeight = FontWeight.SemiBold, color = if (selected) colors.accent.text else primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = AppTypography.caption, color = secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WalkSnackChip(
    label: String,
    selected: Boolean,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(AppShapes.full)
                .background(if (selected) colors.accent.container else cardFill)
                .border(if (selected) 1.5.dp else 0.5.dp, if (selected) colors.accent.primary else cardStroke, AppShapes.full)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(label, style = AppTypography.caption, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) colors.accent.text else primaryText)
        }
    }
}
