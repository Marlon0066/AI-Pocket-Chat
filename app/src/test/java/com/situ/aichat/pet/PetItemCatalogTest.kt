package com.situ.aichat.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宠物用品目录（1:1 iOS `PetItemCatalog`）。断言**全部从 iOS 真实数值反推**：10 件（零食 6 消耗 + 装扮 4 永久）的
 * 价格/分类/性质/statBoosts/targetSpecies/isSignature 精确照搬；isAvailable 物种过滤；items 分类/物种过滤数量；
 * 贵价阈值 300。
 */
class PetItemCatalogTest {

    @Test
    fun catalog_has_exactly_21_items_7_food_11_costume_3_prop() {
        assertEquals(21, PetItemCatalog.allItems.size)
        assertEquals(21, PetItemCatalog.allItems.map { it.id }.toSet().size)
        assertEquals(7, PetItemCatalog.items(PetItemCategory.FOOD).size)
        assertEquals(11, PetItemCatalog.items(PetItemCategory.COSTUME).size)
        assertEquals(3, PetItemCatalog.items(PetItemCategory.PROP).size)
        // 5 件重磅款：特级罐头 / 生日蛋糕 / 皇冠 / 翅膀 / 星尘微光披风
        assertEquals(5, PetItemCatalog.allItems.count { it.isSignature })
    }

    @Test
    fun biscuit_exact_values() {
        val it = PetItemCatalog.find("pet_food_biscuit")!!
        assertEquals("小饼干", it.name)
        assertEquals(20, it.price)
        assertEquals(PetItemCategory.FOOD, it.category)
        assertEquals(PetItemKind.CONSUMABLE, it.kind)
        assertEquals(-15, it.statBoosts!!.hunger)
        assertEquals(3, it.statBoosts.happiness)
        assertNull(it.statBoosts.cleanliness)
        assertNull(it.statBoosts.health)
        assertNull(it.targetSpecies) // 全物种
        assertFalse(it.isSignature)
    }

    @Test
    fun carrot_rabbit_only_25() {
        val it = PetItemCatalog.find("pet_food_carrot")!!
        assertEquals(25, it.price)
        assertEquals(-15, it.statBoosts!!.hunger)
        assertEquals(8, it.statBoosts.happiness)
        assertEquals(listOf(PetSpecies.RABBIT), it.targetSpecies)
        assertTrue(it.isAvailable(PetSpecies.RABBIT))
        assertFalse(it.isAvailable(PetSpecies.CAT))
    }

    @Test
    fun seeds_hamster_only_25() {
        val it = PetItemCatalog.find("pet_food_seeds")!!
        assertEquals(25, it.price)
        assertEquals(-15, it.statBoosts!!.hunger)
        assertEquals(8, it.statBoosts.happiness)
        assertEquals(listOf(PetSpecies.HAMSTER), it.targetSpecies)
    }

    @Test
    fun cat_can_cat_only_35() {
        val it = PetItemCatalog.find("pet_food_cat_can")!!
        assertEquals(35, it.price)
        assertEquals(-20, it.statBoosts!!.hunger)
        assertEquals(5, it.statBoosts.happiness)
        assertEquals(listOf(PetSpecies.CAT), it.targetSpecies)
    }

    @Test
    fun premium_can_60_three_boosts_signature() {
        val it = PetItemCatalog.find("pet_food_premium_can")!!
        assertEquals(60, it.price)
        assertEquals(-30, it.statBoosts!!.hunger)
        assertEquals(10, it.statBoosts.happiness)
        assertEquals(3, it.statBoosts.health)
        assertNull(it.targetSpecies)
        assertTrue(it.isSignature)
    }

    @Test
    fun birthday_cake_80_signature() {
        val it = PetItemCatalog.find("pet_food_birthday_cake")!!
        assertEquals(80, it.price)
        assertEquals(-25, it.statBoosts!!.hunger)
        assertEquals(20, it.statBoosts.happiness)
        assertEquals(5, it.statBoosts.health)
        assertTrue(it.isSignature)
    }

    @Test
    fun costumes_exact_prices_no_boosts_equippable() {
        val bowtie = PetItemCatalog.find("pet_costume_bowtie")!!
        val scarf = PetItemCatalog.find("pet_costume_scarf")!!
        val crown = PetItemCatalog.find("pet_costume_crown")!!
        val wings = PetItemCatalog.find("pet_costume_wings")!!
        assertEquals(150, bowtie.price)
        assertEquals(200, scarf.price)
        assertEquals(380, crown.price)
        assertEquals(500, wings.price)
        listOf(bowtie, scarf, crown, wings).forEach {
            assertEquals(PetItemKind.EQUIPPABLE, it.kind)
            assertEquals(PetItemCategory.COSTUME, it.category)
            assertNull(it.statBoosts)
            assertNull(it.targetSpecies)
        }
        assertFalse(bowtie.isSignature)
        assertFalse(scarf.isSignature)
        assertTrue(crown.isSignature)
        assertTrue(wings.isSignature)
    }

    @Test
    fun items_for_species_filter() {
        // 17 通用（3 食物 null + 11 装扮 null + 3 摆件 null）+ 各物种专属
        assertEquals(18, PetItemCatalog.items(PetSpecies.CAT).size)     // +猫咪罐头
        assertEquals(18, PetItemCatalog.items(PetSpecies.RABBIT).size)  // +胡萝卜
        assertEquals(18, PetItemCatalog.items(PetSpecies.HAMSTER).size) // +坚果种子
        assertEquals(18, PetItemCatalog.items(PetSpecies.DOG).size)     // +鲜嫩肉干
        assertEquals(18, PetItemCatalog.items(PetSpecies.DRAGON).size)  // +鲜嫩肉干
        assertEquals(17, PetItemCatalog.items(PetSpecies.UNICORN).size) // 仅通用
        assertEquals(17, PetItemCatalog.items(PetSpecies.SPIRIT).size)  // 仅通用
    }

    @Test
    fun vol2_new_11_items_exact_prices_slots_and_meshes() {
        val jerky = PetItemCatalog.find("pet_food_beef_jerky")!!
        assertEquals(35, jerky.price)
        assertEquals(PetItemCategory.FOOD, jerky.category)
        assertEquals(listOf(PetSpecies.DOG, PetSpecies.DRAGON), jerky.targetSpecies)
        assertEquals(-20, jerky.statBoosts!!.hunger)
        assertEquals(6, jerky.statBoosts.happiness)

        val expectedEquippables = listOf(
            Triple("pet_costume_daisy", 140, PetEquipSlot.HEAD to "daisy"),
            Triple("pet_costume_ribbon", 160, PetEquipSlot.HEAD to "ribbon"),
            Triple("pet_costume_beret", 180, PetEquipSlot.HEAD to "beret"),
            Triple("pet_costume_bell", 130, PetEquipSlot.NECK to "bell"),
            Triple("pet_costume_lace", 240, PetEquipSlot.NECK to "lace"),
            Triple("pet_costume_pack", 260, PetEquipSlot.BACK to "pack"),
            Triple("pet_costume_aura", 420, PetEquipSlot.BACK to "aura"),
            Triple("pet_prop_yarn", 120, PetEquipSlot.PROP to "yarn"),
            Triple("pet_prop_plant", 160, PetEquipSlot.PROP to "plant"),
            Triple("pet_prop_star_pillow", 220, PetEquipSlot.PROP to "starPillow"),
        )
        for ((id, price, slotMesh) in expectedEquippables) {
            val item = PetItemCatalog.find(id)!!
            assertEquals(price, item.price)
            assertEquals(PetItemKind.EQUIPPABLE, item.kind)
            assertEquals(slotMesh.first, item.equipSlot)
            assertEquals(slotMesh.second, item.meshKey)
        }
        assertTrue(PetItemCatalog.find("pet_costume_aura")!!.isSignature)
    }

    @Test
    fun unknown_id_returns_null() {
        assertNull(PetItemCatalog.find("pet_food_nonexistent"))
    }

    @Test
    fun expensive_threshold_is_300() {
        assertEquals(300, PetItemCatalog.EXPENSIVE_PURCHASE_THRESHOLD)
        // 皇冠(380) / 星尘微光披风(420) / 翅膀(500) 恰 3 件达标 → 写 recentExpensivePurchases
        assertEquals(
            3,
            PetItemCatalog.allItems.count { it.price >= PetItemCatalog.EXPENSIVE_PURCHASE_THRESHOLD },
        )
    }
}
