package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity
import java.security.MessageDigest
import java.util.Locale

/**
 * 3D 潮玩物理材质枚举（暖陶与琉璃两张脸均默认 [FLOCKED] 植绒毛绒）。
 */
enum class PetFinish(
    val raw: String,
    val displayName: String,
    val shortLabel: String,
) {
    FLOCKED("flocked", "植绒毛绒", "植绒"),
    PORCELAIN("porcelain", "哑光瓷偶", "暖瓷"),
    VINYL("vinyl", "琉璃镜面", "琉璃");

    companion object {
        fun fromRaw(raw: String): PetFinish = entries.firstOrNull { it.raw == raw } ?: FLOCKED
    }
}

/**
 * 宠物手绘毛色规格。每物种第 1 项为默认毛色。
 */
data class PetCoatSpec(
    val id: String,
    val species: PetSpecies,
    val nameZh: String,
    val nameEn: String,
    val primaryHex: Long,
    val secondaryHex: Long,
)

/**
 * 经单源解析后的宠物 3D 外观快照（物种 / 阶段 / 毛色 / 材质 / 四槽装扮摆件 / 满级光环）。
 */
data class ResolvedPetAppearance(
    val speciesRaw: String,
    val stageRaw: String,
    val coatId: String,
    val finishRaw: String,
    val headAccId: String,
    val neckAccId: String,
    val backAccId: String,
    val propAccId: String,
    val auraActive: Boolean,
) {
    val finish: PetFinish get() = PetFinish.fromRaw(finishRaw)
}

/**
 * 宠物 3D 外观单源目录：
 * - 7 物种 × 23 套毛色清单
 * - 4 槽装扮/摆件白名单与旧单槽（`pet_costume_*`）向后兼容解析
 * - 跨读写端共享的唯一外观指纹 [appearanceHash]
 */
object PetAppearanceCatalog {

    private const val LEGACY_PREFIX_COSTUME = "pet_costume_"
    private const val LEGACY_PREFIX_PROP = "pet_prop_"
    private const val LEGACY_CROWN = "pet_costume_crown"
    private const val LEGACY_BOWTIE = "pet_costume_bowtie"
    private const val LEGACY_SCARF = "pet_costume_scarf"
    private const val LEGACY_WINGS = "pet_costume_wings"

    val HEAD_VALID: Set<String> = setOf("none", "crown", "beret", "daisy", "ribbon")
    val NECK_VALID: Set<String> = setOf("none", "bowtie", "scarf", "bell", "lace")
    val BACK_VALID: Set<String> = setOf("none", "wings", "pack", "aura")
    val PROP_VALID: Set<String> = setOf("none", "lamp", "yarn", "plant", "starPillow")

    private val coatsBySpecies: Map<PetSpecies, List<PetCoatSpec>> = mapOf(
        PetSpecies.CAT to listOf(
            PetCoatSpec("ginger", PetSpecies.CAT, "奶油暖橘", "Warm Ginger", 0xFFF6C794L, 0xFFE59B63L),
            PetCoatSpec("silver", PetSpecies.CAT, "银渐层", "Silver Shaded", 0xFFF3F2F0L, 0xFFAEB6C2L),
            PetCoatSpec("calico", PetSpecies.CAT, "温柔三花", "Soft Calico", 0xFFFFF8EEL, 0xFFE49B68L),
            PetCoatSpec("snow", PetSpecies.CAT, "雪白异瞳", "Snow Odd-Eye", 0xFFFFFFFFL, 0xFF74B8F0L),
        ),
        PetSpecies.DOG to listOf(
            PetCoatSpec("shiba", PetSpecies.DOG, "焦糖赤柴", "Caramel Shiba", 0xFFE5A062L, 0xFFFFF5E6L),
            PetCoatSpec("bichon", PetSpecies.DOG, "奶油比熊", "Cream Bichon", 0xFFFFFDF9L, 0xFFEAE0D5L),
            PetCoatSpec("corgi", PetSpecies.DOG, "蜜桃柯基", "Peach Corgi", 0xFFECA66CL, 0xFFFFF7EEL),
            PetCoatSpec("golden", PetSpecies.DOG, "暖阳金毛", "Sunny Golden", 0xFFF3CA86L, 0xFFD89E58L),
        ),
        PetSpecies.RABBIT to listOf(
            PetCoatSpec("snowlop", PetSpecies.RABBIT, "雪白垂耳", "Snow Lop", 0xFFFFFFFFL, 0xFFF8C6CEL),
            PetCoatSpec("almond", PetSpecies.RABBIT, "奶油杏仁", "Cream Almond", 0xFFF6E6D2L, 0xFFC59A74L),
            PetCoatSpec("mist", PetSpecies.RABBIT, "雾灰云朵", "Misty Cloud", 0xFFD4D6DCL, 0xFF9FA5B2L),
        ),
        PetSpecies.HAMSTER to listOf(
            PetCoatSpec("pudding", PetSpecies.HAMSTER, "焦糖布丁", "Caramel Pudding", 0xFFF6CE92L, 0xFFD89B5BL),
            PetCoatSpec("triline", PetSpecies.HAMSTER, "奶霜三线", "Cream Tri-Line", 0xFFD8CFC7L, 0xFF8C827AL),
            PetCoatSpec("silverfox", PetSpecies.HAMSTER, "雪雾银狐", "Silver Fox", 0xFFFAF9F7L, 0xFFC6CCD6L),
        ),
        PetSpecies.DRAGON to listOf(
            PetCoatSpec("matcha", PetSpecies.DRAGON, "抹茶薄荷", "Matcha Mint", 0xFFA8D3B2L, 0xFF6CA985L),
            PetCoatSpec("peach", PetSpecies.DRAGON, "晚霞蜜桃", "Sunset Peach", 0xFFFBC8B8L, 0xFFE58F88L),
            PetCoatSpec("starlight", PetSpecies.DRAGON, "星空蓝金", "Starlight Blue", 0xFF9ABCE8L, 0xFFF5D47DL),
        ),
        PetSpecies.UNICORN to listOf(
            PetCoatSpec("pearl", PetSpecies.UNICORN, "珍珠月白", "Pearl Moon", 0xFFFFFDFBL, 0xFFC9B6F2L),
            PetCoatSpec("lavender", PetSpecies.UNICORN, "薰衣草雾", "Lavender Mist", 0xFFE6DDFBL, 0xFFB8A2EEL),
            PetCoatSpec("dawnrose", PetSpecies.UNICORN, "晨曦浅粉", "Dawn Rose", 0xFFFCE4ECL, 0xFFF2A9C0L),
        ),
        PetSpecies.SPIRIT to listOf(
            PetCoatSpec("dewdrop", PetSpecies.SPIRIT, "晨露冰蓝", "Dewdrop Ice", 0xFFCAE8FFL, 0xFF8EC5FAL),
            PetCoatSpec("amber", PetSpecies.SPIRIT, "暖陶琥珀", "Warm Amber", 0xFFF9D7B8L, 0xFFE09A6CL),
            PetCoatSpec("moonlilac", PetSpecies.SPIRIT, "月光丁香", "Moon Lilac", 0xFFE2D8FAL, 0xFFB49FF0L),
        ),
    )

    /** 全部 7 物种 23 套毛色平铺列表。 */
    val allCoats: List<PetCoatSpec> = PetSpecies.entries.flatMap { coatsBySpecies.getValue(it) }

    /** 获取指定物种的全部毛色（首项即默认毛色）。 */
    fun coatsFor(species: PetSpecies): List<PetCoatSpec> = coatsBySpecies.getValue(species)

    /** 指定物种默认毛色 ID。 */
    fun defaultCoatId(species: PetSpecies): String = coatsFor(species).first().id

    /** 校验某毛色 ID 是否属于目标物种。 */
    fun isValidCoat(species: PetSpecies, coatId: String): Boolean =
        coatsFor(species).any { it.id == coatId }

    /**
     * 解析宠物实体的最终 3D 外观配置：
     * - 非法或跨物种 `coatId` 回退该物种默认毛色
     * - 当三个新装扮槽全为 `null` 时兼容旧单槽 `petInventory.equippedItemId`
     * - `equippedPropId == null` 时默认摆件 `"lamp"`（暖蘑菇夜灯）；显式 `"none"` 则无摆件
     */
    fun resolve(pet: CharacterPetEntity): ResolvedPetAppearance {
        val species = pet.species
        val stage = pet.growthStage
        val md = pet.metadata
        val coats = coatsFor(species)
        val resolvedCoatId = if (coats.any { it.id == md.coatId }) md.coatId else coats.first().id
        val finishRaw = PetFinish.fromRaw(md.finishId).raw

        val headAccId: String
        val neckAccId: String
        val backAccId: String
        if (md.equippedHeadId == null && md.equippedNeckId == null && md.equippedBackId == null) {
            when (md.petInventory.equippedItemId) {
                LEGACY_CROWN -> {
                    headAccId = "crown"
                    neckAccId = "none"
                    backAccId = "none"
                }
                LEGACY_BOWTIE -> {
                    headAccId = "none"
                    neckAccId = "bowtie"
                    backAccId = "none"
                }
                LEGACY_SCARF -> {
                    headAccId = "none"
                    neckAccId = "scarf"
                    backAccId = "none"
                }
                LEGACY_WINGS -> {
                    headAccId = "none"
                    neckAccId = "none"
                    backAccId = "wings"
                }
                else -> {
                    headAccId = "none"
                    neckAccId = "none"
                    backAccId = "none"
                }
            }
        } else {
            headAccId = normalizeSlot(md.equippedHeadId, HEAD_VALID)
            neckAccId = normalizeSlot(md.equippedNeckId, NECK_VALID)
            backAccId = normalizeSlot(md.equippedBackId, BACK_VALID)
        }

        val propAccId = if (md.equippedPropId == null) {
            "lamp"
        } else {
            normalizeSlot(md.equippedPropId, PROP_VALID)
        }

        val auraActive = stage == PetGrowthStage.SPECIAL && md.auraEnabled

        return ResolvedPetAppearance(
            speciesRaw = species.raw,
            stageRaw = stage.raw,
            coatId = resolvedCoatId,
            finishRaw = finishRaw,
            headAccId = headAccId,
            neckAccId = neckAccId,
            backAccId = backAccId,
            propAccId = propAccId,
            auraActive = auraActive,
        )
    }

    /**
     * 单源外观指纹：SHA-256 前 6 字节按 `Locale.ROOT` 格式化为 12 位小写十六进制。
     * `PetSnapshotStore`、`PetAnimationView`、`PetWidgetData`、`Pet3DStageView` 必须全部经此计算。
     */
    fun appearanceHash(a: ResolvedPetAppearance): String {
        val raw = "v1|${a.speciesRaw}|${a.stageRaw}|${a.coatId}|${a.finishRaw}|" +
            "${a.headAccId}|${a.neckAccId}|${a.backAccId}|${a.propAccId}|${if (a.auraActive) 1 else 0}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return buildString(12) {
            for (i in 0 until 6) {
                append(String.format(Locale.ROOT, "%02x", digest[i].toInt() and 0xFF))
            }
        }
    }

    internal fun normalizeSlot(raw: String?, validSet: Set<String>): String {
        if (raw.isNullOrBlank()) return "none"
        val stripped = raw
            .removePrefix(LEGACY_PREFIX_COSTUME)
            .removePrefix(LEGACY_PREFIX_PROP)
        return if (stripped in validSet) stripped else "none"
    }
}
