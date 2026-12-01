package com.situ.aichat.ui.pet

import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetEquipSlot
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.metadata
import com.situ.aichat.ui.components.AppMotion
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.pet.web.Pet3DStageView
import com.situ.aichat.ui.pet.web.PetWebData
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import java.time.LocalTime

/** 商店实时 3D 临时试穿覆盖槽（纯内存态，绝不写库、绝不覆盖真实 3D 证件照缓存）。 */
data class PetTryOnOverrides(
    val headAccId: String? = null,
    val neckAccId: String? = null,
    val backAccId: String? = null,
    val propAccId: String? = null,
    val previewingItemName: String? = null,
) {
    val hasAny: Boolean
        get() = headAccId != null || neckAccId != null || backAccId != null || propAccId != null

    fun isPreviewing(item: PetItem): Boolean {
        val key = item.meshKey ?: return false
        return when (item.equipSlot) {
            PetEquipSlot.HEAD -> headAccId == key
            PetEquipSlot.NECK -> neckAccId == key
            PetEquipSlot.BACK -> backAccId == key
            PetEquipSlot.PROP -> propAccId == key
            null -> false
        }
    }

    /** 合成纯内存预览实体（不落库）。 */
    fun applyTo(pet: CharacterPetEntity): CharacterPetEntity {
        if (!hasAny) return pet
        val base = PetAppearanceCatalog.resolve(pet)
        val merged = pet.metadata.copy(
            equippedHeadId = headAccId ?: base.headAccId,
            equippedNeckId = neckAccId ?: base.neckAccId,
            equippedBackId = backAccId ?: base.backAccId,
            equippedPropId = propAccId ?: base.propAccId,
        )
        return pet.copy(petMetadataJson = PetJson.encodeMetadata(merged))
    }
}

/**
 * 商店与背包顶部共用的可折叠 3D 实时试穿舞台卡片（固定位于列表/网格上方，严禁放进 Lazy item）。
 * 始终传入 `captureSnapshotsEnabled = false` 防止未购试穿覆盖宠物真实证件照缓存。
 */
@Composable
internal fun PetTryOnStageCard(
    pet: CharacterPetEntity,
    skin: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
    overrides: PetTryOnOverrides = PetTryOnOverrides(),
    onResetPreview: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val isDark = LocalIsDarkTheme.current
    val haptics = LocalAppHaptics.current
    val reduceMotion = rememberReduceMotion()
    val context = LocalContext.current
    val lowPower = remember(context) {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }
    val timeBucket = remember { PetWebData.timeOfDayBucket(LocalTime.now().hour) }
    val previewPet = remember(pet.speciesRaw, pet.growthStageRaw, pet.petMetadataJson, overrides) {
        overrides.applyTo(pet)
    }

    val stageHeight by animateDpAsState(
        targetValue = if (expanded) 210.dp else 48.dp,
        animationSpec = if (reduceMotion) snap() else tween(240, easing = AppMotion.EaseOut),
        label = "petTryOnStageHeight",
    )
    val shape = if (skin == "liuli") RoundedCornerShape(22.dp) else AppShapes.large

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stageHeight)
            .clip(shape)
            .background(colors.surface.raised.copy(alpha = if (skin == "liuli") 0.72f else 0.94f))
            .border(0.5.dp, colors.surface.stroke, shape),
    ) {
        if (expanded) {
            Pet3DStageView(
                pet = previewPet,
                skin = skin,
                timeBucket = timeBucket,
                isDark = isDark,
                mood = PetMoodType.HAPPY,
                isNapping = false,
                isWalking = false,
                cameraLocked = false,
                actionToken = 0,
                actionName = null,
                reduceMotion = reduceMotion,
                lowPower = lowPower,
                onTapZone = {},
                onRubPulse = {},
                onRubComplete = {},
                onSnapshotsCaptured = { _, _, _, _ -> },
                modifier = Modifier.fillMaxSize(),
                captureSnapshotsEnabled = false,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(role = Role.Button) {
                        haptics.selection()
                        onToggleExpanded()
                    }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = overrides.previewingItemName?.let { stringResource(R.string.pet_tryon_previewing, it) }
                        ?: "${pet.name} · 3D 实时试穿舞台",
                    style = AppTypography.caption,
                    color = colors.text.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.pet_tryon_expand),
                    style = AppTypography.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent.text,
                )
            }
        }

        if (expanded) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (overrides.hasAny && onResetPreview != null) {
                    StageOverlayPill(
                        label = stringResource(R.string.pet_tryon_reset),
                        accent = true,
                        onClick = {
                            haptics.selection()
                            onResetPreview()
                        },
                    )
                }
                StageOverlayPill(
                    label = stringResource(R.string.pet_tryon_collapse),
                    accent = false,
                    onClick = {
                        haptics.selection()
                        onToggleExpanded()
                    },
                )
            }

            overrides.previewingItemName?.let { previewName ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(AppShapes.full)
                        .background(colors.accent.container.copy(alpha = 0.94f))
                        .border(0.5.dp, colors.accent.primary.copy(alpha = 0.35f), AppShapes.full)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.pet_tryon_previewing, previewName),
                        style = AppTypography.caption,
                        fontWeight = FontWeight.Medium,
                        color = colors.accent.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StageOverlayPill(label: String, accent: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(AppShapes.full)
                .background(if (accent) colors.accent.container.copy(alpha = 0.94f) else colors.surface.raised.copy(alpha = 0.88f))
                .border(0.5.dp, colors.surface.stroke, AppShapes.full)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(
                text = label,
                style = AppTypography.caption,
                fontWeight = FontWeight.Medium,
                color = if (accent) colors.accent.text else colors.text.primary,
            )
        }
    }
}
