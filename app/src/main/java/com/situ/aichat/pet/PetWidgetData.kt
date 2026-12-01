package com.situ.aichat.pet

import com.situ.aichat.data.local.entity.CharacterPetEntity

/**
 * 桌面小组件宠物心情（1:1 iOS `SharedPetStore.PetWidgetData.moodText`/`moodGradientColors` 的 6 分支判定）。
 *
 * 纯逻辑、无 Android/Glance 依赖，便于单测反推 iOS 阈值。心情文案/底色由 widget 视图按枚举取（解耦资源）。
 */
enum class PetWidgetMood {
    WALKING, HUNGRY, DIRTY, HAPPY, SAD, CALM;

    companion object {
        /** 1:1 iOS 6 分支优先级：散步 > 饿(≥70) > 脏(≤30) > 开心(≥80) > 不开心(≤30) > 安静。 */
        fun of(isWalking: Boolean, hunger: Int, cleanliness: Int, happiness: Int): PetWidgetMood = when {
            isWalking -> WALKING
            hunger >= 70 -> HUNGRY
            cleanliness <= 30 -> DIRTY
            happiness >= 80 -> HAPPY
            happiness <= 30 -> SAD
            else -> CALM
        }
    }
}

/**
 * 小组件展示所需的宠物快照（轻量）。**安卓地道适配**：小组件与 App 同进程，直接读 Room 组装，
 * 不照搬 iOS 的 App Group `SharedPetStore` UserDefaults 桥（那是 iOS 扩展跨进程的平台产物）。
 *
 * 注：iOS `PetWidgetData` 含 characterName/health 但两种尺寸视图均不展示，这里保留 health 仅作快照完整，
 * characterName 不取（省一次角色查表）。
 */
data class PetWidgetData(
    /** 所属角色 uuid（点击小组件 → 路由 petDetail/{characterUuid}；不展示）。 */
    val characterUuid: String,
    val petName: String,
    val speciesRaw: String,
    val growthStageRaw: String,
    val hunger: Int,
    val cleanliness: Int,
    val happiness: Int,
    val health: Int,
    val isWalking: Boolean,
    /** 宠物 uuid（用于读取本地 3D 证件照缓存；旧调用省略默认空串回退精灵图）。 */
    val petUuid: String = "",
    /** 单源外观指纹（与 PetAppearanceCatalog.appearanceHash 一致，外观变更触发小组件刷新）。 */
    val appearanceHash: String = "",
    /** 零负罪软状态短句（如「元气满满，想贴贴」/「正在公园逛逛」）。 */
    val statusHeadline: String = "",
    /** 近 24h 最新 AI 共育留痕短句（非领养条），无则为空串。 */
    val coParentSnippet: String = "",
) {
    val mood: PetWidgetMood get() = PetWidgetMood.of(isWalking, hunger, cleanliness, happiness)
}

private const val WIDGET_COPARENT_WINDOW_MS = 86_400_000L

/**
 * 从 Room 实体组装小组件快照。
 *
 * C1#3：isWalking **现算**（walkStartTime 非空 **且** 散步未到点 elapsed < [PetWalkService.WALK_DURATION_MS]）——
 * walkStartTime 在散步完成结算前不会清空，旧的「!= null」判定会让小组件在 30 分散步早已结束后仍长期显示「散步中」
 * （App 被 HyperOS 杀后无人结算）。与 [PetWalkService.walkState] 同口径。[now] 由调用方传入便于现算/测试。
 */
fun CharacterPetEntity.toPetWidgetData(now: Long = System.currentTimeMillis()): PetWidgetData {
    val md = metadata
    val walkDur = md.walkDurationMs.takeIf { it > 0L } ?: PetWalkService.WALK_DURATION_MS
    val walking = md.walkStartTime?.let { now - it < walkDur } ?: false
    val snippet = md.coParentNotes
        .lastOrNull {
            it.actionKind != "adopt" && it.summary.isNotBlank() && now - it.timestamp in 0L..WIDGET_COPARENT_WINDOW_MS
        }
        ?.summary
        .orEmpty()
    return PetWidgetData(
        characterUuid = characterUuid,
        petName = name,
        speciesRaw = speciesRaw,
        growthStageRaw = growthStageRaw,
        hunger = hunger,
        cleanliness = cleanliness,
        happiness = happiness,
        health = health,
        isWalking = walking,
        petUuid = uuid,
        appearanceHash = PetAppearanceCatalog.appearanceHash(PetAppearanceCatalog.resolve(this)),
        statusHeadline = if (walking) "" else petNeedHeadline(this).headline,
        coParentSnippet = snippet,
    )
}
