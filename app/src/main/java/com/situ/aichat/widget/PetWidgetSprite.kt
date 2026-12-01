package com.situ.aichat.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.situ.aichat.pet.PetWidgetData
import com.situ.aichat.ui.pet.PetSnapshotStore
import com.situ.aichat.ui.pet.PetSpriteManager

/**
 * 小组件宠物位图加载入口：优先读取本地 3D 证件照缓存（按单源 `appearanceHash` 精准匹配），
 * 未缓存或解码失败时无缝回退至既有 `assets/petsprites/` 精灵首帧。
 */
fun loadPetWidgetBitmap(context: Context, data: PetWidgetData): Bitmap? {
    if (data.petUuid.isNotBlank() && data.appearanceHash.isNotBlank()) {
        PetSnapshotStore.loadPortraitBitmapSync(context, data.petUuid, data.appearanceHash)?.let { return it }
    }
    return loadPetSpriteBitmap(context, data.speciesRaw, data.growthStageRaw)
}

/**
 * 从 `assets/petsprites/` 加载宠物 idle 首帧位图（小组件用）。
 *
 * **安卓地道适配**：小组件与 App 同进程，直接读 assets，不照搬 iOS 把精灵图写入 App Group 共享目录的桥。
 * 失败（缺帧/解码失败）返回 null，由视图回退 emoji 占位。
 */
fun loadPetSpriteBitmap(context: Context, speciesRaw: String, stageRaw: String): Bitmap? {
    val path = PetSpriteManager.assetPath(
        speciesRaw = speciesRaw,
        stageRaw = stageRaw,
        stateRaw = PetSpriteManager.AnimationState.IDLE.raw,
        frame = 1,
    )
    return try {
        context.assets.open(path).use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) {
        null
    }
}
