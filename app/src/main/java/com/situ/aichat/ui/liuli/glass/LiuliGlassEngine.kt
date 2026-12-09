package com.situ.aichat.ui.liuli.glass

import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/** Haze 完整玻璃（模糊 + 折射 + 高光）的 API 门：RuntimeShader 需安卓 13（API 33）。 */
internal const val HAZE_MIN_SDK = 33

/** 本机能否运行 Haze 完整玻璃（安卓 13 及以上）。 */
val hazeGlassSupported: Boolean get() = Build.VERSION.SDK_INT >= HAZE_MIN_SDK

/**
 * 玻璃片的四种角色（设计稿 ② 玻璃规则）：
 * - [Bar]：浮在柔光底上的小件——顶栏、输入栏、底栏、日期胶囊这类条与胶囊；
 * - [Panel]：大面板——底部面板、对话框、菜单、加号面板、长按菜单、提示条（regular + 标准底色）；
 * - [Button]：圆钮 / 小药丸钮（影缩到 2dp）；
 * - [Lens]：底栏选中 / 分段条滑块的透镜（clear 样式 + 亮一层的白）。
 */
enum class LiuliGlassRole { Bar, Panel, Button, Lens }

/** 两种画法：Haze 实时液态玻璃 / 只着色不透明兜底（API ≤ 12、无宿主或停录）。 */
internal enum class LiuliGlassEngine { HAZE, TINT_ONLY }

/** 宿主与玻璃片共用的引擎判定（纯函数·T1）：API 33+ 走 Haze，其余一律走轻量只着色兜底。 */
internal fun resolveGlassEngine(sdk: Int): LiuliGlassEngine =
    if (sdk >= HAZE_MIN_SDK) LiuliGlassEngine.HAZE else LiuliGlassEngine.TINT_ONLY

/** Haze 配方：[clearStyle] = 用官方 `GlassStyle.clear`（否则 `regular`）；[tint] = 叠在折射内容上的底色（含透明度）。 */
internal data class LiuliHazeRecipe(val clearStyle: Boolean, val tint: Color)

/**
 * Haze 配方表（纯函数·T1·卷二极简统一）：透镜恒 clear + 透镜白；壁纸/深色底加厚（[thick]）→ regular + 加厚底色；
 * 大面板 → regular + 标准底色；其余小件（Bar / Button）统一通透配方（clear + 薄底色）。
 */
internal fun liuliHazeRecipe(role: LiuliGlassRole, dark: Boolean, thick: Boolean = false): LiuliHazeRecipe = when {
    role == LiuliGlassRole.Lens ->
        LiuliHazeRecipe(clearStyle = true, tint = if (dark) LiuliGlassSpec.hazeLensDark else LiuliGlassSpec.hazeLensLight)
    thick ->
        LiuliHazeRecipe(clearStyle = false, tint = if (dark) LiuliGlassSpec.hazeThickDark else LiuliGlassSpec.hazeThickLight)
    role == LiuliGlassRole.Panel ->
        LiuliHazeRecipe(clearStyle = false, tint = if (dark) LiuliGlassSpec.hazeStandardDark else LiuliGlassSpec.hazeStandardLight)
    else ->
        LiuliHazeRecipe(clearStyle = true, tint = if (dark) LiuliGlassSpec.hazeSheerDark else LiuliGlassSpec.hazeSheerLight)
}

/** 只着色兜底染色（纯函数·T1）：厚到压住身后内容。 */
internal fun liuliFallbackTint(dark: Boolean): Color =
    if (dark) LiuliGlassSpec.fallbackDark else LiuliGlassSpec.fallbackLight

/** 只着色兜底的不透明垫底（卷一复核 R1 🔴-1·纯函数·T1）：染色画在它上面，兜底玻璃整片不透明。 */
internal fun liuliFallbackUnderlay(dark: Boolean): Color =
    if (dark) LiuliGlassSpec.fallbackUnderlayDark else LiuliGlassSpec.fallbackUnderlayLight

/** 影高：圆钮 / 透镜 2dp；轻浮底栏 opt-in 4dp；其余 8dp（纯函数·T1）。 */
internal fun liuliGlassElevation(role: LiuliGlassRole, softFloating: Boolean = false): Dp = when {
    role == LiuliGlassRole.Button || role == LiuliGlassRole.Lens -> LiuliGlassSpec.buttonShadowElevation
    softFloating -> LiuliGlassSpec.floatingBarShadowElevation
    else -> LiuliGlassSpec.shadowElevation
}
