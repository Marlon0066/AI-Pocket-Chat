package com.situ.aichat.ui.liuli.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSnackbarHost
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliButton
import com.situ.aichat.ui.liuli.designsystem.LiuliButtonStyle
import com.situ.aichat.ui.liuli.designsystem.LiuliField
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberScrollCollapsed
import com.situ.aichat.ui.pet.AdoptionBaby3DPreview
import com.situ.aichat.ui.pet.AdoptionCertificateCard
import com.situ.aichat.ui.pet.AdoptionSpeciesAndCoatPicker
import com.situ.aichat.ui.pet.AdoptionStepProgressBar
import com.situ.aichat.ui.pet.HatchingEggCanvas
import com.situ.aichat.ui.pet.PetAdoptionStep
import com.situ.aichat.ui.pet.PetAdoptionViewModel
import com.situ.aichat.ui.pet.hatchPromptText
import com.situ.aichat.ui.pet.suggestedPetNames
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 宠物领养页（琉璃 2.0 脸 · 3 步温暖迎新仪式，严守零 import 暖陶 `App*` 组件）。 */
@Composable
fun LiuliPetAdoptionScreen(
    onClose: () -> Unit,
    viewModel: PetAdoptionViewModel = hiltViewModel(),
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    var step by remember { mutableStateOf(PetAdoptionStep.PICK_SPECIES) }
    var selectedSpecies by remember { mutableStateOf(PetSpecies.CAT) }
    var selectedCoatId by remember { mutableStateOf(PetAppearanceCatalog.defaultCoatId(PetSpecies.CAT)) }
    var hatchTaps by remember { mutableIntStateOf(0) }
    var petName by remember { mutableStateOf("") }

    val dark = LocalIsDarkTheme.current
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val collapsed = rememberScrollCollapsed(scrollState)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fantasyLockedMsg = stringResource(R.string.pet_adoption_fantasy_locked)
    val caregiver = uiState.characterName.ifBlank { "TA" }

    LaunchedEffect(hatchTaps) {
        if (step == PetAdoptionStep.HATCH && hatchTaps >= 3) {
            if (!reduceMotion) delay(450)
            step = PetAdoptionStep.NAME_AND_CERT
        }
    }

    Box(Modifier.fillMaxSize()) {
        LiuliPage(title = "领养宠物", onBack = onClose, collapsed = collapsed) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = LiuliPageGeometry.gutter)
                    .padding(top = LiuliPageGeometry.navRow + 4.dp, bottom = navBottom + LiuliPageGeometry.pageBottom),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LiuliLargeTitle("领养宠物", modifier = Modifier.fillMaxWidth())
                AdoptionStepProgressBar(step)

                when (step) {
                    PetAdoptionStep.PICK_SPECIES -> {
                        Text(stringResource(R.string.pet_adoption_step1_title), style = AppTypography.titleSmall, color = onGlass.primary)
                        AdoptionBaby3DPreview(species = selectedSpecies, coatId = selectedCoatId, skin = "liuli")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .liuliCardMaterial(LiuliShapes.group, dark)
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
                            cardShape = LiuliShapes.medium,
                            cardFill = LiuliMaterials.chipFill(dark),
                            cardStroke = LiuliMaterials.cardRim(dark),
                            primaryText = onGlass.primary,
                            secondaryText = onGlass.secondary,
                            onSelectSpecies = { sp ->
                                selectedSpecies = sp
                                selectedCoatId = PetAppearanceCatalog.defaultCoatId(sp)
                            },
                            onSelectCoat = { selectedCoatId = it },
                            onLockedFantasyClick = { scope.launch { snackbarHostState.showSnackbar(fantasyLockedMsg) } },
                        )
                        LiuliButton(
                            onClick = { hatchTaps = 0; step = PetAdoptionStep.HATCH },
                            style = LiuliButtonStyle.Prominent,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.pet_adoption_hatch_cta))
                        }
                    }

                    PetAdoptionStep.HATCH -> {
                        Spacer(Modifier.height(10.dp))
                        Text("温柔破壳仪式", style = AppTypography.titleSmall, color = onGlass.primary)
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
                        Text(hatchPromptText(hatchTaps), style = AppTypography.secondary, color = onGlass.secondary, textAlign = TextAlign.Center)
                        LiuliButton(
                            onClick = { haptics.success(); step = PetAdoptionStep.NAME_AND_CERT },
                            style = LiuliButtonStyle.Text,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.pet_adoption_hatch_skip))
                        }
                    }

                    PetAdoptionStep.NAME_AND_CERT -> {
                        Text("给小家伙起个名字吧", style = AppTypography.titleSmall, color = onGlass.primary)
                        AdoptionCertificateCard(
                            species = selectedSpecies,
                            coatId = selectedCoatId,
                            petName = petName,
                            characterName = uiState.characterName,
                            cardShape = LiuliShapes.group,
                            cardFill = LiuliMaterials.chipFill(dark),
                            cardStroke = LiuliMaterials.cardRim(dark),
                            primaryText = onGlass.primary,
                            secondaryText = onGlass.secondary,
                        )
                        LiuliField(
                            value = petName,
                            onValueChange = { if (it.length <= 16) petName = it },
                            label = "宠物名字",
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
                                            .background(LiuliMaterials.chipFill(dark))
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(suggestion, style = AppTypography.caption, color = onGlass.primary)
                                    }
                                }
                            }
                        }
                        LiuliButton(
                            onClick = { viewModel.adopt(petName, selectedSpecies, selectedCoatId, onClose) },
                            style = LiuliButtonStyle.Prominent,
                            enabled = petName.trim().isNotEmpty() && !uiState.adopting,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.pet_adoption_finish_cta))
                        }
                    }
                }
            }
        }
        AppSnackbarHost(snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}
