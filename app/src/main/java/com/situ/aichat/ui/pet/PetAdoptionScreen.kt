package com.situ.aichat.ui.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSnackbarHost
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTextField
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.grainSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 宠物领养页（暖陶脸 · 3 步温暖迎新仪式：选伙伴与毛色 → 3 次轻点破壳 → 起名与共同领养纪念卡）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetAdoptionScreen(
    onClose: () -> Unit,
    viewModel: PetAdoptionViewModel = hiltViewModel(),
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    var step by remember { mutableStateOf(PetAdoptionStep.PICK_SPECIES) }
    var selectedSpecies by remember { mutableStateOf(PetSpecies.CAT) }
    var selectedCoatId by remember { mutableStateOf(PetAppearanceCatalog.defaultCoatId(PetSpecies.CAT)) }
    var hatchTaps by remember { mutableIntStateOf(0) }
    var petName by remember { mutableStateOf("") }

    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val fantasyLockedMsg = stringResource(R.string.pet_adoption_fantasy_locked)
    val caregiver = uiState.characterName.ifBlank { "TA" }

    LaunchedEffect(hatchTaps) {
        if (step == PetAdoptionStep.HATCH && hatchTaps >= 3) {
            if (!reduceMotion) delay(450)
            step = PetAdoptionStep.NAME_AND_CERT
        }
    }

    Scaffold(
        containerColor = colors.surface.base,
        topBar = { AppTopBar(title = "领养宠物", onBack = onClose) },
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(colors.surface.base)
                .grainSurface()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.screenGutter, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AdoptionStepProgressBar(step)

            when (step) {
                PetAdoptionStep.PICK_SPECIES -> {
                    Text(stringResource(R.string.pet_adoption_step1_title), style = AppTypography.titleSmall, color = colors.text.primary)
                    AdoptionBaby3DPreview(species = selectedSpecies, coatId = selectedCoatId, skin = "warm")
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.medium)
                            .background(colors.accent.container)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "${caregiver}：这只${selectedSpecies.displayName}圆滚滚的，肯定特别黏你～",
                            style = AppTypography.secondary,
                            color = colors.accent.text,
                        )
                    }
                    AdoptionSpeciesAndCoatPicker(
                        selectedSpecies = selectedSpecies,
                        selectedCoatId = selectedCoatId,
                        canChooseFantasy = uiState.canChooseFantasy,
                        cardShape = AppShapes.medium,
                        cardFill = colors.surface.raised,
                        cardStroke = colors.surface.stroke,
                        primaryText = colors.text.primary,
                        secondaryText = colors.text.secondary,
                        onSelectSpecies = { sp ->
                            selectedSpecies = sp
                            selectedCoatId = PetAppearanceCatalog.defaultCoatId(sp)
                        },
                        onSelectCoat = { selectedCoatId = it },
                        onLockedFantasyClick = { scope.launch { snackbarHostState.showSnackbar(fantasyLockedMsg) } },
                    )
                    AppButton(
                        onClick = { hatchTaps = 0; step = PetAdoptionStep.HATCH },
                        style = AppButtonStyle.Primary,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.pet_adoption_hatch_cta))
                    }
                }

                PetAdoptionStep.HATCH -> {
                    Spacer(Modifier.height(12.dp))
                    Text("温柔破壳仪式", style = AppTypography.titleSmall, color = colors.text.primary)
                    HatchingEggCanvas(
                        tapCount = hatchTaps,
                        onTapEgg = {
                            if (hatchTaps < 3) {
                                val next = hatchTaps + 1
                                hatchTaps = next
                                when (next) {
                                    1 -> haptics.light()
                                    2 -> haptics.medium()
                                    else -> haptics.success()
                                }
                            }
                        },
                    )
                    Text(hatchPromptText(hatchTaps), style = AppTypography.secondary, color = colors.text.secondary, textAlign = TextAlign.Center)
                    AppButton(
                        onClick = { haptics.success(); step = PetAdoptionStep.NAME_AND_CERT },
                        style = AppButtonStyle.Text,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.pet_adoption_hatch_skip))
                    }
                }

                PetAdoptionStep.NAME_AND_CERT -> {
                    Text("给小家伙起个名字吧", style = AppTypography.titleSmall, color = colors.text.primary)
                    AdoptionCertificateCard(
                        species = selectedSpecies,
                        coatId = selectedCoatId,
                        petName = petName,
                        characterName = uiState.characterName,
                        cardShape = AppShapes.large,
                        cardFill = colors.surface.raised,
                        cardStroke = colors.surface.stroke,
                        primaryText = colors.text.primary,
                        secondaryText = colors.text.secondary,
                    )
                    AppTextField(
                        value = petName,
                        onValueChange = { if (it.length <= 16) petName = it },
                        label = "宠物名字",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestedPetNames(selectedSpecies).forEach { suggestion ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clickable(role = Role.Button) { haptics.selection(); petName = suggestion },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(AppShapes.full)
                                        .background(colors.surface.sunken)
                                        .border(0.5.dp, colors.surface.stroke, AppShapes.full)
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(suggestion, style = AppTypography.caption, color = colors.text.primary)
                                }
                            }
                        }
                    }
                    AppButton(
                        onClick = { viewModel.adopt(petName, selectedSpecies, selectedCoatId, onClose) },
                        enabled = petName.trim().isNotEmpty() && !uiState.adopting,
                        style = AppButtonStyle.Primary,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.pet_adoption_finish_cta))
                    }
                }
            }
        }
    }
}
