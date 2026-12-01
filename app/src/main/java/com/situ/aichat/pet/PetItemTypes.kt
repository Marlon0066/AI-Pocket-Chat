package com.situ.aichat.pet

/** 宠物 3D 装扮与摆件 4 独立槽位（与 `PetAppearanceCatalog` 4 槽白名单 1:1 对齐）。 */
enum class PetEquipSlot(val raw: String, val displayName: String) {
    HEAD("head", "头饰"),
    NECK("neck", "脖饰"),
    BACK("back", "背饰"),
    PROP("prop", "小窝摆件");

    companion object {
        private val byRaw = entries.associateBy { it.raw }
        fun fromRaw(raw: String): PetEquipSlot? = byRaw[raw]
    }
}

/** 宠物用品分类（商店与背包 3 分段：零食 / 装扮 / 摆件）。 */
enum class PetItemCategory(val raw: String, val displayName: String) {
    FOOD("food", "零食"),
    COSTUME("costume", "装扮"),
    PROP("prop", "摆件");

    companion object {
        private val byRaw = entries.associateBy { it.raw }
        fun fromRaw(raw: String): PetItemCategory = byRaw[raw] ?: FOOD
    }
}

/**
 * 物品性质（决定购买/使用分支）：
 * - [CONSUMABLE]：消耗品，使用后扣 1 份，可重复购买多次。
 * - [EQUIPPABLE]：装扮或摆件，永久拥有，可反复佩戴/摘下，**不可重复购买**。
 */
enum class PetItemKind(val raw: String) {
    CONSUMABLE("consumable"),
    EQUIPPABLE("equippable");

    companion object {
        private val byRaw = entries.associateBy { it.raw }
        fun fromRaw(raw: String): PetItemKind = byRaw[raw] ?: CONSUMABLE
    }
}

/**
 * 消耗品使用后对宠物状态值的增量（应用时各维 clamp 0-100）。
 * 语义：[hunger] **负值=喂饱**（降低饥饿）；[cleanliness]/[happiness]/[health] 正值提升。
 */
data class PetStatBoosts(
    val hunger: Int? = null,
    val cleanliness: Int? = null,
    val happiness: Int? = null,
    val health: Int? = null,
)

/**
 * 宠物用品目录条目（静态数据）。
 * 既有 10 件 ID / 名称 / 价格 / 加成 / 物种 / 重磅标记逐字逐数零变更；
 * 尾参追加 [equipSlot] 与 [meshKey] 对应卷一内置 3D 装扮/摆件网格。
 */
data class PetItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val price: Int,
    val category: PetItemCategory,
    val kind: PetItemKind,
    val statBoosts: PetStatBoosts? = null,
    val targetSpecies: List<PetSpecies>? = null,
    val fallbackSymbol: String,
    val isSignature: Boolean = false,
    val equipSlot: PetEquipSlot? = null,
    val meshKey: String? = null,
) {
    /** 该物品是否适用于指定物种。`targetSpecies==null` → 全物种可用。 */
    fun isAvailable(species: PetSpecies): Boolean = targetSpecies?.contains(species) ?: true
}

/**
 * 静态宠物用品目录（卷二 21 件：零食 7 + 装扮 11 + 小窝摆件 3）。
 * 既有 10 件（`pet_food_biscuit`..`pet_costume_wings`）价格/数值/重磅标严格零变；
 * 贵价阈值 [EXPENSIVE_PURCHASE_THRESHOLD] = 300（皇冠 380 / 星尘披风 420 / 翅膀 500 恰 3 件）。
 */
object PetItemCatalog {

    const val EXPENSIVE_PURCHASE_THRESHOLD: Int = 300

    fun find(id: String): PetItem? = allItems.firstOrNull { it.id == id }

    fun items(category: PetItemCategory): List<PetItem> = allItems.filter { it.category == category }

    fun items(species: PetSpecies): List<PetItem> = allItems.filter { it.isAvailable(species) }

    /** 按 3D 槽位与网格键反查对应目录商品（用于 4 槽摘下时同步回填旧单槽 `equippedItemId`）。 */
    fun findBySlotAndMesh(slot: PetEquipSlot, meshKey: String): PetItem? =
        allItems.firstOrNull { it.equipSlot == slot && it.meshKey == meshKey }

    /** 全部 21 件宠物用品（零食 7 + 装扮 11 + 摆件 3）。 */
    val allItems: List<PetItem> = listOf(
        // ── 零食（7 件 · 20-80 金币）──
        PetItem(
            id = "pet_food_biscuit",
            name = "小饼干",
            subtitle = "香脆入门款，谁都爱",
            price = 20,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -15, happiness = 3),
            targetSpecies = null,
            fallbackSymbol = "birthday.cake",
            isSignature = false,
        ),
        PetItem(
            id = "pet_food_carrot",
            name = "水灵胡萝卜",
            subtitle = "兔子的心头好，新鲜蔬菜",
            price = 25,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -15, happiness = 8),
            targetSpecies = listOf(PetSpecies.RABBIT),
            fallbackSymbol = "carrot.fill",
            isSignature = false,
        ),
        PetItem(
            id = "pet_food_seeds",
            name = "坚果种子",
            subtitle = "仓鼠专属的营养小零嘴",
            price = 25,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -15, happiness = 8),
            targetSpecies = listOf(PetSpecies.HAMSTER),
            fallbackSymbol = "leaf.fill",
            isSignature = false,
        ),
        PetItem(
            id = "pet_food_cat_can",
            name = "猫咪罐头",
            subtitle = "肉香四溢，猫咪跟着跑",
            price = 35,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -20, happiness = 5),
            targetSpecies = listOf(PetSpecies.CAT),
            fallbackSymbol = "fish.fill",
            isSignature = false,
        ),
        PetItem(
            id = "pet_food_beef_jerky",
            name = "鲜嫩肉干",
            subtitle = "慢烘醇香，汪汪与小龙最爱",
            price = 35,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -20, happiness = 6),
            targetSpecies = listOf(PetSpecies.DOG, PetSpecies.DRAGON),
            fallbackSymbol = "flame.fill",
            isSignature = false,
        ),
        PetItem(
            id = "pet_food_premium_can",
            name = "特级罐头",
            subtitle = "进口优选，全物种通吃",
            price = 60,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -30, happiness = 10, health = 3),
            targetSpecies = null,
            fallbackSymbol = "star.circle.fill",
            isSignature = true,
        ),
        PetItem(
            id = "pet_food_birthday_cake",
            name = "宠物生日蛋糕",
            subtitle = "小庆祝一下，超级开心",
            price = 80,
            category = PetItemCategory.FOOD,
            kind = PetItemKind.CONSUMABLE,
            statBoosts = PetStatBoosts(hunger = -25, happiness = 20, health = 5),
            targetSpecies = null,
            fallbackSymbol = "birthday.cake.fill",
            isSignature = true,
        ),

        // ── 装扮（11 件 · 130-500 金币 · 对应 3D 头饰/脖饰/背饰 3 槽）──
        PetItem(
            id = "pet_costume_bowtie",
            name = "小领结",
            subtitle = "红色蝴蝶结，绅士范儿",
            price = 150,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "bolt.heart.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.NECK,
            meshKey = "bowtie",
        ),
        PetItem(
            id = "pet_costume_scarf",
            name = "毛绒围巾",
            subtitle = "条纹款，保暖又可爱",
            price = 200,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "scribble.variable",
            isSignature = false,
            equipSlot = PetEquipSlot.NECK,
            meshKey = "scarf",
        ),
        PetItem(
            id = "pet_costume_crown",
            name = "金色小皇冠",
            subtitle = "宝石镶嵌，闪闪发光",
            price = 380,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "crown.fill",
            isSignature = true,
            equipSlot = PetEquipSlot.HEAD,
            meshKey = "crown",
        ),
        PetItem(
            id = "pet_costume_wings",
            name = "精灵翅膀",
            subtitle = "透明薄纱，梦幻飘动",
            price = 500,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "sparkles",
            isSignature = true,
            equipSlot = PetEquipSlot.BACK,
            meshKey = "wings",
        ),
        PetItem(
            id = "pet_costume_daisy",
            name = "小雏菊发夹",
            subtitle = "清新奶白花瓣，春日气息",
            price = 140,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "camera.macro",
            isSignature = false,
            equipSlot = PetEquipSlot.HEAD,
            meshKey = "daisy",
        ),
        PetItem(
            id = "pet_costume_ribbon",
            name = "蝴蝶结发带",
            subtitle = "软糯丝缎，俏皮减龄",
            price = 160,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "gift.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.HEAD,
            meshKey = "ribbon",
        ),
        PetItem(
            id = "pet_costume_beret",
            name = "暖陶贝雷帽",
            subtitle = "羊毛绒感小画帽，文艺温柔",
            price = 180,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "paintbrush.pointed.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.HEAD,
            meshKey = "beret",
        ),
        PetItem(
            id = "pet_costume_bell",
            name = "金色小铃铛",
            subtitle = "走一步叮当响，灵动可爱",
            price = 130,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "bell.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.NECK,
            meshKey = "bell",
        ),
        PetItem(
            id = "pet_costume_lace",
            name = "珍珠蕾丝领",
            subtitle = "细腻花边缀小珍珠，优雅精致",
            price = 240,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "heart.circle.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.NECK,
            meshKey = "lace",
        ),
        PetItem(
            id = "pet_costume_pack",
            name = "出游小背囊",
            subtitle = "装满小零食的帆布小背包",
            price = 260,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "backpack.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.BACK,
            meshKey = "pack",
        ),
        PetItem(
            id = "pet_costume_aura",
            name = "星尘微光披风",
            subtitle = "柔光星尘环绕，如梦似幻",
            price = 420,
            category = PetItemCategory.COSTUME,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "sparkle",
            isSignature = true,
            equipSlot = PetEquipSlot.BACK,
            meshKey = "aura",
        ),

        // ── 小窝摆件（3 件 · 120-220 金币 · 对应 3D 展台 PROP 槽；暖光蘑菇夜灯免费内置不售卖）──
        PetItem(
            id = "pet_prop_yarn",
            name = "毛线球",
            subtitle = "暖橘编织大线团，最爱滚着玩",
            price = 120,
            category = PetItemCategory.PROP,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "circle.hexagongrid.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.PROP,
            meshKey = "yarn",
        ),
        PetItem(
            id = "pet_prop_plant",
            name = "桌面小盆栽",
            subtitle = "陶盆嫩绿小叶，给小窝添生机",
            price = 160,
            category = PetItemCategory.PROP,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "leaf.circle.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.PROP,
            meshKey = "plant",
        ),
        PetItem(
            id = "pet_prop_star_pillow",
            name = "星星软抱枕",
            subtitle = "蓬松星形靠枕，打盹超舒服",
            price = 220,
            category = PetItemCategory.PROP,
            kind = PetItemKind.EQUIPPABLE,
            statBoosts = null,
            targetSpecies = null,
            fallbackSymbol = "star.fill",
            isSignature = false,
            equipSlot = PetEquipSlot.PROP,
            meshKey = "starPillow",
        ),
    )
}
