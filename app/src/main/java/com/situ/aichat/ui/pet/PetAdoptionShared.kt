package com.situ.aichat.ui.pet

import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetAppearanceCatalog
import com.situ.aichat.pet.PetFinish
import com.situ.aichat.pet.PetJson
import com.situ.aichat.pet.PetMetadata
import com.situ.aichat.pet.PetSpecies
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.clickableScale
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.pet.web.Pet3DStageView
import com.situ.aichat.ui.pet.web.PetWebData
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 3 步温暖迎新仪式步骤枚举（彻底替代旧 5 道考题）。 */
internal enum class PetAdoptionStep { PICK_SPECIES, HATCH, NAME_AND_CERT }

internal val FANTASY_SPECIES = listOf(PetSpecies.DRAGON, PetSpecies.UNICORN, PetSpecies.SPIRIT)

internal fun suggestedPetNames(species: PetSpecies): List<String> = when (species) {
    PetSpecies.CAT -> listOf("奶团", "橘子汽水", "小年糕")
    PetSpecies.DOG -> listOf("焦糖布丁", "旺财球", "小豆包")
    PetSpecies.RABBIT -> listOf("云朵", "糯米团", "白桃")
    PetSpecies.HAMSTER -> listOf("花生米", "圆滚滚", "核桃酥")
    PetSpecies.DRAGON -> listOf("青芽", "暖星", "小琥珀")
    PetSpecies.UNICORN -> listOf("月光露", "星芒", "微风")
    PetSpecies.SPIRIT -> listOf("晨露", "萤火", "丁香")
}

@Composable
internal fun AdoptionStepProgressBar(step: PetAdoptionStep, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val idx = step.ordinal
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(PetAdoptionStep.entries.size) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(AppShapes.full)
                    .background(if (i <= idx) colors.accent.primary else colors.surface.sunken),
            )
        }
    }
}

@Composable
internal fun AdoptionBaby3DPreview(
    species: PetSpecies,
    coatId: String,
    skin: String,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val isDark = LocalIsDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val context = LocalContext.current
    val lowPower = remember(context) {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }
    val timeBucket = remember { PetWebData.timeOfDayBucket(LocalTime.now().hour) }
    val previewPet = remember(species, coatId) {
        CharacterPetEntity(
            uuid = "adoption-preview-${species.raw}",
            name = species.displayName,
            speciesRaw = species.raw,
            isHiddenSpecies = species.isHidden,
            growthStageRaw = "baby",
            petMetadataJson = PetJson.encodeMetadata(PetMetadata(coatId = coatId, finishId = PetFinish.FLOCKED.raw)),
            characterUuid = "preview",
        )
    }
    val shape = if (skin == "liuli") RoundedCornerShape(22.dp) else AppShapes.large
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(shape)
            .background(colors.surface.raised.copy(alpha = 0.9f))
            .border(0.5.dp, colors.surface.stroke, shape),
    ) {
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
    }
}

@Composable
internal fun AdoptionSpeciesAndCoatPicker(
    selectedSpecies: PetSpecies,
    selectedCoatId: String,
    canChooseFantasy: Boolean,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    secondaryText: Color,
    onSelectSpecies: (PetSpecies) -> Unit,
    onSelectCoat: (String) -> Unit,
    onLockedFantasyClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val haptics = LocalAppHaptics.current

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.m)) {
        PetSpecies.normalSpecies.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { sp ->
                    val sel = sp == selectedSpecies
                    AdoptionSpeciesTile(
                        species = sp,
                        selected = sel,
                        locked = false,
                        cardShape = cardShape,
                        cardFill = cardFill,
                        cardStroke = cardStroke,
                        primaryText = primaryText,
                        modifier = Modifier.weight(1f),
                        onClick = { haptics.selection(); onSelectSpecies(sp) },
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.pet_adoption_fantasy_section), style = AppTypography.label, color = secondaryText)
                if (!canChooseFantasy) {
                    Text(stringResource(R.string.pet_adoption_fantasy_locked), style = AppTypography.caption, color = colors.text.tertiary)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FANTASY_SPECIES.forEach { sp ->
                    val sel = sp == selectedSpecies
                    AdoptionSpeciesTile(
                        species = sp,
                        selected = sel,
                        locked = !canChooseFantasy,
                        cardShape = cardShape,
                        cardFill = cardFill,
                        cardStroke = cardStroke,
                        primaryText = primaryText,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (canChooseFantasy) {
                                haptics.selection()
                                onSelectSpecies(sp)
                            } else {
                                haptics.light()
                                onLockedFantasyClick()
                            }
                        },
                    )
                }
            }
        }

        val coats = PetAppearanceCatalog.coatsFor(selectedSpecies)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            coats.forEach { coat ->
                val sel = coat.id == selectedCoatId
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(AppShapes.full)
                        .background(if (sel) colors.accent.container else cardFill)
                        .border(if (sel) 1.5.dp else 0.5.dp, if (sel) colors.accent.primary else cardStroke, AppShapes.full)
                        .clickable(role = Role.RadioButton) { haptics.selection(); onSelectCoat(coat.id) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(coat.primaryHex), Color(coat.secondaryHex))))
                            .border(0.5.dp, cardStroke, CircleShape),
                    )
                    Text(
                        text = stringResource(petCoatLabelRes(coat.species, coat.id)),
                        style = AppTypography.caption,
                        color = if (sel) colors.accent.text else primaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun AdoptionSpeciesTile(
    species: PetSpecies,
    selected: Boolean,
    locked: Boolean,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(cardShape)
            .background(if (selected) colors.accent.container else cardFill)
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) colors.accent.primary else cardStroke, cardShape)
            .alpha(if (locked) 0.52f else 1f)
            .clickableScale(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (locked) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.text.tertiary, modifier = Modifier.size(14.dp))
            }
            Text(
                text = species.displayName,
                style = AppTypography.secondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.accent.text else primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Step 2：3 次轻点温柔破壳蛋巢 Canvas（随点击次数递增 1/2/3 道星光裂痕 + 轻晃幅度）。 */
@Composable
internal fun HatchingEggCanvas(tapCount: Int, onTapEgg: () -> Unit) {
    val colors = AppTheme.colors
    val reduceMotion = rememberReduceMotion()
    val maxAngle = 2.5f + tapCount * 3.5f
    val infinite = rememberInfiniteTransition(label = "hatchEgg")
    val animTilt by infinite.animateFloat(
        initialValue = -maxAngle,
        targetValue = maxAngle,
        animationSpec = infiniteRepeatable(tween((1400 - tapCount * 220).coerceAtLeast(500), easing = EaseInOut), RepeatMode.Reverse),
        label = "hatchTilt",
    )
    val tilt = if (reduceMotion) 0f else animTilt
    val eggTop = if (colors.isDark) colors.text.primary else colors.surface.raised
    val eggBottom = if (colors.isDark) colors.pet.satiety else colors.accent.container

    Box(
        modifier = Modifier.size(200.dp).clickable(role = Role.Button, onClick = onTapEgg),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.minDimension
            val cx = size.width / 2f
            drawOval(color = colors.surface.scrim.copy(alpha = 0.10f), topLeft = Offset(cx - s * 0.32f, s * 0.82f), size = Size(s * 0.64f, s * 0.10f))
            drawOval(
                brush = Brush.verticalGradient(listOf(colors.pet.satiety, colors.accent.text)),
                topLeft = Offset(cx - s * 0.42f, s * 0.62f),
                size = Size(s * 0.84f, s * 0.28f),
            )
            rotate(degrees = tilt, pivot = Offset(cx, s * 0.66f)) {
                drawOval(
                    brush = Brush.verticalGradient(listOf(eggTop, eggBottom)),
                    topLeft = Offset(cx - s * 0.22f, s * 0.15f),
                    size = Size(s * 0.44f, s * 0.56f),
                )
                if (tapCount >= 1) {
                    val p1 = Path().apply {
                        moveTo(cx - s * 0.04f, s * 0.30f)
                        lineTo(cx + s * 0.03f, s * 0.37f)
                        lineTo(cx - s * 0.02f, s * 0.43f)
                    }
                    drawPath(p1, color = colors.accent.primary, style = Stroke(width = s * 0.018f, cap = StrokeCap.Round))
                }
                if (tapCount >= 2) {
                    val p2 = Path().apply {
                        moveTo(cx + s * 0.08f, s * 0.34f)
                        lineTo(cx + s * 0.02f, s * 0.42f)
                        lineTo(cx + s * 0.10f, s * 0.49f)
                    }
                    drawPath(p2, color = colors.pet.satiety, style = Stroke(width = s * 0.018f, cap = StrokeCap.Round))
                }
                if (tapCount >= 3) {
                    drawCircle(color = colors.accent.primary.copy(alpha = 0.35f), radius = s * 0.24f, center = Offset(cx, s * 0.42f))
                }
            }
        }
    }
}

internal fun hatchPromptText(tapCount: Int): String = when (tapCount) {
    0 -> "轻轻点一点蛋壳，唤醒小家伙吧"
    1 -> "呀，里面轻轻动了一下！再点一下"
    else -> "暖光透出来啦！最后轻点一下破壳"
}

/** Step 3：共同领养纪念卡（双人署名）。 */
@Composable
internal fun AdoptionCertificateCard(
    species: PetSpecies,
    coatId: String,
    petName: String,
    characterName: String,
    cardShape: RoundedCornerShape,
    cardFill: Color,
    cardStroke: Color,
    primaryText: Color,
    secondaryText: Color,
) {
    val colors = AppTheme.colors
    val today = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd")) }
    val caregiver = characterName.ifBlank { "TA" }
    val coatLabel = stringResource(petCoatLabelRes(species, coatId))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardFill)
            .border(0.5.dp, cardStroke, cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PetAnimationView(speciesRaw = species.raw, stageRaw = "baby", animationState = PetSpriteManager.AnimationState.HAPPY, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(petName.trim().ifEmpty { "等待取名的小家伙" }, style = AppTypography.titleSmall, color = primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${species.displayName} · $coatLabel", style = AppTypography.caption, color = colors.accent.text)
                Text("签发日期：$today", style = AppTypography.captionNumeric, color = secondaryText)
            }
        }
        Text(
            text = stringResource(R.string.pet_adoption_cert_footer, caregiver),
            style = AppTypography.caption,
            color = colors.accent.text,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
