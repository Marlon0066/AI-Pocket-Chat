package com.situ.aichat.ui.liuli.pet

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.pet.NoPetView
import com.situ.aichat.ui.pet.PetDetailSheet
import com.situ.aichat.ui.pet.PetDetailUiState
import com.situ.aichat.ui.pet.PetDetailViewModel
import com.situ.aichat.ui.pet.PetHabitatSystemBarsEffect
import com.situ.aichat.ui.pet.PetJournalTab
import com.situ.aichat.ui.pet.PetMoodType
import com.situ.aichat.ui.pet.RenameDialog
import com.situ.aichat.ui.pet.WalkSettlementDialog
import com.situ.aichat.ui.pet.web.Pet3DStageController
import com.situ.aichat.ui.pet.web.Pet3DStageView
import com.situ.aichat.ui.pet.web.PetWebData
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import java.time.LocalTime

/**
 * 宠物详情主屏（琉璃 2.0 脸）：`LiuliGlassHost` 包裹同色影棚渐变兜底盒 + 全屏离线 Three.js 3D 舞台，
 * 悬浮玻璃顶栏/状态胶囊/养护浮岛落于 `overlay`，`LiuliPetAppearanceSheet` 严格在 `content` 内调用以获得真玻璃采样。
 * 公开形参列表与 `SkinnedPetDetailScreen` 严格锁定不变。
 */
@Composable
fun LiuliPetDetailScreen(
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
            pet != null -> LiuliPetContent(pet, state, viewModel, onBack, onOpenShop, onOpenInventory)
            else -> NoPetView(state.adoptionProgress, state.canAdopt, onBack, onAdopt)
        }
    }
}

@Composable
private fun LiuliPetContent(
    pet: CharacterPetEntity,
    state: PetDetailUiState,
    viewModel: PetDetailViewModel,
    onBack: () -> Unit,
    onOpenShop: () -> Unit,
    onOpenInventory: () -> Unit,
) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    val haptics = LocalAppHaptics.current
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

    PetHabitatSystemBarsEffect(stageIsDark = dark || timeBucket == "night")

    LaunchedEffect(pet.uuid, pet.metadata.walkStartTime) { viewModel.checkWalkCompletion() }

    // 保留三条触觉水位守卫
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

    val studioGradient = remember(timeBucket, dark) { liuliStudioBackdrop(timeBucket, dark) }

    LiuliGlassHost(
        modifier = Modifier.fillMaxSize(),
        content = {
            // 铺一层与当前 3D 影棚同色的不透明底盒垫在 WebView 下方，供跨窗口 Haze 抽屉采样真实色调
            Box(Modifier.fillMaxSize().background(studioGradient))

            Pet3DStageView(
                pet = pet,
                skin = "liuli",
                timeBucket = timeBucket,
                isDark = dark,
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

            // PITFALLS §2 #25：LiuliSheetShell 必须在 LiuliGlassHost 的 content 内调用，绝不放 overlay 或宿主外
            if (showAppearanceSheet) {
                LiuliPetAppearanceSheet(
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
                LiuliWalkStartSheet(
                    pet = pet,
                    characterName = state.characterName,
                    onConfirm = { dur, comp, snack ->
                        showWalkStartSheet = false
                        viewModel.startWalkWithOptions(dur, comp, snack)
                    },
                    onDismiss = { showWalkStartSheet = false },
                )
            }
        },
        overlay = {
            LiuliPetHabitatOverlays(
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
        },
    )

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

private fun liuliStudioBackdrop(timeBucket: String, dark: Boolean): Brush {
    val stops = when {
        dark || timeBucket == "night" -> listOf(Color(0xFF141B30), Color(0xFF101628), Color(0xFF0A0F1D))
        timeBucket == "morning" -> listOf(Color(0xFFECF4FF), Color(0xFFE2ECFA), Color(0xFFCCDCF4))
        timeBucket == "sunset" -> listOf(Color(0xFFF2E2F8), Color(0xFFE4CAE8), Color(0xFFC7ACDA))
        else -> listOf(Color(0xFFF0F5FC), Color(0xFFE1EBF8), Color(0xFFC7DAF2))
    }
    return Brush.verticalGradient(stops)
}
