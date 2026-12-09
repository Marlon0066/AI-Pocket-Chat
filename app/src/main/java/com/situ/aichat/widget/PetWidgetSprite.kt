package com.situ.aichat.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.situ.aichat.pet.PetWidgetData
import com.situ.aichat.ui.pet.PetSnapshotStore
import com.situ.aichat.ui.pet.PetSpriteManager
import com.situ.aichat.util.ImageScaler

/** 宠物小组件最大展示框边长（与 `PetGlanceWidget.kt` 中号 `PolaroidPetFrame(bitmap, 74.dp)` 强对齐）。 */
internal const val PET_WIDGET_FRAME_MAX_DP: Float = 74f

/** 下限钳位：确保 256×256 3D 证件照与 64×64 精灵图零缩放零画质损失。 */
internal const val PET_WIDGET_MIN_EDGE_PX: Int = 256

/** 上限硬顶：384×384 ARGB_8888 = 576 KB，稳过 Android 17 RemoteViews 严格位图内存上限。 */
internal const val PET_WIDGET_MAX_EDGE_PX: Int = 384

/** 按屏幕密度计算宠物小组件位图安全解码上限，钳位在 [PET_WIDGET_MIN_EDGE_PX]..[PET_WIDGET_MAX_EDGE_PX]。 */
internal fun petWidgetMaxEdgePx(density: Float): Int =
    widgetTargetPx(PET_WIDGET_FRAME_MAX_DP, density).coerceIn(PET_WIDGET_MIN_EDGE_PX, PET_WIDGET_MAX_EDGE_PX)

/**
 * 小组件宠物位图加载入口：优先读取本地 3D 证件照缓存（按单源 `appearanceHash` 精准匹配），
 * 未缓存或解码失败时无缝回退至既有 `assets/petsprites/` 精灵首帧。
 * 两路统一按 [petWidgetMaxEdgePx] 做流式安全降采样（绝不放大、防大图直崩）。
 */
fun loadPetWidgetBitmap(context: Context, data: PetWidgetData): Bitmap? {
    val maxEdge = petWidgetMaxEdgePx(context.resources.displayMetrics.density)
    if (data.petUuid.isNotBlank() && data.appearanceHash.isNotBlank()) {
        PetSnapshotStore.loadPortraitBitmapSync(context, data.petUuid, data.appearanceHash, maxEdge)?.let { return it }
    }
    return loadPetSpriteBitmap(context, data.speciesRaw, data.growthStageRaw, maxEdge)
}

/**
 * 从 `assets/petsprites/` 加载宠物 idle 首帧位图（小组件用）。
 *
 * **安卓地道适配**：小组件与 App 同进程，直接读 assets，不照搬 iOS 把精灵图写入 App Group 共享目录的桥。
 * 失败（缺帧/解码失败）返回 null，由视图回退 emoji 占位。
 */
fun loadPetSpriteBitmap(
    context: Context,
    speciesRaw: String,
    stageRaw: String,
    maxEdgePx: Int = PET_WIDGET_MAX_EDGE_PX,
): Bitmap? {
    val path = PetSpriteManager.assetPath(
        speciesRaw = speciesRaw,
        stageRaw = stageRaw,
        stateRaw = PetSpriteManager.AnimationState.IDLE.raw,
        frame = 1,
    )
    return try {
        if (maxEdgePx <= 0) {
            context.assets.open(path).use { BitmapFactory.decodeStream(it) }
        } else {
            val sampled = ImageScaler.decodeSampled({ context.assets.open(path) }, maxEdgePx) ?: return null
            val scaled = ImageScaler.scaleToMaxEdge(sampled.bitmap, maxEdgePx)
            if (scaled !== sampled.bitmap) sampled.bitmap.recycle()
            scaled
        }
    } catch (_: Exception) {
        null
    }
}
