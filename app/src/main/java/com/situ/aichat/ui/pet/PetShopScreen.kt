package com.situ.aichat.ui.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetItemKind
import com.situ.aichat.pet.PetShopService
import com.situ.aichat.pet.metadata
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.components.clickableScale
import com.situ.aichat.ui.designsystem.AppActionIcons
import com.situ.aichat.ui.designsystem.AppButton
import com.situ.aichat.ui.designsystem.AppButtonStyle
import com.situ.aichat.ui.designsystem.AppLoadingRing
import com.situ.aichat.ui.designsystem.AppLoadingRingSize
import com.situ.aichat.ui.designsystem.AppSegmentedControl
import com.situ.aichat.ui.designsystem.AppShapes
import com.situ.aichat.ui.designsystem.AppSheet
import com.situ.aichat.ui.designsystem.AppSnackbarHost
import com.situ.aichat.ui.designsystem.AppSpacing
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.designsystem.AppTopBar
import com.situ.aichat.ui.designsystem.AppTypography
import com.situ.aichat.ui.designsystem.appCardSurface
import com.situ.aichat.ui.designsystem.grainSurface
import com.situ.aichat.ui.gift.GiftColors
import kotlinx.coroutines.launch

/**
 * 宠物商店（暖陶脸 · 💰 钱路原子壳零改）：
 * 顶部常驻可折叠 3D 实时试穿舞台 + 零食/装扮/摆件 3 分段 + 2 列商品卡（装扮/摆件点卡先试穿、独立「购买」钮进原确认底片）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetShopScreen(
    onClose: () -> Unit,
    viewModel: PetShopViewModel = hiltViewModel(),
) {
    val balance by viewModel.balance.collectAsStateWithLifecycle()
    val pet by viewModel.pet.collectAsStateWithLifecycle()
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val previewOverrides by viewModel.previewOverrides.collectAsStateWithLifecycle()

    val items = remember(pet, category) { viewModel.displayedItems(pet, category) }
    val inventory = pet?.metadata?.petInventory

    var confirmingItem by remember { mutableStateOf<PetItem?>(null) }
    var purchasing by remember { mutableStateOf(false) }
    var stageExpanded by remember { mutableStateOf(true) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val appHaptics = LocalAppHaptics.current
    val colors = AppTheme.colors

    Scaffold(
        containerColor = colors.surface.base,
        topBar = {
            AppTopBar(title = "宠物商店", onBack = onClose, actions = { CoinPill(balance) })
        },
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(colors.surface.base)
                .grainSurface(),
        ) {
            pet?.let { currentPet ->
                PetTryOnStageCard(
                    pet = currentPet,
                    skin = "warm",
                    expanded = stageExpanded,
                    onToggleExpanded = { stageExpanded = !stageExpanded },
                    overrides = previewOverrides,
                    onResetPreview = { viewModel.resetPreview() },
                    modifier = Modifier.padding(horizontal = AppSpacing.screenGutter, vertical = 6.dp),
                )
            }

            AppSegmentedControl(
                options = PetItemCategory.entries,
                selected = category,
                onSelect = { viewModel.selectCategory(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.screenGutter, vertical = 8.dp),
                label = { it.displayName },
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = AppSpacing.screenGutter,
                    end = AppSpacing.screenGutter,
                    top = 4.dp,
                    bottom = 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    val owned = item.kind == PetItemKind.EQUIPPABLE && (inventory?.has(item.id) == true)
                    val isPreview = previewOverrides.isPreviewing(item)
                    PetShopItemCard(
                        item = item,
                        balance = balance,
                        ownedEquippable = owned,
                        isPreviewing = isPreview,
                        onCardTap = {
                            if (item.kind == PetItemKind.EQUIPPABLE) {
                                appHaptics.selection()
                                if (!stageExpanded) stageExpanded = true
                                viewModel.togglePreview(item)
                            } else {
                                confirmingItem = item
                            }
                        },
                        onBuyTap = {
                            if (owned) {
                                appHaptics.selection()
                                scope.launch {
                                    val verb = if (item.category == PetItemCategory.PROP) "摆上" else "佩戴"
                                    snackbarHostState.showSnackbar("已拥有「${item.name}」，可去背包$verb")
                                }
                            } else {
                                confirmingItem = item
                            }
                        },
                    )
                }
            }
        }
    }

    confirmingItem?.let { item ->
        PetShopBuyConfirmSheet(
            item = item,
            balance = balance,
            purchasing = purchasing,
            onDismiss = { if (!purchasing) confirmingItem = null },
            onConfirm = {
                if (purchasing) return@PetShopBuyConfirmSheet
                purchasing = true
                scope.launch {
                    val outcome = viewModel.purchase(item)
                    purchasing = false
                    confirmingItem = null
                    if (outcome is PetShopService.PurchaseOutcome.Success) appHaptics.success() else appHaptics.error()
                    snackbarHostState.showSnackbar(petShopPurchaseMessage(outcome, item))
                }
            },
        )
    }
}

/** 购买结果文案（单源，暖陶与琉璃共用）。 */
internal fun petShopPurchaseMessage(outcome: PetShopService.PurchaseOutcome, item: PetItem): String = when (outcome) {
    is PetShopService.PurchaseOutcome.Success -> "已购入 ${item.name}"
    is PetShopService.PurchaseOutcome.InsufficientCoins -> "金币不足（需要 ${outcome.required} 当前 ${outcome.current}）"
    is PetShopService.PurchaseOutcome.AlreadyOwned -> "已经拥有了"
    is PetShopService.PurchaseOutcome.UnknownItem, PetShopService.PurchaseOutcome.PetNotFound -> "购买失败"
}

/** 购买按钮 3 态（单源，暖陶与琉璃共用）。 */
internal enum class PetBuyState(val label: String) {
    AVAILABLE("购买"),
    ALREADY_OWNED("已拥有"),
    INSUFFICIENT("金币不足"),
}

internal fun petBuyStateOf(item: PetItem, balance: Int, ownedEquippable: Boolean): PetBuyState = when {
    item.kind == PetItemKind.EQUIPPABLE && ownedEquippable -> PetBuyState.ALREADY_OWNED
    balance < item.price -> PetBuyState.INSUFFICIENT
    else -> PetBuyState.AVAILABLE
}

/** 效果说明（单源，暖陶与琉璃共用）。 */
internal fun petShopEffectDescription(item: PetItem): String = when (item.kind) {
    PetItemKind.CONSUMABLE -> {
        val parts = petBoostParts(item.statBoosts)
        if (parts.isEmpty()) "消耗品，使用一次即消耗" else "使用效果：${parts.joinToString(" · ")}"
    }
    PetItemKind.EQUIPPABLE -> if (item.category == PetItemCategory.PROP) {
        "永久拥有，可在背包页随时摆上 / 收起"
    } else {
        "永久拥有，可在背包页自由混搭佩戴 / 摘下"
    }
}

@Composable
private fun PetShopItemCard(
    item: PetItem,
    balance: Int,
    ownedEquippable: Boolean,
    isPreviewing: Boolean,
    onCardTap: () -> Unit,
    onBuyTap: () -> Unit,
) {
    val colors = AppTheme.colors
    val state = petBuyStateOf(item, balance, ownedEquippable)
    val (badgeBg, badgeTint) = petItemBadgePalette(item)
    val slotTag = petEquipSlotTag(item.equipSlot)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .appCardSurface()
            .then(if (isPreviewing) Modifier.border(1.5.dp, colors.accent.primary, AppShapes.large) else Modifier)
            .clickableScale(onClickLabel = item.name, onClick = onCardTap)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .size(56.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(petItemIcon(item), contentDescription = null, tint = badgeTint, modifier = Modifier.size(28.dp))
            }
            if (slotTag != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .clip(AppShapes.full)
                        .background(colors.surface.sunken)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(slotTag, style = AppTypography.caption, color = colors.text.secondary)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    item.name,
                    style = AppTypography.label,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.isSignature) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(13.dp))
                }
            }
            Text(
                item.subtitle,
                style = AppTypography.caption,
                color = colors.text.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppActionIcons.Coin, contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(3.dp))
            Text("${item.price}", style = AppTypography.amount, color = colors.text.primary)
            Spacer(Modifier.weight(1f))
            BuyChip(state = state, onClick = onBuyTap)
        }
    }
}

@Composable
private fun BuyChip(state: PetBuyState, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val (bg, fg) = when (state) {
        PetBuyState.AVAILABLE -> colors.accent.primary to colors.accent.onPrimary
        PetBuyState.ALREADY_OWNED, PetBuyState.INSUFFICIENT -> colors.surface.sunken to colors.text.secondary
    }
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickableScale(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(AppShapes.full)
                .background(bg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(state.label, style = AppTypography.caption, fontWeight = FontWeight.SemiBold, color = fg)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PetShopBuyConfirmSheet(
    item: PetItem,
    balance: Int,
    purchasing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = AppTheme.colors
    val canAfford = balance >= item.price
    val remaining = (balance - item.price).coerceAtLeast(0)
    AppSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(colors.accent.container),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(petItemIcon(item), contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(28.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.name, style = AppTypography.titleSmall, color = colors.text.primary)
                        if (item.isSignature) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(item.subtitle, style = AppTypography.secondary, color = colors.text.secondary)
                }
            }

            Column(
                Modifier.fillMaxWidth().clip(AppShapes.medium).background(colors.surface.sunken).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AmountRow("价格", item.price)
                AmountRow("当前余额", balance)
                AmountRow("购买后余额", remaining)
            }

            Text(petShopEffectDescription(item), style = AppTypography.caption, color = colors.text.secondary)

            AppButton(
                onClick = onConfirm,
                enabled = canAfford && !purchasing,
                style = AppButtonStyle.Primary,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (purchasing) {
                    AppLoadingRing(
                        modifier = Modifier.size(16.dp),
                        size = AppLoadingRingSize.Small,
                        color = colors.accent.onPrimary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(6.dp))
                }
                Text(if (purchasing) "购买中…" else "确认购买 · ${item.price} 金币")
            }
            AppButton(
                onClick = onDismiss,
                enabled = !purchasing,
                style = AppButtonStyle.Text,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("取消")
            }
        }
    }
}

@Composable
private fun AmountRow(label: String, amount: Int) {
    val colors = AppTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = AppTypography.secondary, color = colors.text.secondary)
        Spacer(Modifier.weight(1f))
        Icon(AppActionIcons.Coin, contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(14.dp))
        Spacer(Modifier.size(3.dp))
        Text("$amount", style = AppTypography.amount, color = colors.text.primary)
    }
}

@Composable
private fun CoinPill(balance: Int) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .padding(end = 8.dp)
            .clip(AppShapes.full)
            .background(colors.surface.raised)
            .border(0.5.dp, colors.surface.stroke, AppShapes.full)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppActionIcons.Coin, contentDescription = null, tint = GiftColors.Gold, modifier = Modifier.size(16.dp))
        Text("$balance", style = AppTypography.amount, color = colors.text.primary)
    }
}
