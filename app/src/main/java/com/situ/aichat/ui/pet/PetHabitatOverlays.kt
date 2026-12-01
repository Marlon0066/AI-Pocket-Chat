package com.situ.aichat.ui.pet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetCareAction
import com.situ.aichat.pet.PetGrowthStage
import com.situ.aichat.pet.PetNeglectPhase
import com.situ.aichat.pet.PetRecoveryThresholds
import com.situ.aichat.pet.PetWalkService
import com.situ.aichat.pet.growthProgressFraction
import com.situ.aichat.pet.growthStage
import com.situ.aichat.pet.metadata
import com.situ.aichat.pet.neglectPhase
import com.situ.aichat.pet.petNeedHeadline
import com.situ.aichat.pet.species
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.clickableScale
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal val PET_WALKING_TEXTS = listOf(
    "在公园里走来走去…", "看到一只蝴蝶！", "在草地上打了个滚",
    "好奇地闻来闻去…", "追着落叶跑…", "开心地摇尾巴",
)

/** 暖陶脸 3D 治愈主屏悬浮叠层（顶栏名牌/背包商店、右侧 3 枚工具圆钮、反应气泡/里程碑 Toast、底部状态胶囊 + 养护坞）。 */
@Composable
internal fun BoxScope.PetHabitatOverlays(
    pet: CharacterPetEntity,
    state: PetDetailUiState,
    isWalking: Boolean,
    onBack: () -> Unit,
    onOpenRename: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenShop: () -> Unit,
    onOpenAppearance: () -> Unit,
    onResetCamera: () -> Unit,
    onToggleCameraLock: () -> Unit,
    onShowDetail: () -> Unit,
    onFeed: () -> Unit,
    onClean: () -> Unit,
    onPlay: () -> Unit,
    onTreat: () -> Unit,
    onSearch: () -> Unit,
    onStartWalk: () -> Unit,
    onWalkComplete: () -> Unit,
    onToggleNap: () -> Unit,
    onOpenCoParentNotes: () -> Unit = {},
) {
    val colors = AppTheme.colors
    val reduceMotion = rememberReduceMotion()
    val overlayBg = colors.surface.raised.copy(alpha = 0.88f)

    TopIconButton(
        icon = AppTopBarIcons.Back,
        desc = stringResource(R.string.action_back),
        modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = AppSpacing.gutterForRoundButton, top = AppSpacing.s),
        onClick = onBack,
    )

    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = AppSpacing.s, start = 72.dp, end = 124.dp)
            .clip(AppShapes.full)
            .background(overlayBg)
            .border(0.5.dp, colors.surface.stroke, AppShapes.full)
            .clickable(role = Role.Button, onClick = onOpenRename)
            .padding(horizontal = AppSpacing.m, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            Text(pet.name, style = AppTypography.nameTopBar, color = colors.text.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(AppActionIcons.Edit, contentDescription = stringResource(R.string.a11y_rename), tint = colors.text.secondary, modifier = Modifier.size(14.dp))
        }
        Text("${pet.species.displayName} · ${pet.growthStage.displayName}", style = AppTypography.caption, color = colors.text.secondary, maxLines = 1)
    }

    Row(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(end = AppSpacing.screenGutter, top = AppSpacing.s)
            .height(40.dp)
            .clip(AppShapes.full)
            .background(overlayBg)
            .border(0.5.dp, colors.surface.stroke, AppShapes.full),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp).fillMaxHeight().clickableScale(role = Role.Button, onClick = onOpenInventory), contentAlignment = Alignment.Center) {
            Icon(PetHabitatIcons.Backpack, contentDescription = "背包", tint = colors.accent.text, modifier = Modifier.size(20.dp))
        }
        Box(Modifier.width(0.5.dp).height(20.dp).background(colors.surface.stroke))
        Box(Modifier.width(48.dp).fillMaxHeight().clickableScale(role = Role.Button, onClick = onOpenShop), contentAlignment = Alignment.Center) {
            Icon(PetHabitatIcons.Shop, contentDescription = "商店", tint = colors.accent.text, modifier = Modifier.size(20.dp))
        }
    }

    Column(
        modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 64.dp, end = AppSpacing.gutterForRoundButton),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StageToolRoundButton(PetHabitatIcons.Palette, stringResource(R.string.pet_a11y_open_appearance), false, onOpenAppearance)
        StageToolRoundButton(PetHabitatIcons.ResetView, stringResource(R.string.pet_a11y_reset_camera), false, onResetCamera)
        StageToolRoundButton(
            icon = if (state.cameraLocked) PetHabitatIcons.TurntableLock else PetHabitatIcons.TurntableUnlock,
            desc = stringResource(if (state.cameraLocked) R.string.pet_a11y_unlock_camera else R.string.pet_a11y_lock_camera),
            highlighted = state.cameraLocked,
            onClick = onToggleCameraLock,
        )
    }

    val reactionVisible = state.reactionText != null
    val bubbleAlpha by animateFloatAsState(if (reactionVisible) 1f else 0f, if (reduceMotion) snap() else AppMotion.effectFastSpring(), label = "petReactionAlpha")
    val bubbleScale by animateFloatAsState(if (reactionVisible) 1f else 0.86f, if (reduceMotion) snap() else AppMotion.gentleSpring(), label = "petReactionScale")
    var heldReaction by remember { mutableStateOf("") }
    LaunchedEffect(state.reactionText) { state.reactionText?.let { heldReaction = it } }
    if (bubbleAlpha > 0.01f) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp, start = 64.dp, end = 64.dp)
                .graphicsLayer { alpha = bubbleAlpha; scaleX = bubbleScale; scaleY = bubbleScale }
                .clip(AppShapes.full)
                .background(overlayBg)
                .border(0.5.dp, colors.surface.stroke, AppShapes.full)
                .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        ) {
            Text(heldReaction, style = AppTypography.secondary, color = colors.text.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    state.milestoneToast?.let { text ->
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 112.dp, start = AppSpacing.xl, end = AppSpacing.xl)
                .clip(AppShapes.full)
                .background(colors.accent.container)
                .border(0.5.dp, colors.accent.primary.copy(alpha = 0.30f), AppShapes.full)
                .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        ) {
            Text("🏆 $text", style = AppTypography.secondary, fontWeight = FontWeight.Medium, color = colors.accent.text)
        }
    }

    Column(
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, bottom = AppSpacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val unreadNote = state.unreadCoParentNote
        AnimatedVisibility(
            visible = unreadNote != null,
            enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(220, easing = AppMotion.EaseOut)),
            exit = if (reduceMotion) fadeOut(snap()) else fadeOut(tween(220, easing = AppMotion.EaseOut)),
        ) {
            unreadNote?.let { note ->
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = onOpenCoParentNotes),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 320.dp)
                            .height(36.dp)
                            .clip(AppShapes.full)
                            .background(colors.accent.container)
                            .border(0.5.dp, colors.accent.primary.copy(alpha = 0.35f), AppShapes.full)
                            .padding(horizontal = AppSpacing.m),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                    ) {
                        val prefix = stringResource(R.string.pet_coparent_pill_prefix, note.characterName.ifBlank { state.characterName.ifBlank { "TA" } })
                        Text(
                            text = "💌 $prefix · ${note.summary}",
                            style = AppTypography.caption,
                            color = colors.accent.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = colors.accent.text, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        CompactStatusCapsule(pet = pet, isWalking = isWalking, onClick = onShowDetail)
        Box(Modifier.height(AppSpacing.m))
        ClayCareDock(pet, state, onFeed, onClean, onPlay, onTreat, onSearch, onStartWalk, onWalkComplete, onToggleNap, onShowDetail)
    }
}

@Composable
private fun StageToolRoundButton(icon: ImageVector, desc: String, highlighted: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(Modifier.size(48.dp).clip(CircleShape).clickableScale(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (highlighted) colors.accent.container else colors.surface.raised.copy(alpha = 0.88f))
                .border(if (highlighted) 1.dp else 0.5.dp, if (highlighted) colors.accent.text else colors.surface.stroke, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = desc, tint = if (highlighted) colors.accent.text else colors.text.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun CompactStatusCapsule(pet: CharacterPetEntity, isWalking: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val need = petNeedHeadline(pet)
    val frac = growthProgressFraction(pet)
    val detailA11y = stringResource(R.string.pet_a11y_open_status_detail)

    Column(
        modifier = Modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .clip(AppShapes.large)
            .background(colors.surface.raised.copy(alpha = 0.88f))
            .border(0.5.dp, colors.surface.stroke, AppShapes.large)
            .semantics { contentDescription = detailA11y }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        if (isWalking) {
            val startTime = pet.metadata.walkStartTime ?: 0L
            val idx = (((System.currentTimeMillis() - startTime) / 1000).toInt() / 300).coerceAtLeast(0) % PET_WALKING_TEXTS.size
            Text("正在散步 · ${PET_WALKING_TEXTS[idx]}", style = AppTypography.secondary, fontWeight = FontWeight.Medium, color = colors.accent.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(
                text = "${need.emoji} ${need.headline}",
                style = AppTypography.secondary,
                fontWeight = if (need.action != null) FontWeight.Medium else FontWeight.Normal,
                color = if (need.action != null) colors.accent.text else colors.text.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s), verticalAlignment = Alignment.CenterVertically) {
            MiniDotStat(colors.pet.satiety, stringResource(R.string.pet_stat_satiety_soft), (100 - pet.hunger).coerceIn(0, 100), need.action == PetCareAction.FEED)
            MiniDotStat(colors.pet.cleanliness, stringResource(R.string.pet_stat_clean_soft), pet.cleanliness.coerceIn(0, 100), need.action == PetCareAction.CLEAN)
            MiniDotStat(colors.pet.mood, stringResource(R.string.pet_stat_mood_soft), pet.happiness.coerceIn(0, 100), need.action == PetCareAction.PLAY)
            MiniDotStat(colors.pet.health, stringResource(R.string.pet_stat_energy_soft), pet.health.coerceIn(0, 100), need.action == PetCareAction.TREAT)
            val growthLabel = if (pet.growthStage == PetGrowthStage.SPECIAL) "满级" else "成长 ${(frac * 100).roundToInt()}%"
            Text(growthLabel, style = AppTypography.captionNumeric, fontWeight = FontWeight.SemiBold, color = colors.accent.text)
        }
    }
}

@Composable
private fun MiniDotStat(dotColor: Color, label: String, value: Int, urgent: Boolean) {
    val colors = AppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Text(
            text = "$label$value",
            style = AppTypography.captionNumeric,
            fontWeight = if (urgent) FontWeight.SemiBold else FontWeight.Normal,
            color = if (urgent) colors.accent.text else colors.text.secondary,
        )
    }
}

@Composable
private fun ClayCareDock(
    pet: CharacterPetEntity,
    state: PetDetailUiState,
    onFeed: () -> Unit,
    onClean: () -> Unit,
    onPlay: () -> Unit,
    onTreat: () -> Unit,
    onSearch: () -> Unit,
    onStartWalk: () -> Unit,
    onWalkComplete: () -> Unit,
    onToggleNap: () -> Unit,
    onShowDetail: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .clip(AppShapes.large)
            .background(colors.surface.raised.copy(alpha = 0.88f))
            .border(0.5.dp, colors.surface.stroke, AppShapes.large)
            .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (pet.neglectPhase) {
            PetNeglectPhase.RAN_AWAY -> {
                DockActionButton(AppActionIcons.Search, "寻找", state.searchCooldown, false, onSearch)
                val attempts = pet.metadata.searchAttempts
                if (attempts > 0) Text("$attempts/${PetRecoveryThresholds.ATTEMPTS_TO_FIND}", style = AppTypography.captionNumeric, color = colors.text.secondary)
            }
            PetNeglectPhase.SICK -> {
                DockActionButton(PetHabitatIcons.Treat, "治疗", state.treatCooldown, false, onTreat)
                DockActionButton(PetHabitatIcons.Feed, "喂食", state.feedCooldown, false, onFeed)
                DockActionButton(PetHabitatIcons.Clean, "清洁", state.cleanCooldown, false, onClean)
                DockActionButton(PetHabitatIcons.Detail, "详情", false, false, onShowDetail)
            }
            else -> {
                DockActionButton(PetHabitatIcons.Feed, "喂食", state.feedCooldown, false, onFeed)
                DockActionButton(PetHabitatIcons.Clean, "清洁", state.cleanCooldown, false, onClean)
                DockActionButton(PetHabitatIcons.Play, "玩耍", state.playCooldown, false, onPlay)
                val startTime = pet.metadata.walkStartTime
                if (startTime != null && PetWalkService.walkState(pet) is PetWalkService.WalkState.Walking) {
                    val durMs = pet.metadata.walkDurationMs.takeIf { it > 0L } ?: PetWalkService.WALK_DURATION_MS
                    WalkCountdownButton(startTime, onWalkComplete, durMs)
                } else {
                    DockActionButton(PetHabitatIcons.Walk, "散步", !PetWalkService.canStartWalk(pet), false, onStartWalk)
                }
                DockActionButton(
                    icon = if (state.isNapping) PetHabitatIcons.WakeSun else PetHabitatIcons.NapMoon,
                    label = stringResource(if (state.isNapping) R.string.pet_action_wake else R.string.pet_action_nap),
                    disabled = false,
                    active = state.isNapping,
                    onClick = onToggleNap,
                )
            }
        }
    }
}

@Composable
private fun DockActionButton(icon: ImageVector, label: String, disabled: Boolean, active: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .clip(AppShapes.small)
            .then(if (disabled) Modifier else Modifier.clickableScale(role = Role.Button, onClick = onClick)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(if (active) colors.accent.primary.copy(alpha = 0.20f) else colors.accent.container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (disabled) colors.text.tertiary else colors.accent.text, modifier = Modifier.size(22.dp))
        }
        Text(label, style = AppTypography.caption, color = if (disabled) colors.text.tertiary else if (active) colors.accent.text else colors.text.secondary)
    }
}

/** 保留原签名供 `PetEmptyState.kt` 与暖陶主屏共用（触达 48dp / 视觉 40dp）。 */
@Composable
internal fun TopIconButton(icon: ImageVector, desc: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(modifier = modifier.size(48.dp).clickableScale(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.surface.raised.copy(alpha = 0.88f)).border(0.5.dp, colors.surface.stroke, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = desc, tint = colors.accent.text, modifier = Modifier.size(19.dp))
        }
    }
}

/** 保留原签名兼容，支持按宠物本次散步时长 [durationMs] 倒计时。 */
@Composable
internal fun WalkCountdownButton(
    startTime: Long,
    onComplete: () -> Unit,
    durationMs: Long = PetWalkService.WALK_DURATION_MS,
) {
    val colors = AppTheme.colors
    var remaining by remember(startTime, durationMs) { mutableLongStateOf(durationMs - (System.currentTimeMillis() - startTime)) }
    LaunchedEffect(startTime, durationMs) {
        while (true) {
            val rem = durationMs - (System.currentTimeMillis() - startTime)
            remaining = rem
            if (rem <= 0) { onComplete(); break }
            delay(1000)
        }
    }
    val totalSec = (remaining / 1000).coerceAtLeast(0)
    Column(
        modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.accent.container), contentAlignment = Alignment.Center) {
            Icon(PetHabitatIcons.Walk, contentDescription = stringResource(R.string.a11y_pet_walking), tint = colors.accent.text, modifier = Modifier.size(22.dp))
        }
        Text("${totalSec / 60}:${"%02d".format(totalSec % 60)}", style = AppTypography.captionNumeric, color = colors.accent.text)
    }
}
