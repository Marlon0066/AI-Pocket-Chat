package com.situ.aichat.util

import com.situ.aichat.world.WorldIds

/**
 * 全部内嵌水彩插画资产的纯 ASCII 路径单源目录与虚拟 URI 工具（卷一/卷二共用）。
 *
 * 零 Android 依赖，纯 Kotlin 逻辑层：
 * - 官方原住民肖像经 `asset://world_natives/<slug>.webp` 虚拟 URI 与既有文件路径并存于 `CharacterEntity.avatarPath`；
 * - 奇观明信片、世界书封面、引导页、空态静物与印章直接以 `assets/` 相对路径交给 [BundledArtStore]。
 */
object BundledArt {
    const val ASSET_URI_PREFIX = "asset://"
    const val NATIVES_DIR = "world_natives"
    const val WONDERS_DIR = "art/wonders"
    const val STAMPS_DIR = "art/stamps"
    const val ONBOARDING_DIR = "art/onboarding"
    const val WORLDBOOKS_DIR = "art/worldbooks"
    const val EMPTY_STATES_DIR = "art/empty"

    val OFFICIAL_NATIVE_SLUGS: Set<String> = setOf(
        "su_wan", "lin_moyu", "zhou_baichuan", "wen_qing", "yan_zhen",
        "gu_yaoshan", "a_luo", "jiang_hai", "you_xin", "mu_xing",
        "han_susu", "chi_yumian", "tang_jiming", "bai_zhi", "ming_qian",
        "zhang_zhuqing", "shi_yu", "lu_wangxing", "shen_zhou", "deng_bo",
    )

    val WONDER_IDS: Set<String> = setOf(
        "wonder_mirrorlake", "wonder_aurora", "wonder_firefly", "wonder_lighthouse",
        "wonder_teaking", "wonder_stonewind", "wonder_cloudfall", "wonder_glowtide",
        "wonder_mossdome", "wonder_starfall", "wonder_echogorge", "wonder_hotspring",
    )

    fun nativePortraitAssetPath(slug: String): String? =
        if (slug in OFFICIAL_NATIVE_SLUGS) "$NATIVES_DIR/$slug.webp" else null

    fun nativePortraitUri(slug: String): String? =
        nativePortraitAssetPath(slug)?.let { "$ASSET_URI_PREFIX$it" }

    fun nativePortraitUriByNativeId(nativeId: String): String? =
        nativePortraitUri(nativeId.removePrefix(WorldIds.NATIVE_PREFIX))

    fun wonderPostcardAssetPath(wonderId: String): String? =
        if (wonderId in WONDER_IDS) "$WONDERS_DIR/$wonderId.webp" else null

    fun worldBookCoverAssetPath(templateId: String): String? = when (templateId) {
        "xianzhou" -> "$WORLDBOOKS_DIR/wb_xianzhou.webp"
        "shanghai" -> "$WORLDBOOKS_DIR/wb_shanghai.webp"
        "wasteland" -> "$WORLDBOOKS_DIR/wb_wasteland.webp"
        else -> null
    }

    fun onboardingAssetPath(pageIndex: Int): String? = when (pageIndex) {
        0 -> "$ONBOARDING_DIR/onboarding_1_welcome.webp"
        1 -> "$ONBOARDING_DIR/onboarding_2_experience.webp"
        2 -> "$ONBOARDING_DIR/onboarding_3_growth.webp"
        3 -> "$ONBOARDING_DIR/onboarding_4_start.webp"
        4 -> "$ONBOARDING_DIR/onboarding_5_reliability.webp"
        else -> null
    }

    fun emptyStateAssetPath(key: EmptyArtKey): String = "$EMPTY_STATES_DIR/${key.fileName}.webp"

    fun stampAssetPath(stamp: StampArt): String = "$STAMPS_DIR/${stamp.fileName}.webp"
}

enum class EmptyArtKey(val fileName: String) {
    CHAT("empty_chat"),
    CONTACTS("empty_contacts"),
    MOMENTS("empty_moments"),
    DIARY("empty_diary"),
    PROMISE("empty_promise"),
    STORY("empty_story"),
    OUR_DAYS("empty_ourdays"),
    SCHEDULE("empty_schedule"),
}

enum class StampArt(val fileName: String) {
    WAX_HEART("stamp_wax_heart"),
    WAX_STAR("stamp_wax_star"),
    POSTAGE_SKY("stamp_postage_sky"),
    BOTANICAL_GOLD("stamp_botanical_gold"),
}
