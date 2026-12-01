package com.situ.aichat.ui.liuli.pet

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBarIcons
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.LiuliTheme
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.pet.PET_WALKING_TEXTS
import com.situ.aichat.ui.pet.PetDetailUiState
import com.situ.aichat.ui.pet.PetHabitatIcons
import com.situ.aichat.ui.pet.WalkCountdownButton
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlin.math.roundToInt

/**
 * 琉璃 2.0 脸 3D 治愈主屏全部悬浮玻璃叠层（顶栏名牌/背包商店、右侧 3 枚工具圆钮、玻璃反应气泡、状态玻璃胶囊、琉璃养护浮岛）。
 * 严守双脸边界：零 import 暖陶 `App*` 组件，全部卡片使用 `liuliCardMaterial` + `LiuliTheme.onGlass`。
 */
@Composable
internal fun BoxScope.LiuliPetHabitatOverlays(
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
    val dark = LocalIsDarkTheme.current
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    val reduceMotion = rememberReduceMotion()

    // 顶部左上：琉璃返回圆钮（触达 48dp / 视觉 40dp）
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .statusBarsPadding()
            .padding(start = AppSpacing.gutterForRoundButton, top = AppSpacing.s)
            .size(48.dp)
            .clickableScale(role = Role.Button, onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(40.dp).liuliCardMaterial(CircleShape, dark),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppTopBarIcons.Back, contentDescription = stringResource(R.string.action_back), tint = onGlass.primary, modifier = Modifier.size(19.dp))
        }
    }

    // 顶部正中：琉璃悬浮名牌胶囊
    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = AppSpacing.s, start = 72.dp, end = 124.dp)
            .liuliCardMaterial(LiuliShapes.pill, dark)
            .clickable(role = Role.Button, onClick = onOpenRename)
            .padding(horizontal = AppSpacing.m, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            Text(pet.name, style = AppTypography.nameTopBar, color = onGlass.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(AppActionIcons.Edit, contentDescription = stringResource(R.string.a11y_rename), tint = onGlass.secondary, modifier = Modifier.size(14.dp))
        }
        Text("${pet.species.displayName} · ${pet.growthStage.displayName}", style = AppTypography.caption, color = onGlass.secondary, maxLines = 1)
    }

    // 顶部右上：背包 | 商店二槽琉璃胶囊
    Row(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(end = AppSpacing.screenGutter, top = AppSpacing.s)
            .height(40.dp)
            .liuliCardMaterial(LiuliShapes.pill, dark),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp).fillMaxHeight().clickableScale(role = Role.Button, onClick = onOpenInventory), contentAlignment = Alignment.Center) {
            Icon(PetHabitatIcons.Backpack, contentDescription = "背包", tint = colors.accent.text, modifier = Modifier.size(20.dp))
        }
        Box(Modifier.width(0.5.dp).height(20.dp).background(LiuliMaterials.divider(dark)))
        Box(Modifier.width(48.dp).fillMaxHeight().clickableScale(role = Role.Button, onClick = onOpenShop), contentAlignment = Alignment.Center) {
            Icon(PetHabitatIcons.Shop, contentDescription = "商店", tint = colors.accent.text, modifier = Modifier.size(20.dp))
        }
    }

    // 右上 3 枚琉璃工具圆钮（外观质感 / 回正视角 / 锁定转盘）
    Column(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(top = 64.dp, end = AppSpacing.gutterForRoundButton),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LiuliToolRoundButton(PetHabitatIcons.Palette, stringResource(R.string.pet_a11y_open_appearance), false, dark, onOpenAppearance)
        LiuliToolRoundButton(PetHabitatIcons.ResetView, stringResource(R.string.pet_a11y_reset_camera), false, dark, onResetCamera)
        LiuliToolRoundButton(
            icon = if (state.cameraLocked) PetHabitatIcons.TurntableLock else PetHabitatIcons.TurntableUnlock,
            desc = stringResource(if (state.cameraLocked) R.string.pet_a11y_unlock_camera else R.string.pet_a11y_lock_camera),
            highlighted = state.cameraLocked,
            dark = dark,
            onClick = onToggleCameraLock,
        )
    }

    // 玻璃反应气泡
    val reactionVisible = state.reactionText != null
    val bubbleAlpha by animateFloatAsState(
        targetValue = if (reactionVisible) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else AppMotion.effectFastSpring(),
        label = "liuliReactionAlpha",
    )
    val bubbleScale by animateFloatAsState(
        targetValue = if (reactionVisible) 1f else 0.86f,
        animationSpec = if (reduceMotion) snap() else AppMotion.gentleSpring(),
        label = "liuliReactionScale",
    )
    var held by remember { mutableStateOf("") }
    LaunchedEffect(state.reactionText) { state.reactionText?.let { held = it } }
    if (bubbleAlpha > 0.01f) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp, start = 64.dp, end = 64.dp)
                .graphicsLayer { alpha = bubbleAlpha; scaleX = bubbleScale; scaleY = bubbleScale }
                .liuliCardMaterial(LiuliShapes.pill, dark)
                .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        ) {
            Text(held, style = AppTypography.secondary, color = onGlass.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    // 里程碑 / 成就队列 Toast
    state.milestoneToast?.let { text ->
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 112.dp, start = AppSpacing.xl, end = AppSpacing.xl)
                .liuliCardMaterial(LiuliShapes.pill, dark)
                .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        ) {
            Text("🏆 $text", style = AppTypography.secondary, fontWeight = FontWeight.Medium, color = colors.accent.text)
        }
    }

    // 底部：未读共育纸条轻胶囊 + 琉璃紧凑状态胶囊 + 琉璃养护浮岛
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = AppSpacing.screenGutter, end = AppSpacing.screenGutter, bottom = AppSpacing.l),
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
                            .liuliCardMaterial(LiuliShapes.pill, dark)
                            .padding(horizontal = AppSpacing.m),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(colors.accent.primary))
                        val prefix = stringResource(R.string.pet_coparent_pill_prefix, note.characterName.ifBlank { state.characterName.ifBlank { "TA" } })
                        Text(
                            text = "💌 $prefix · ${note.summary}",
                            style = AppTypography.caption,
                            color = onGlass.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(AppActionIcons.ChevronRight, contentDescription = null, tint = onGlass.secondary, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        LiuliStatusCapsule(pet = pet, isWalking = isWalking, dark = dark, onClick = onShowDetail)
        Box(Modifier.height(AppSpacing.m))
        LiuliCareDock(
            pet = pet, state = state, dark = dark,
            onFeed = onFeed, onClean = onClean, onPlay = onPlay, onTreat = onTreat, onSearch = onSearch,
            onStartWalk = onStartWalk, onWalkComplete = onWalkComplete, onToggleNap = onToggleNap, onShowDetail = onShowDetail,
        )
    }
}

@Composable
private fun LiuliToolRoundButton(icon: ImageVector, desc: String, highlighted: Boolean, dark: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    Box(
        modifier = Modifier.size(48.dp).clip(CircleShape).clickableScale(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .liuliCardMaterial(CircleShape, dark)
                .then(if (highlighted) Modifier.border(1.5.dp, colors.accent.text, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = desc, tint = if (highlighted) colors.accent.text else onGlass.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun LiuliStatusCapsule(pet: CharacterPetEntity, isWalking: Boolean, dark: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    val need = petNeedHeadline(pet)
    val frac = growthProgressFraction(pet)
    val detailA11y = stringResource(R.string.pet_a11y_open_status_detail)

    Column(
        modifier = Modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .liuliCardMaterial(RoundedCornerShape(28.dp), dark)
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
                color = if (need.action != null) colors.accent.text else onGlass.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.s), verticalAlignment = Alignment.CenterVertically) {
            LiuliDotStat(colors.pet.satiety, stringResource(R.string.pet_stat_satiety_soft), (100 - pet.hunger).coerceIn(0, 100), need.action == PetCareAction.FEED)
            LiuliDotStat(colors.pet.cleanliness, stringResource(R.string.pet_stat_clean_soft), pet.cleanliness.coerceIn(0, 100), need.action == PetCareAction.CLEAN)
            LiuliDotStat(colors.pet.mood, stringResource(R.string.pet_stat_mood_soft), pet.happiness.coerceIn(0, 100), need.action == PetCareAction.PLAY)
            LiuliDotStat(colors.pet.health, stringResource(R.string.pet_stat_energy_soft), pet.health.coerceIn(0, 100), need.action == PetCareAction.TREAT)
            Text(
                text = if (pet.growthStage == PetGrowthStage.SPECIAL) "满级" else "成长 ${(frac * 100).roundToInt()}%",
                style = AppTypography.captionNumeric,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent.text,
            )
        }
    }
}

@Composable
private fun LiuliDotStat(dotColor: Color, label: String, value: Int, urgent: Boolean) {
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Text(
            text = "$label$value",
            style = AppTypography.captionNumeric,
            fontWeight = if (urgent) FontWeight.SemiBold else FontWeight.Normal,
            color = if (urgent) colors.accent.text else onGlass.secondary,
        )
    }
}

@Composable
private fun LiuliCareDock(
    pet: CharacterPetEntity,
    state: PetDetailUiState,
    dark: Boolean,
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
    val onGlass = LiuliTheme.onGlass
    Row(
        modifier = Modifier
            .liuliCardMaterial(RoundedCornerShape(32.dp), dark)
            .padding(horizontal = AppSpacing.l, vertical = AppSpacing.s),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (pet.neglectPhase) {
            PetNeglectPhase.RAN_AWAY -> {
                LiuliDockButton(AppActionIcons.Search, "寻找", state.searchCooldown, false, onSearch)
                val attempts = pet.metadata.searchAttempts
                if (attempts > 0) Text("$attempts/${PetRecoveryThresholds.ATTEMPTS_TO_FIND}", style = AppTypography.captionNumeric, color = onGlass.secondary)
            }
            PetNeglectPhase.SICK -> {
                LiuliDockButton(PetHabitatIcons.Treat, "治疗", state.treatCooldown, false, onTreat)
                LiuliDockButton(PetHabitatIcons.Feed, "喂食", state.feedCooldown, false, onFeed)
                LiuliDockButton(PetHabitatIcons.Clean, "清洁", state.cleanCooldown, false, onClean)
                LiuliDockButton(PetHabitatIcons.Detail, "详情", false, false, onShowDetail)
            }
            else -> {
                LiuliDockButton(PetHabitatIcons.Feed, "喂食", state.feedCooldown, false, onFeed)
                LiuliDockButton(PetHabitatIcons.Clean, "清洁", state.cleanCooldown, false, onClean)
                LiuliDockButton(PetHabitatIcons.Play, "玩耍", state.playCooldown, false, onPlay)
                val startTime = pet.metadata.walkStartTime
                if (startTime != null && PetWalkService.walkState(pet) is PetWalkService.WalkState.Walking) {
                    val durMs = pet.metadata.walkDurationMs.takeIf { it > 0L } ?: PetWalkService.WALK_DURATION_MS
                    WalkCountdownButton(startTime, onWalkComplete, durMs)
                } else {
                    LiuliDockButton(PetHabitatIcons.Walk, "散步", !PetWalkService.canStartWalk(pet), false, onStartWalk)
                }
                LiuliDockButton(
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
private fun LiuliDockButton(icon: ImageVector, label: String, disabled: Boolean, active: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val onGlass = LiuliTheme.onGlass
    Column(
        modifier = Modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .clip(LiuliShapes.small)
            .then(if (disabled) Modifier else Modifier.clickableScale(role = Role.Button, onClick = onClick)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (active) colors.accent.primary.copy(alpha = 0.22f) else colors.accent.container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (disabled) colors.text.tertiary else colors.accent.text, modifier = Modifier.size(22.dp))
        }
        Text(
            text = label,
            style = AppTypography.caption,
            color = if (disabled) colors.text.tertiary else if (active) colors.accent.text else onGlass.secondary,
        )
    }
}
