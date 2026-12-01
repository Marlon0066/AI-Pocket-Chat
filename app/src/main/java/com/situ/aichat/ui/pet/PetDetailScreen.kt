package com.situ.aichat.ui.pet

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetGrowthService
import com.situ.aichat.pet.growthStage
import com.situ.aichat.pet.metadata
import com.situ.aichat.pet.species
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.pet.web.Pet3DStageController
import com.situ.aichat.ui.pet.web.Pet3DStageView
import com.situ.aichat.ui.pet.web.PetWebData
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import java.time.LocalTime

/**
 * 宠物详情主屏（暖陶脸）：全屏离线 Three.js 3D 潮玩治愈舞台 + 悬浮轻态顶栏/状态胶囊/养护坞 +
 * 外观与质感抽屉（默认植绒毛绒）。公开形参列表与 `SkinnedPetDetailScreen` 严格锁定不变。
 */
@Composable
fun PetDetailScreen(
    onBack: () -> Unit,
    onAdopt: () -> Unit,
    onOpenShop: () -> Unit,
    onOpenInventory: () -> Unit,
    pendingReaction: String? = null,
    onReactionConsumed: () -> Unit = {},
    viewModel: PetDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pet = state.pet

    DisposableEffect(Unit) {
        onDispose { viewModel.saveTrendSnapshot() }
    }

    LaunchedEffect(pendingReaction) {
        if (pendingReaction != null) {
            viewModel.showCustomReaction(pendingReaction)
            onReactionConsumed()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AppLoadingRing(size = AppLoadingRingSize.Large)
            }
            pet != null -> PetContent(pet, state, viewModel, onBack, onOpenShop, onOpenInventory)
            else -> NoPetView(state.adoptionProgress, state.canAdopt, onBack, onAdopt)
        }
    }
}

@Composable
private fun PetContent(
    pet: CharacterPetEntity,
    state: PetDetailUiState,
    viewModel: PetDetailViewModel,
    onBack: () -> Unit,
    onOpenShop: () -> Unit,
    onOpenInventory: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalAppHaptics.current
    val isDark = LocalIsDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val lowPower = remember(context) {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }
    val timeBucket = remember { PetWebData.timeOfDayBucket(LocalTime.now().hour) }
    val isWalking = pet.metadata.walkStartTime != null
    val mood = if (isWalking) PetMoodType.HAPPY else PetMoodType.from(pet)
    val resolvedAppearance = remember(pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson) {
        PetAppearanceCatalog.resolve(pet)
    }

    var stageController by remember { mutableStateOf<Pet3DStageController?>(null) }
    var showRename by remember { mutableStateOf(false) }
    var detailSheetTab by remember { mutableStateOf<PetJournalTab?>(null) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showWalkStartSheet by remember { mutableStateOf(false) }

    PetHabitatSystemBarsEffect(stageIsDark = isDark || timeBucket == "night")

    LaunchedEffect(pet.uuid, pet.metadata.walkStartTime) { viewModel.checkWalkCompletion() }

    // 保留三条触觉水位守卫（进组合播种当前值，防转屏/回栈误重放）
    var seenCelebration by remember { mutableIntStateOf(state.celebrationHapticToken) }
    LaunchedEffect(state.celebrationHapticToken) {
        if (state.celebrationHapticToken > seenCelebration) {
            seenCelebration = state.celebrationHapticToken
            haptics.success()
        }
    }
    var seenCareMedium by remember { mutableIntStateOf(state.careMediumHapticToken) }
    LaunchedEffect(state.careMediumHapticToken) {
        if (state.careMediumHapticToken > seenCareMedium) {
            seenCareMedium = state.careMediumHapticToken
            haptics.medium()
        }
    }
    var seenAchievement by remember { mutableIntStateOf(state.achievementHapticToken) }
    LaunchedEffect(state.achievementHapticToken) {
        if (state.achievementHapticToken > seenAchievement) {
            seenAchievement = state.achievementHapticToken
            haptics.success()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Pet3DStageView(
            pet = pet,
            skin = "warm",
            timeBucket = timeBucket,
            isDark = isDark,
            mood = mood,
            isNapping = state.isNapping,
            isWalking = isWalking,
            cameraLocked = state.cameraLocked,
            actionToken = state.pending3DActionToken,
            actionName = state.pending3DActionName,
            reduceMotion = reduceMotion,
            lowPower = lowPower,
            onTapZone = { zone ->
                haptics.light()
                viewModel.onTouchZone(zone)
            },
            onRubPulse = { haptics.soft() },
            onRubComplete = { viewModel.onRubReaction() },
            onSnapshotsCaptured = { uuid, hash, p, f ->
                viewModel.onSnapshotsCaptured(uuid, hash, p, f)
            },
            onControllerReady = { stageController = it },
            modifier = Modifier.fillMaxSize(),
        )

        PetHabitatOverlays(
            pet = pet,
            state = state,
            isWalking = isWalking,
            onBack = onBack,
            onOpenRename = { showRename = true },
            onOpenInventory = onOpenInventory,
            onOpenShop = onOpenShop,
            onOpenAppearance = { showAppearanceSheet = true },
            onResetCamera = {
                haptics.light()
                stageController?.resetCamera()
            },
            onToggleCameraLock = {
                haptics.selection()
                viewModel.toggleCameraLock()
            },
            onShowDetail = { detailSheetTab = PetJournalTab.OVERVIEW },
            onFeed = { haptics.medium(); viewModel.care(PetDetailViewModel.CareKind.FEED) },
            onClean = { haptics.light(); viewModel.care(PetDetailViewModel.CareKind.CLEAN) },
            onPlay = { haptics.heavy(); viewModel.care(PetDetailViewModel.CareKind.PLAY) },
            onTreat = { viewModel.treat() },
            onSearch = { viewModel.search() },
            onStartWalk = { haptics.light(); showWalkStartSheet = true },
            onWalkComplete = { viewModel.checkWalkCompletion() },
            onToggleNap = { haptics.selection(); viewModel.toggleNap() },
            onOpenCoParentNotes = {
                haptics.light()
                viewModel.markCoParentNotesRead()
                detailSheetTab = PetJournalTab.CO_PARENT
            },
        )
    }

    if (showAppearanceSheet) {
        PetAppearanceSheet(
            species = pet.species,
            growthStage = pet.growthStage,
            selectedFinish = resolvedAppearance.finish,
            selectedCoatId = resolvedAppearance.coatId,
            auraEnabled = pet.metadata.auraEnabled,
            onSelectFinish = { viewModel.selectFinish(it) },
            onSelectCoat = { viewModel.selectCoat(it) },
            onToggleAura = { viewModel.toggleAura() },
            onDismiss = { showAppearanceSheet = false },
            legacyOriginalSpecies = PetGrowthService.legacyOriginalSpecies(pet),
            onRestoreLegacySpecies = { viewModel.restoreLegacyOriginalSpecies() },
        )
    }
    if (showWalkStartSheet) {
        WalkStartSheet(
            pet = pet,
            characterName = state.characterName,
            onConfirm = { dur, comp, snack ->
                showWalkStartSheet = false
                viewModel.startWalkWithOptions(dur, comp, snack)
            },
            onDismiss = { showWalkStartSheet = false },
        )
    }
    if (showRename) {
        RenameDialog(
            pet.name,
            onConfirm = { viewModel.rename(it); showRename = false },
            onDismiss = { showRename = false },
        )
    }
    detailSheetTab?.let { tab ->
        PetDetailSheet(
            pet = pet,
            trends = viewModel.statusTrends(pet),
            onDismiss = { detailSheetTab = null },
            characterName = state.characterName,
            initialTab = tab,
            onCoParentTabViewed = { viewModel.markCoParentNotesRead() },
        )
    }
    state.walkSettlement?.let { s ->
        WalkSettlementDialog(pet.name, s, onDismiss = { viewModel.dismissWalkSettlement() })
    }
}
