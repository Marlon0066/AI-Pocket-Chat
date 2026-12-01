package com.situ.aichat.ui.liuli.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.R
import com.situ.aichat.pet.PetInventoryService
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetItemKind
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.clickableScale
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSnackbarHost
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.gift.GiftColors
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.LiuliSegmented
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import com.situ.aichat.ui.liuli.designsystem.liuliCardMaterial
import com.situ.aichat.ui.liuli.page.LiuliLargeTitle
import com.situ.aichat.ui.liuli.page.LiuliPage
import com.situ.aichat.ui.liuli.page.LiuliPageGeometry
import com.situ.aichat.ui.liuli.page.rememberLargeTitleCollapsed
import com.situ.aichat.ui.pet.PetInventoryViewModel
import com.situ.aichat.ui.pet.PetTryOnStageCard
import com.situ.aichat.ui.pet.petBoostParts
import com.situ.aichat.ui.pet.petEquipSlotTag
import com.situ.aichat.ui.pet.petInventoryConsumeMessage
import com.situ.aichat.ui.pet.petInventoryEquipMessage
import com.situ.aichat.ui.pet.petItemBadgePalette
import com.situ.aichat.ui.pet.petItemIcon
import com.situ.aichat.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 宠物背包（琉璃 2.0 脸 · 顶部可折叠 3D 试穿舞台 + 4 槽独立佩戴 + 免费内置蘑菇夜灯）。 */
@Composable
fun LiuliPetInventoryScreen(
    onClose: () -> Unit,
    onReaction: (String) -> Unit = {},
    viewModel: PetInventoryViewModel = hiltViewModel(),
) {
    val pet by viewModel.pet.collectAsStateWithLifecycle()
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val items = remember(pet, category) { viewModel.displayedItems(pet, category) }
    val foodCount = viewModel.foodCount(pet)
    val costumeCount = viewModel.costumeCount(pet)
    val propCount = viewModel.propCount(pet)
    val starterLampActive = viewModel.isStarterLampActive(pet)

    var cooldownIds by remember { mutableStateOf(emptySet<String>()) }
    var processingEquipId by remember { mutableStateOf<String?>(null) }
    var stageExpanded by remember { mutableStateOf(true) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val appHaptics = LocalAppHaptics.current
    val dark = LocalIsDarkTheme.current
    val listState = rememberLazyListState()
    val collapsed = rememberLargeTitleCollapsed(listState)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        LiuliPage(
            title = "背包",
            onBack = onClose,
            collapsed = collapsed,
            actions = { LiuliCountPill(foodCount + costumeCount + propCount, dark) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = LiuliPageGeometry.gutter)
                    .padding(top = LiuliPageGeometry.navRow + 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiuliLargeTitle("背包")
                pet?.let { currentPet ->
                    PetTryOnStageCard(
                        pet = currentPet,
                        skin = "liuli",
                        expanded = stageExpanded,
                        onToggleExpanded = { stageExpanded = !stageExpanded },
                    )
                }
                LiuliSegmented(
                    options = PetItemCategory.entries,
                    selected = category,
                    label = { cat ->
                        val count = viewModel.countFor(pet, cat)
                        if (count > 0) "${cat.displayName} ×$count" else cat.displayName
                    },
                    onSelect = { viewModel.selectCategory(it) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = 2.dp, bottom = navBottom + LiuliPageGeometry.pageBottom),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (category == PetItemCategory.PROP) {
                        item(key = "starter_lamp") {
                            LiuliStarterLampRow(
                                isActive = starterLampActive,
                                isProcessing = processingEquipId == "starter_lamp",
                                dark = dark,
                                onToggle = {
                                    if (processingEquipId != null) return@LiuliStarterLampRow
                                    val wasActive = starterLampActive
                                    processingEquipId = "starter_lamp"
                                    scope.launch {
                                        val outcome = viewModel.toggleStarterLamp()
                                        processingEquipId = null
                                        if (outcome is PetInventoryService.EquipOutcome.Done) {
                                            appHaptics.success()
                                            snackbarHostState.showSnackbar(if (wasActive) "收起了「暖光蘑菇夜灯」" else "摆上了「暖光蘑菇夜灯」")
                                        } else {
                                            appHaptics.error()
                                        }
                                    }
                                },
                            )
                        }
                    }
                    if (category != PetItemCategory.PROP && items.isEmpty()) {
                        item(key = "empty") { LiuliEmptyInventory(category) }
                    } else {
                        items(items, key = { it.id }) { item ->
                            LiuliInventoryItemRow(
                                item = item,
                                quantity = viewModel.quantityOf(pet, item.id),
                                isEquipped = viewModel.isEquipped(pet, item),
                                isInCooldown = item.id in cooldownIds,
                                isProcessingEquip = processingEquipId == item.id,
                                dark = dark,
                                onPrimaryTap = {
                                    when (item.kind) {
                                        PetItemKind.CONSUMABLE -> {
                                            if (item.id in cooldownIds) return@LiuliInventoryItemRow
                                            cooldownIds = cooldownIds + item.id
                                            scope.launch {
                                                val outcome = viewModel.useConsumable(item)
                                                val ok = outcome is PetInventoryService.ConsumeOutcome.Consumed || outcome is PetInventoryService.ConsumeOutcome.ConsumedOut
                                                if (ok) {
                                                    appHaptics.success()
                                                    onReaction(viewModel.consumeReaction(item.name))
                                                } else appHaptics.error()
                                                snackbarHostState.showSnackbar(petInventoryConsumeMessage(outcome, item))
                                                if (ok) delay(2000)
                                                cooldownIds = cooldownIds - item.id
                                            }
                                        }
                                        PetItemKind.EQUIPPABLE -> {
                                            if (processingEquipId != null) return@LiuliInventoryItemRow
                                            val wasEquipped = viewModel.isEquipped(pet, item)
                                            processingEquipId = item.id
                                            scope.launch {
                                                val outcome = viewModel.toggleEquip(item)
                                                processingEquipId = null
                                                if (outcome is PetInventoryService.EquipOutcome.Done) {
                                                    appHaptics.success()
                                                    onReaction(viewModel.equipReaction(item.name, wasEquipped))
                                                } else appHaptics.error()
                                                snackbarHostState.showSnackbar(petInventoryEquipMessage(outcome, item, wasEquipped))
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        AppSnackbarHost(snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
private fun LiuliStarterLampRow(isActive: Boolean, isProcessing: Boolean, dark: Boolean, onToggle: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.group, dark).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(colors.pet.satiety.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Lightbulb, null, tint = colors.pet.satiety, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pet_prop_starter_lamp_name), style = AppTypography.label, fontWeight = FontWeight.SemiBold, color = colors.text.primary)
                Box(Modifier.clip(AppShapes.full).background(colors.accent.container).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(stringResource(R.string.pet_prop_starter_lamp_badge), style = AppTypography.caption, color = colors.accent.text)
                }
            }
            Text("柔和暖光蘑菇灯，小窝免费自带", style = AppTypography.caption, color = colors.text.secondary, maxLines = 1)
        }
        if (isActive) {
            Box(Modifier.clip(AppShapes.full).background(colors.accent.container).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text("已摆上", style = AppTypography.caption, fontWeight = FontWeight.SemiBold, color = colors.accent.text)
            }
        }
        LiuliActionPill(if (isProcessing) "处理中…" else if (isActive) "收起" else "摆上", !isProcessing, !isActive, dark, onToggle)
    }
}

@Composable
private fun LiuliCountPill(total: Int, dark: Boolean) {
    Row(
        modifier = Modifier.liuliCardMaterial(LiuliShapes.pill, dark).padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Backpack, null, tint = AppTheme.colors.accent.text, modifier = Modifier.size(15.dp))
        Text("$total", style = AppTypography.amount, color = AppTheme.colors.text.primary)
    }
}

@Composable
private fun LiuliInventoryItemRow(
    item: PetItem,
    quantity: Int,
    isEquipped: Boolean,
    isInCooldown: Boolean,
    isProcessingEquip: Boolean,
    dark: Boolean,
    onPrimaryTap: () -> Unit,
) {
    val colors = AppTheme.colors
    val (badgeBg, badgeTint) = petItemBadgePalette(item)
    val slotTag = petEquipSlotTag(item.equipSlot)
    val secondary = when (item.kind) {
        PetItemKind.CONSUMABLE -> petBoostParts(item.statBoosts).joinToString(" · ").ifEmpty { item.subtitle }
        PetItemKind.EQUIPPABLE -> item.subtitle
    }
    Row(
        Modifier.fillMaxWidth().liuliCardMaterial(LiuliShapes.group, dark).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(badgeBg), contentAlignment = Alignment.Center) {
            Icon(petItemIcon(item), null, tint = badgeTint, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = AppTypography.label, fontWeight = FontWeight.SemiBold, color = colors.text.primary, maxLines = 1)
                if (item.isSignature) Icon(Icons.Filled.AutoAwesome, null, tint = GiftColors.Gold, modifier = Modifier.size(13.dp))
                if (slotTag != null) {
                    Box(Modifier.clip(AppShapes.full).background(LiuliMaterials.chipFill(dark)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text(slotTag, style = AppTypography.caption, color = colors.text.secondary)
                    }
                }
            }
            Text(secondary, style = AppTypography.caption, color = colors.text.secondary, maxLines = 1)
        }
        if (item.kind == PetItemKind.CONSUMABLE) {
            Text("×$quantity", style = AppTypography.amount, color = colors.text.secondary)
            LiuliActionPill(if (isInCooldown) "使用中…" else "使用", !isInCooldown, true, dark, onPrimaryTap)
        } else {
            val isProp = item.category == PetItemCategory.PROP
            if (isEquipped) {
                Box(Modifier.clip(AppShapes.full).background(colors.accent.container).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(if (isProp) "已摆上" else "已佩戴", style = AppTypography.caption, fontWeight = FontWeight.SemiBold, color = colors.accent.text)
                }
            }
            val label = when {
                isProcessingEquip -> "处理中…"
                isProp && isEquipped -> "收起"
                isProp -> "摆上"
                isEquipped -> "摘下"
                else -> "佩戴"
            }
            LiuliActionPill(label, !isProcessingEquip, !isEquipped, dark, onPrimaryTap)
        }
    }
}

@Composable
private fun LiuliActionPill(label: String, enabled: Boolean, primary: Boolean, dark: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val bg = if (enabled && primary) colors.accent.primary else LiuliMaterials.chipFill(dark)
    val fg = if (enabled && primary) colors.accent.onPrimary else colors.text.secondary
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .then(if (enabled) Modifier.clickableScale(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clip(AppShapes.full).background(bg).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(label, style = AppTypography.caption, fontWeight = FontWeight.SemiBold, color = fg)
        }
    }
}

@Composable
private fun LiuliEmptyInventory(category: PetItemCategory) {
    val colors = AppTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(colors.accent.container), contentAlignment = Alignment.Center) {
            Icon(if (category == PetItemCategory.FOOD) Icons.Filled.Restaurant else Icons.Filled.Checkroom, null, tint = colors.accent.text, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.size(2.dp))
        Text(
            if (category == PetItemCategory.FOOD) "还没买过零食呢\n去商店给宠物挑一份吧" else "还没有装扮\n去商店给宠物买一件吧",
            style = AppTypography.secondary,
            color = colors.text.secondary,
            textAlign = TextAlign.Center,
        )
    }
}
