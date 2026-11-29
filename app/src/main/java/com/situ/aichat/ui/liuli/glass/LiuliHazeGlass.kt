package com.situ.aichat.ui.liuli.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.situ.aichat.data.model.GlassTier
import com.situ.aichat.ui.components.rememberReduceMotion
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.liuli.designsystem.liuliSoftShadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassMemberTransition
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

/**
 * Haze 玻璃（标准 / 通透两档）。顺序：影（形状外）→ Haze 玻璃（自带模糊 / 折射 / 边缘高光与暗线）→ 按形状裁子内容
 * （Haze 不裁子内容；裁在玻璃之后，才不会切掉它画在边界上的高光）。**不叠自家光影**（图纸 §0.2-7）。
 */
@Composable
internal fun Modifier.liuliHazeGlass(
    shape: RoundedCornerShape,
    dark: Boolean,
    role: LiuliGlassRole,
    tier: GlassTier,
    haze: HazeState,
    thick: Boolean = false,
    softFloatingShadow: Boolean = false,
): Modifier {
    val recipe = liuliHazeRecipe(role, tier, dark, thick)
    val reduceMotion = rememberReduceMotion()
    val style = remember(recipe, shape, dark) {
        (if (recipe.clearStyle) GlassStyle.clear else GlassStyle.regular).then {
            shape(shape)
            tint(recipe.tint)
            val r = liuliHazeOpticalResponse(recipe.clearStyle, dark)
            specularIntensity(r.specularIntensity)
            edgeShadow(Color.Black.copy(alpha = r.edgeShadowAlpha))
            ambientResponse(r.ambientResponse)
            contrast(r.contrast)
            whitePoint(r.whitePoint)
            chromaMultiplier(r.chromaMultiplier)
        }
    }
    val input = remember(haze) { HazeInput.Sources(haze) }
    val memberTransition = if (reduceMotion) GlassMemberTransition.None else GlassMemberTransition.MatchedGeometry
    val dropShadow = liuliHazeShadow(role, softFloating = softFloatingShadow)
    // 必须用形状外柔影（ClipOp.Difference）：hazeGlassContainer 会把成员玻璃抬到父容器画在所有子节点后面，
    // Compose 原生 .shadow() 画在子节点本体上、会在玻璃片内部直接露出一块灰底和八角斑（卷一实机抽查 D-4）。
    return this
        .liuliSoftShadow(shape, LiuliMaterials.cardShadow(dark), dropShadow.offsetY, dropShadow.blur)
        .hazeGlass(input = input, style = style, memberTransition = memberTransition)
        .clip(shape)
}

/** Haze 玻璃形状外柔影参数（纯函数·T1）。 */
internal data class LiuliHazeShadow(val offsetY: Dp, val blur: Dp)

/** 按玻璃角色取柔影几何：圆钮 / 透镜 2dp/4dp；轻浮底栏 opt-in 4dp/10dp；条 / 大面板 8dp/11dp。 */
internal fun liuliHazeShadow(role: LiuliGlassRole, softFloating: Boolean = false): LiuliHazeShadow = when {
    role == LiuliGlassRole.Button || role == LiuliGlassRole.Lens ->
        LiuliHazeShadow(LiuliMaterials.thumbShadowOffsetY, LiuliMaterials.thumbShadowBlur)
    softFloating ->
        LiuliHazeShadow(LiuliGlassSpec.floatingBarShadowOffsetY, LiuliGlassSpec.floatingBarShadowBlur)
    else ->
        LiuliHazeShadow(LiuliMaterials.cardShadowOffsetY, LiuliMaterials.cardShadowBlur)
}

/**
 * Haze 玻璃双模光学响应（卷三复核 R1 🔴-1 · Haze 2.1 卷一图纸 §3-1）。
 *
 * Haze 2.1.0 起 `GlassStyle.regular` / `GlassStyle.clear` 改为按安卓系统 `uiMode` 自动切换内置
 * `regularLight` / `regularDark` 与 `clearLight` / `clearDark`；而本应用支持在设置内独立锁定浅/深色
 * 或在聊天屏按壁纸局部覆写深浅（`LocalIsDarkTheme`）。若系统开深色而 App 选浅色，放任内置响应会把浅玻璃
 * 压成 `whitePoint = -0.22f` 的灰暗态。因此浅/深双分支一律按琉璃自己的 `dark` 显式写入全部 6 项光学参数，
 * 彻底与系统 `uiMode` 解耦。
 *
 * 精确数值核自 `haze-glass-android-2.1.0-sources.jar`（`GlassStyle.kt:77-136` + `GlassDefaults.kt:34-76`）。
 */
internal data class LiuliHazeDarkResponse(
    val specularIntensity: Float,
    val edgeShadowAlpha: Float,
    val ambientResponse: Float,
    val contrast: Float,
    val whitePoint: Float,
    val chromaMultiplier: Float,
)

/**
 * 浅/深 × regular/clear 四组光学响应（纯函数·T1 钉值）。
 * - `dark = false, clearStyle = false`：`GlassStyle.regularLight`（`GlassDefaults` 0.48 / 0.14 / 0.15 / 0 / 0.55 / 1.5）；
 * - `dark = false, clearStyle = true`：`GlassStyle.clearLight`（0.55 / 0.10 / 0.42 / 0.08 / 0.17 / 1.05）；
 * - `dark = true, clearStyle = false`：`GlassStyle.regularDark`（0.38 / 0.32 / 0.08 / 0.08 / -0.22 / 1.1）；
 * - `dark = true, clearStyle = true`：`GlassStyle.clearDark`（0.42 / 0.25 / 0.22 / 0.12 / -0.18 / 1）。
 */
internal fun liuliHazeOpticalResponse(clearStyle: Boolean, dark: Boolean): LiuliHazeDarkResponse = when {
    !dark && !clearStyle -> LiuliHazeDarkResponse(0.48f, 0.14f, 0.15f, 0f, 0.55f, 1.5f)
    !dark && clearStyle -> LiuliHazeDarkResponse(0.55f, 0.10f, 0.42f, 0.08f, 0.17f, 1.05f)
    clearStyle -> LiuliHazeDarkResponse(0.42f, 0.25f, 0.22f, 0.12f, -0.18f, 1f)
    else -> LiuliHazeDarkResponse(0.38f, 0.32f, 0.08f, 0.08f, -0.22f, 1.1f)
}

/** [clearStyle] = 通透档（`GlassStyle.clear` 底）的深色响应，否则 regular 的（兼容既有测试入口·T1 钉值）。 */
internal fun liuliHazeDarkResponse(clearStyle: Boolean): LiuliHazeDarkResponse =
    liuliHazeOpticalResponse(clearStyle = clearStyle, dark = true)
