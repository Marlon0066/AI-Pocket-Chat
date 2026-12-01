package com.situ.aichat.pet

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 宠物成长纪念章系统（卷二精炼版：恰 28 枚，6 大主题分类）。
 * 纯数据定义 + 纯判定函数；纯展示不发金币（经济金币只发进化/关系/散步拾金）。
 */
object PetMilestones {

    /** 6 大成长纪念章分类（6 + 4 + 6 + 5 + 4 + 3 = 28）。 */
    enum class MilestoneCategory(val displayName: String) {
        DAYS("陪伴时光"),
        INTERACTIONS("共育互动"),
        PLAY_TRICKS("玩耍才艺"),
        POSTCARDS_SOUVENIRS("游记收藏"),
        GROWTH_STYLE("成长与装扮"),
        CO_PARENT("AI 共养"),
    }

    /** 达成条件（保留既有 7 项 + 卷二新增 3 项）。 */
    sealed interface MilestoneKind {
        data class Days(val n: Int) : MilestoneKind
        data class Interactions(val n: Int) : MilestoneKind
        data class Tricks(val n: Int) : MilestoneKind
        data class Souvenirs(val n: Int) : MilestoneKind
        data object Evolved : MilestoneKind
        data class PlayCount(val n: Int) : MilestoneKind
        data class GrowthPoints(val n: Int) : MilestoneKind
        data class CoParentCount(val n: Int) : MilestoneKind
        data class CostumeCount(val n: Int) : MilestoneKind
        data class WalkPostcardCount(val n: Int) : MilestoneKind
    }

    /** 单枚纪念章（id 稳定 · name / emoji 展示 · kind 判定条件 · category 主题分组 · hint 解锁门槛短标）。 */
    data class Milestone(
        val id: String,
        val name: String,
        val emoji: String,
        val kind: MilestoneKind,
        val category: MilestoneCategory = MilestoneCategory.DAYS,
        val unlockHint: String = "",
    )

    /** 锁定恰 28 枚成长纪念章（6 + 4 + 6 + 5 + 4 + 3 = 28）。 */
    val all: List<Milestone> = listOf(
        // ===== 陪伴时光（6 枚）=====
        Milestone("days1", "初次相遇", "🌱", MilestoneKind.Days(1), MilestoneCategory.DAYS, "陪伴 1 天"),
        Milestone("days3", "三日之约", "🌿", MilestoneKind.Days(3), MilestoneCategory.DAYS, "陪伴 3 天"),
        Milestone("days7", "一周相伴", "🍀", MilestoneKind.Days(7), MilestoneCategory.DAYS, "陪伴 7 天"),
        Milestone("days30", "满月纪念", "🌙", MilestoneKind.Days(30), MilestoneCategory.DAYS, "陪伴 30 天"),
        Milestone("days100", "百日相守", "💯", MilestoneKind.Days(100), MilestoneCategory.DAYS, "陪伴 100 天"),
        Milestone("days365", "周年挚友", "🎂", MilestoneKind.Days(365), MilestoneCategory.DAYS, "陪伴 365 天"),

        // ===== 共育互动（4 枚）=====
        Milestone("interact5", "初次互动", "👋", MilestoneKind.Interactions(5), MilestoneCategory.INTERACTIONS, "互动 5 次"),
        Milestone("interact25", "默契日常", "🫂", MilestoneKind.Interactions(25), MilestoneCategory.INTERACTIONS, "互动 25 次"),
        Milestone("interact100", "百次相伴", "💕", MilestoneKind.Interactions(100), MilestoneCategory.INTERACTIONS, "互动 100 次"),
        Milestone("interact300", "形影不离", "✨", MilestoneKind.Interactions(300), MilestoneCategory.INTERACTIONS, "互动 300 次"),

        // ===== 玩耍才艺（6 枚）=====
        Milestone("play5", "爱玩小家伙", "🎈", MilestoneKind.PlayCount(5), MilestoneCategory.PLAY_TRICKS, "玩耍 5 次"),
        Milestone("play20", "快乐搭档", "🎮", MilestoneKind.PlayCount(20), MilestoneCategory.PLAY_TRICKS, "玩耍 20 次"),
        Milestone("trick1", "学会坐下", "🐾", MilestoneKind.Tricks(1), MilestoneCategory.PLAY_TRICKS, "学会 1 技能"),
        Milestone("trick2", "学会握手", "🤝", MilestoneKind.Tricks(2), MilestoneCategory.PLAY_TRICKS, "学会 2 技能"),
        Milestone("trick3", "学会打滚", "🌀", MilestoneKind.Tricks(3), MilestoneCategory.PLAY_TRICKS, "学会 3 技能"),
        Milestone("trick4", "全能才艺王", "🎭", MilestoneKind.Tricks(4), MilestoneCategory.PLAY_TRICKS, "学会 4 技能"),

        // ===== 游记收藏（5 枚）=====
        Milestone("walk_postcard_1", "第一张明信片", "📮", MilestoneKind.WalkPostcardCount(1), MilestoneCategory.POSTCARDS_SOUVENIRS, "散步 1 张明信片"),
        Milestone("souv1", "初次拾宝", "🎁", MilestoneKind.Souvenirs(1), MilestoneCategory.POSTCARDS_SOUVENIRS, "收集 1 纪念品"),
        Milestone("souv5", "小小收藏盒", "🧺", MilestoneKind.Souvenirs(5), MilestoneCategory.POSTCARDS_SOUVENIRS, "收集 5 纪念品"),
        Milestone("souv15", "寻宝旅行家", "🗺️", MilestoneKind.Souvenirs(15), MilestoneCategory.POSTCARDS_SOUVENIRS, "收集 15 纪念品"),
        Milestone("souv30", "宝藏博物馆", "🏛️", MilestoneKind.Souvenirs(30), MilestoneCategory.POSTCARDS_SOUVENIRS, "收集 30 纪念品"),

        // ===== 成长与装扮（4 枚）=====
        Milestone("growth100", "步入幼年", "⭐", MilestoneKind.GrowthPoints(100), MilestoneCategory.GROWTH_STYLE, "成长值 100"),
        Milestone("evolved", "挚友星光期", "🌟", MilestoneKind.Evolved, MilestoneCategory.GROWTH_STYLE, "达到满级"),
        Milestone("costume_1", "第一件新衣", "🎀", MilestoneKind.CostumeCount(1), MilestoneCategory.GROWTH_STYLE, "拥有 1 件装扮"),
        Milestone("costume_4", "潮玩穿搭家", "👑", MilestoneKind.CostumeCount(4), MilestoneCategory.GROWTH_STYLE, "拥有 4 件装扮"),

        // ===== AI 共养（3 枚）=====
        Milestone("co_parent_1", "TA 的第一张纸条", "💌", MilestoneKind.CoParentCount(1), MilestoneCategory.CO_PARENT, "共育纸条 1 张"),
        Milestone("co_parent_5", "默契共育", "🏡", MilestoneKind.CoParentCount(5), MilestoneCategory.CO_PARENT, "共育纸条 5 张"),
        Milestone("co_parent_15", "共同的小家", "💛", MilestoneKind.CoParentCount(15), MilestoneCategory.CO_PARENT, "共育纸条 15 张"),
    )

    /** 批量判断已达成的纪念章 ID（保留前 7 参位置兼容旧调用 + 尾参 3 项默认 0）。 */
    fun achievedIDs(
        daysSinceAdoption: Int,
        totalInteractions: Int,
        tricksCount: Int,
        souvenirCount: Int,
        isSpecial: Boolean,
        playCount: Int,
        growthPoints: Int,
        coParentCount: Int = 0,
        ownedEquippableCount: Int = 0,
        walkPostcardCount: Int = 0,
    ): Set<String> {
        val result = HashSet<String>()
        for (m in all) {
            val done = when (val k = m.kind) {
                is MilestoneKind.Days -> daysSinceAdoption >= k.n
                is MilestoneKind.Interactions -> totalInteractions >= k.n
                is MilestoneKind.Tricks -> tricksCount >= k.n
                is MilestoneKind.Souvenirs -> souvenirCount >= k.n
                MilestoneKind.Evolved -> isSpecial
                is MilestoneKind.PlayCount -> playCount >= k.n
                is MilestoneKind.GrowthPoints -> growthPoints >= k.n
                is MilestoneKind.CoParentCount -> coParentCount >= k.n
                is MilestoneKind.CostumeCount -> ownedEquippableCount >= k.n
                is MilestoneKind.WalkPostcardCount -> walkPostcardCount >= k.n
            }
            if (done) result.add(m.id)
        }
        return result
    }

    /** 新解锁判定：oldBaseline == null 时静默 seed 返回 null，避免老数据/新宠物首算误弹历史成就。 */
    fun newlyUnlocked(oldBaseline: Set<String>?, newSet: Set<String>): List<Milestone>? {
        if (oldBaseline == null) return null
        val added = newSet - oldBaseline
        if (added.isEmpty()) return null
        return all.filter { it.id in added }
    }

    /** 自领养至今的完整天数（无 +1，DST 安全）。 */
    fun daysSinceAdoption(
        adoptedMillis: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        if (nowMillis <= adoptedMillis) return 0
        return ChronoUnit.DAYS.between(
            Instant.ofEpochMilli(adoptedMillis).atZone(zone),
            Instant.ofEpochMilli(nowMillis).atZone(zone),
        ).toInt().coerceAtLeast(0)
    }
}
