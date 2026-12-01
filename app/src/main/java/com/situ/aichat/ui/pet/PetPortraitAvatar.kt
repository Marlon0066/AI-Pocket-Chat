package com.situ.aichat.ui.pet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.ui.designsystem.AppTheme

/**
 * 共享圆形 3D 宠物头像（聊天萌宠气泡 / 日记卡天头 / 世界小家与小镇统一单源消费）：
 * 优先渲染 [PetSnapshotStore] 缓存的 3D 证件照（已含 4 槽装扮）；缺缓存时优雅回退
 * [PetAnimationView] 静态首帧（若素材缺失再由其回退柔底 🐾）。
 */
@Composable
fun PetPortraitAvatar(
    petUuid: String,
    appearanceHash: String,
    speciesRaw: String,
    growthStageRaw: String,
    size: Dp,
    modifier: Modifier = Modifier,
    backgroundColor: Color = AppTheme.colors.accent.container,
    borderColor: Color? = AppTheme.colors.accent.primary.copy(alpha = 0.25f),
    borderWidth: Dp = 0.75.dp,
) {
    val context = LocalContext.current
    val snapshotRev by PetSnapshotStore.revision.collectAsStateWithLifecycle()
    val portrait by produceState(
        initialValue = PetSnapshotStore.peekPortrait(petUuid, appearanceHash),
        key1 = petUuid,
        key2 = appearanceHash,
        key3 = snapshotRev,
    ) {
        value = PetSnapshotStore.loadPortrait(context, petUuid, appearanceHash)
    }

    val boxModifier = modifier
        .size(size)
        .clip(CircleShape)
        .background(backgroundColor)
        .then(if (borderColor != null) Modifier.border(borderWidth, borderColor, CircleShape) else Modifier)

    Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
        val img = portrait
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
            )
        } else {
            PetAnimationView(
                speciesRaw = speciesRaw,
                stageRaw = growthStageRaw,
                animationState = PetSpriteManager.AnimationState.IDLE,
                size = size * 0.86f,
                isAnimating = false,
            )
        }
    }
}

@Composable
fun PetPortraitAvatar(
    pet: CharacterPetEntity,
    size: Dp,
    modifier: Modifier = Modifier,
    backgroundColor: Color = AppTheme.colors.accent.container,
    borderColor: Color? = AppTheme.colors.accent.primary.copy(alpha = 0.25f),
    borderWidth: Dp = 0.75.dp,
) {
    val appearanceHash = remember(pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson) {
        PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(pet))
    }
    PetPortraitAvatar(
        petUuid = pet.uuid,
        appearanceHash = appearanceHash,
        speciesRaw = pet.speciesRaw,
        growthStageRaw = pet.growthStageRaw,
        size = size,
        modifier = modifier,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        borderWidth = borderWidth,
    )
}
