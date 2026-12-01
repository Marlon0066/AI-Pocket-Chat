package com.situ.aichat.ui.liuli.pet

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetGrowthStage
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.pet.PetWalkDuration
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliDialog
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliSheetShell
import com.situ.aichat.ui.liuli.designsystem.LiuliSwitch
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.pet.PetAppearanceSheetContent
import com.situ.aichat.ui.pet.WalkStartSheetBody
import com.situ.aichat.ui.theme.LocalIsDarkTheme

/**
 * 琉璃 2.0 脸宠物弹层集（外观抽屉 + 散步出门准备底片）。
 * 严守双脸边界：零 import 暖陶 `App*` 组件；必须在 `LiuliGlassHost.content` 内调用以获得真玻璃采样。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliPetAppearanceSheet(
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
    val dark = LocalIsDarkTheme.current
    val onGlass = LiuliTheme.onGlass
    var confirmRestore by remember { mutableStateOf(false) }

    LiuliSheetShell(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.pet_appearance_title),
        onClose = onDismiss,
    ) {
        PetAppearanceSheetContent(
            species = species,
            growthStage = growthStage,
            selectedFinish = selectedFinish,
            selectedCoatId = selectedCoatId,
            cardShape = LiuliShapes.medium,
            cardFill = LiuliMaterials.chipFill(dark),
            cardStroke = LiuliMaterials.cardRim(dark),
            primaryTextColor = onGlass.primary,
            secondaryTextColor = onGlass.secondary,
            onSelectFinish = onSelectFinish,
            onSelectCoat = onSelectCoat,
            auraSwitch = {
                LiuliSwitch(checked = auraEnabled, onCheckedChange = { onToggleAura() })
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
        LiuliDialog(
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

/** 琉璃 2.0 脸出门散步准备底片（必须在 `LiuliGlassHost.content` 内调用）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliWalkStartSheet(
    pet: CharacterPetEntity,
    characterName: String,
    onConfirm: (duration: PetWalkDuration, companionName: String?, snackItemId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val onGlass = LiuliTheme.onGlass
    val haptics = LocalAppHaptics.current
    var duration by remember { mutableStateOf(PetWalkDuration.EXPLORE) }
    var withCompanion by remember { mutableStateOf(false) }
    var snackId by remember { mutableStateOf<String?>(null) }

    LiuliSheetShell(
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
            cardShape = LiuliShapes.medium,
            cardFill = LiuliMaterials.chipFill(dark),
            cardStroke = LiuliMaterials.cardRim(dark),
            primaryText = onGlass.primary,
            secondaryText = onGlass.secondary,
            onDurationChange = { duration = it },
            onWithCompanionChange = { withCompanion = it },
            onSnackChange = { snackId = it },
            ctaSlot = {
                LiuliButton(
                    onClick = {
                        haptics.heavy()
                        onConfirm(duration, if (withCompanion) characterName.ifBlank { null } else null, snackId)
                    },
                    style = LiuliButtonStyle.Prominent,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.pet_walk_start_cta))
                }
            },
        )
    }
}
