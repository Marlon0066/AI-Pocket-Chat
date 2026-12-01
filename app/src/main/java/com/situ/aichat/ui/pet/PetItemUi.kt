package com.situ.aichat.ui.pet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SportsBaseball
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.filled.Yard
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.situ.aichat.pet.PetEquipSlot
import com.situ.aichat.pet.PetItem
import com.situ.aichat.pet.PetItemCategory
import com.situ.aichat.pet.PetStatBoosts
import com.situ.aichat.ui.designsystem.AppTheme
import com.situ.aichat.ui.gift.GiftColors

/**
 * 宠物用品 UI 共享助手（21 件商品精绘图标映射、4 槽标签与分类徽章配色）。
 */

/** 21 件宠物商品图标映射（按 itemId 精确匹配，分类兜底）。 */
fun petItemIcon(item: PetItem): ImageVector = when (item.id) {
    // 零食 7 件
    "pet_food_biscuit" -> Icons.Filled.Cookie
    "pet_food_carrot" -> Icons.Filled.Eco
    "pet_food_seeds" -> Icons.Filled.Eco
    "pet_food_cat_can" -> Icons.Filled.Restaurant
    "pet_food_beef_jerky" -> Icons.Filled.Whatshot
    "pet_food_premium_can" -> Icons.Filled.Stars
    "pet_food_birthday_cake" -> Icons.Filled.Cake
    // 装扮 11 件
    "pet_costume_bowtie" -> Icons.Filled.Checkroom
    "pet_costume_scarf" -> Icons.Filled.Checkroom
    "pet_costume_crown" -> Icons.Filled.WorkspacePremium
    "pet_costume_wings" -> Icons.Filled.AutoAwesome
    "pet_costume_daisy" -> Icons.Filled.LocalFlorist
    "pet_costume_ribbon" -> Icons.Filled.Favorite
    "pet_costume_beret" -> Icons.Filled.Palette
    "pet_costume_bell" -> Icons.Filled.Notifications
    "pet_costume_lace" -> Icons.Filled.AutoAwesome
    "pet_costume_pack" -> Icons.Filled.Backpack
    "pet_costume_aura" -> Icons.Filled.Flare
    // 小窝摆件 3 件
    "pet_prop_yarn" -> Icons.Filled.SportsBaseball
    "pet_prop_plant" -> Icons.Filled.Yard
    "pet_prop_star_pillow" -> Icons.Filled.Star
    else -> when (item.category) {
        PetItemCategory.FOOD -> Icons.Filled.Restaurant
        PetItemCategory.COSTUME -> Icons.Filled.Checkroom
        PetItemCategory.PROP -> Icons.Filled.Lightbulb
    }
}

/** 4 槽位中文短标（商店卡与背包行共用）。 */
fun petEquipSlotTag(slot: PetEquipSlot?): String? = when (slot) {
    PetEquipSlot.HEAD -> "头饰"
    PetEquipSlot.NECK -> "脖饰"
    PetEquipSlot.BACK -> "背饰"
    PetEquipSlot.PROP -> "摆件"
    null -> null
}

/** 商品分类徽章底色与图标色调（全走 AppTheme 语义 token + 既有 GiftColors.Gold）。 */
@Composable
fun petItemBadgePalette(item: PetItem): Pair<Color, Color> {
    val colors = AppTheme.colors
    return when (item.category) {
        PetItemCategory.FOOD -> colors.pet.satiety.copy(alpha = 0.16f) to colors.pet.satiety
        PetItemCategory.COSTUME -> if (item.isSignature) {
            colors.accent.container to GiftColors.Gold
        } else {
            colors.accent.container to colors.accent.text
        }
        PetItemCategory.PROP -> colors.pet.cleanliness.copy(alpha = 0.16f) to colors.pet.cleanliness
    }
}

/** statBoosts → 短文案分段「饥饿 -15」「心情 +3」。 */
fun petBoostParts(boosts: PetStatBoosts?): List<String> {
    if (boosts == null) return emptyList()
    val parts = ArrayList<String>()
    boosts.hunger?.takeIf { it != 0 }?.let { parts.add("饥饿 ${signed(it)}") }
    boosts.cleanliness?.takeIf { it != 0 }?.let { parts.add("清洁 ${signed(it)}") }
    boosts.happiness?.takeIf { it != 0 }?.let { parts.add("心情 ${signed(it)}") }
    boosts.health?.takeIf { it != 0 }?.let { parts.add("健康 ${signed(it)}") }
    return parts
}

private fun signed(v: Int): String = if (v > 0) "+$v" else "$v"
