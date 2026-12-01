package com.situ.aichat.ui.pet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.situ.aichat.R
import com.situ.aichat.data.local.entity.CharacterPetEntity
import com.situ.aichat.pet.PetGrowthStage
import com.situ.aichat.pet.PetGrowthThresholds
import com.situ.aichat.pet.PetItemCatalog
import com.situ.aichat.pet.PetItemKind
import com.situ.aichat.pet.PetMilestones
import com.situ.aichat.pet.PetTrickMilestones
import com.situ.aichat.pet.PetWalkService
import com.situ.aichat.pet.growthStage
import com.situ.aichat.pet.metadata
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppProgressBar
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class PetJournalTab { OVERVIEW, CO_PARENT, POSTCARDS, STAMPS }

private val journalTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)

private fun formatJournalTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(journalTimeFormatter)

private fun touchZoneLabel(raw: String): String = when (raw) {
    "head" -> "小脑袋"
    "cheek" -> "小下巴"
    "belly" -> "小肚皮"
    "tail" -> "小尾巴"
    else -> "轻抚互动"
}

private fun coParentActionBadge(kind: String): String = when (kind) {
    "feed" -> "投喂"
    "clean" -> "擦洗"
    "play" -> "陪伴玩耍"
    "heal" -> "温柔安顿"
    "adopt" -> "共同领养"
    else -> "照看"
}

@Composable
internal fun PetJournalCard(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(AppShapes.medium)
            .background(AppTheme.colors.surface.sunken)
            .padding(14.dp),
    ) { content() }
}

@Composable
internal fun PetJournalOverviewSection(pet: CharacterPetEntity, trends: PetStatusTrends, characterName: String) {
    val colors = AppTheme.colors
    val daysTogether = ((System.currentTimeMillis() - pet.adoptedDate) / 86_400_000L).toInt().coerceAtLeast(0) + 1
    PetJournalCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            JournalInfoItem("$daysTogether", "在一起", "天")
            JournalInfoItem("${pet.totalInteractions}", "互动", "次")
            JournalInfoItem("${pet.growthPoints}", "成长值", "")
        }
    }
    PetJournalCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val petC = colors.pet
            JournalStatusRow(stringResource(R.string.pet_stat_satiety_soft), 100 - pet.hunger, petC.satiety, trends.hunger)
            JournalStatusRow(stringResource(R.string.pet_stat_clean_soft), pet.cleanliness, petC.cleanliness, trends.cleanliness)
            JournalStatusRow(stringResource(R.string.pet_stat_mood_soft), pet.happiness, petC.mood, trends.happiness)
            JournalStatusRow(stringResource(R.string.pet_stat_energy_soft), pet.health, petC.health, trends.health)
        }
    }
    PetJournalCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val threshold = PetGrowthThresholds.threshold(pet.growthStage)
            val next = PetGrowthThresholds.nextStage(pet.growthStage)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("成长进度", style = AppTypography.label, fontWeight = FontWeight.Medium, color = colors.text.primary)
                Text(if (next != null) "下一阶段: ${next.displayName}" else "挚友星光期 · 已满级", style = AppTypography.caption, color = colors.text.secondary)
            }
            if (threshold != null) {
                AppProgressBar(progress = (pet.growthPoints.toFloat() / threshold).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
                Text("${pet.growthPoints} / $threshold", style = AppTypography.captionNumeric, color = colors.text.secondary)
            } else {
                AppProgressBar(progress = 1f, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    PetJournalCard {
        val md = pet.metadata
        val tricks = md.learnedTricks
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("技能与习惯", style = AppTypography.label, fontWeight = FontWeight.Medium, color = colors.text.primary)
            val learnedNames = PetTrickMilestones.milestones.filter { tricks.contains(it.trickId) }.map { it.name }
            Text(if (learnedNames.isEmpty()) "还没有学会任何技能" else "已学会：${learnedNames.joinToString("、")}", style = AppTypography.caption, color = colors.text.secondary)
            PetTrickMilestones.milestones.firstOrNull { !tricks.contains(it.trickId) }?.let { nextTrick ->
                AppProgressBar(progress = (md.playCount.toFloat() / nextTrick.plays).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
                Text("下一个技能：${nextTrick.name}（还需玩耍 ${(nextTrick.plays - md.playCount).coerceAtLeast(0)} 次）", style = AppTypography.caption, color = colors.text.secondary)
            }
        }
    }
    PetJournalCard {
        val md = pet.metadata
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.pet_habit_card_title), style = AppTypography.label, fontWeight = FontWeight.Medium, color = colors.text.primary)
            val favKey = md.favoriteTouchZone
            val favCount = md.touchCounts[favKey] ?: 0
            if (favKey.isNotBlank() && favCount > 0) {
                Text(stringResource(R.string.pet_habit_favorite_touch, touchZoneLabel(favKey), favCount), style = AppTypography.secondary, color = colors.accent.text)
            } else {
                Text(stringResource(R.string.pet_habit_none_yet), style = AppTypography.caption, color = colors.text.secondary)
            }
            if (characterName.isNotBlank()) {
                Text(stringResource(R.string.pet_adoption_cert_footer, characterName), style = AppTypography.caption, color = colors.text.tertiary)
            }
        }
    }
}

@Composable
internal fun PetJournalCoParentSection(pet: CharacterPetEntity) {
    val colors = AppTheme.colors
    val notes = pet.metadata.coParentNotes.asReversed()
    if (notes.isEmpty()) {
        PetJournalCard {
            Text(stringResource(R.string.pet_coparent_empty), style = AppTypography.secondary, color = colors.text.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        notes.forEach { note ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(colors.accent.primary))
                PetJournalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.clip(AppShapes.full).background(colors.accent.container).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                Text(coParentActionBadge(note.actionKind), style = AppTypography.caption, color = colors.accent.text)
                            }
                            Text(formatJournalTime(note.timestamp), style = AppTypography.captionNumeric, color = colors.text.tertiary)
                        }
                        Text(note.summary, style = AppTypography.secondary, color = colors.text.primary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PetJournalPostcardsSection(pet: CharacterPetEntity) {
    val colors = AppTheme.colors
    val postcards = pet.metadata.walkPostcards.asReversed()
    val collected = pet.metadata.souvenirs.map { it.name }.toSet()
    val allTypes = PetWalkService.allSouvenirTypes
    var souvenirExpanded by remember { mutableStateOf(false) }

    Text("已收集 ${postcards.size} 张明信片 · ${allTypes.count { collected.contains(it.name) }}/${allTypes.size} 件纪念品", style = AppTypography.caption, color = colors.text.secondary)

    if (postcards.isEmpty()) {
        PetJournalCard {
            Text(stringResource(R.string.pet_postcards_empty), style = AppTypography.secondary, color = colors.text.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            postcards.forEach { pc ->
                Column(
                    Modifier.fillMaxWidth().clip(AppShapes.medium).background(colors.surface.raised).border(0.5.dp, colors.surface.stroke, AppShapes.medium).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${pc.landmarkRegion} · ${pc.landmarkName}", style = AppTypography.label, fontWeight = FontWeight.SemiBold, color = colors.accent.text)
                        Text("${pc.durationMinutes}m · ${formatJournalTime(pc.timestamp)}", style = AppTypography.captionNumeric, color = colors.text.tertiary)
                    }
                    Text(pc.eventDescription, style = AppTypography.secondary, color = colors.text.primary)
                    val tags = buildList {
                        pc.companionName?.let { add("与 $it 同行") }
                        pc.snackName?.let { add("行囊：$it") }
                        if (pc.souvenirName != null) add("${pc.souvenirEmoji.orEmpty()} ${pc.souvenirName}")
                    }
                    if (tags.isNotEmpty()) {
                        Text(tags.joinToString("  ·  "), style = AppTypography.caption, color = colors.text.secondary)
                    }
                }
            }
        }
    }

    val displayItems = if (souvenirExpanded) allTypes else allTypes.take(12)
    PetJournalCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.animateContentSize()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("散步纪念品图鉴", style = AppTypography.label, fontWeight = FontWeight.Medium, color = colors.text.primary)
                Text("${allTypes.count { collected.contains(it.name) }}/${allTypes.size} 件", style = AppTypography.caption, color = colors.text.secondary)
            }
            displayItems.chunked(6).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { type ->
                        val ok = collected.contains(type.name)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (ok) type.emoji else "❓", fontSize = 20.sp, modifier = Modifier.alpha(if (ok) 1f else 0.3f))
                            Text(if (ok) type.name else "???", fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (ok) colors.text.secondary else colors.text.tertiary)
                        }
                    }
                    repeat(6 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (allTypes.size > 12) {
                AppButton(style = AppButtonStyle.Text, onClick = { souvenirExpanded = !souvenirExpanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (souvenirExpanded) "收起" else "查看全部", style = AppTypography.caption, color = colors.accent.text)
                    Icon(if (souvenirExpanded) AppActionIcons.ChevronUp else AppActionIcons.ChevronDown, null, tint = colors.accent.text, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun PetJournalStampsSection(pet: CharacterPetEntity) {
    val colors = AppTheme.colors
    val md = pet.metadata
    val ownedEq = md.petInventory.owned.keys.count { PetItemCatalog.find(it)?.kind == PetItemKind.EQUIPPABLE }
    val achieved = PetMilestones.achievedIDs(
        daysSinceAdoption = PetMilestones.daysSinceAdoption(pet.adoptedDate, System.currentTimeMillis()),
        totalInteractions = pet.totalInteractions,
        tricksCount = md.learnedTricks.size,
        souvenirCount = md.souvenirs.size,
        isSpecial = pet.growthStage == PetGrowthStage.SPECIAL,
        playCount = md.playCount,
        growthPoints = pet.growthPoints,
        coParentCount = md.coParentNotes.size,
        ownedEquippableCount = ownedEq,
        walkPostcardCount = md.walkPostcards.size,
    )
    PetJournalCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("成长纪念章", style = AppTypography.label, fontWeight = FontWeight.Medium, color = colors.text.primary)
                Text("已点亮 ${achieved.size} / ${PetMilestones.all.size} 枚", style = AppTypography.captionNumeric, color = colors.accent.text)
            }
            AppProgressBar(progress = achieved.size.toFloat() / PetMilestones.all.size, modifier = Modifier.fillMaxWidth())
        }
    }
    PetMilestones.MilestoneCategory.entries.forEach { cat ->
        val items = PetMilestones.all.filter { it.category == cat }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(cat.displayName, style = AppTypography.caption, fontWeight = FontWeight.SemiBold, color = colors.text.secondary)
            items.chunked(4).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { m ->
                        val done = m.id in achieved
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(AppShapes.small)
                                .background(if (done) colors.accent.container else colors.surface.sunken)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(m.emoji, fontSize = 20.sp, modifier = Modifier.alpha(if (done) 1f else 0.28f))
                            Text(m.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (done) colors.text.primary else colors.text.tertiary)
                            if (!done && m.unlockHint.isNotBlank()) {
                                Text(m.unlockHint, fontSize = 8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.text.tertiary)
                            }
                        }
                    }
                    repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun JournalInfoItem(value: String, label: String, unit: String) {
    val colors = AppTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = AppTypography.titleSmall, color = colors.text.primary)
            if (unit.isNotEmpty()) Text(unit, style = AppTypography.caption, color = colors.text.secondary)
        }
        Text(label, style = AppTypography.caption, color = colors.text.secondary)
    }
}

@Composable
private fun JournalStatusRow(label: String, value: Int, color: Color, trend: StatusTrend) {
    val colors = AppTheme.colors
    val clamped = value.coerceIn(0, 100)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 13.sp, color = colors.text.primary, modifier = Modifier.width(46.dp))
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth(clamped / 100f).height(8.dp).clip(RoundedCornerShape(50)).background(color))
        }
        when (trend) {
            StatusTrend.UP -> Icon(Icons.Filled.ArrowUpward, "上升", tint = colors.status.onSuccess, modifier = Modifier.size(13.dp))
            StatusTrend.DOWN -> Icon(Icons.Filled.ArrowDownward, "下降", tint = colors.accent.text, modifier = Modifier.size(13.dp))
            StatusTrend.STABLE -> Spacer(Modifier.size(13.dp))
        }
        Text("$clamped", fontSize = 11.sp, color = colors.text.secondary, modifier = Modifier.width(28.dp))
    }
}
