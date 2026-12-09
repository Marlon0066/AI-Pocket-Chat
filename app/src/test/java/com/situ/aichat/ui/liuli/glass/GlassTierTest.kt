package com.situ.aichat.ui.liuli.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.designsystem.assertContrast
import com.situ.aichat.ui.designsystem.over
import com.situ.aichat.ui.liuli.designsystem.LiuliOnGlassDark
import com.situ.aichat.ui.liuli.designsystem.LiuliOnGlassLight
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T1-1：琉璃玻璃极简统一 Haze 纯函数（卷二图纸 §3.1 / §7 T1-1）。
 *
 * 断言值在测试里**重打字面量**（不引用 `LiuliGlassSpec`）：落值改一格 = 玻璃长相走样或字压不住。
 * 覆盖 E1/E2（API 33..37 → HAZE，API 29..32 → TINT_ONLY）、四角色配方（Bar/Button/Lens/Panel）及 `thick = true`、
 * 以及 `liuliFallbackUnderlay` + `liuliFallbackTint` 对比度 ≥ 4.5:1。
 */
class GlassTierTest {

    private val white = Color.White
    private val duskBase = Color(0xFF14121E)
    private val duskFrost = Color(0xFF1E1A30)

    private fun assertColor(expected: Color, actual: Color, label: String) =
        assertEquals(label, expected.toArgb(), actual.toArgb())

    // ── resolveGlassEngine（E1 / E2） ──

    @Test fun resolveGlassEngine_android13PlusIsHaze_belowIsTintOnly() {
        for (sdk in 33..37) {
            assertEquals("sdk=$sdk 应走 HAZE", LiuliGlassEngine.HAZE, resolveGlassEngine(sdk))
        }
        for (sdk in 29..32) {
            assertEquals("sdk=$sdk 应走 TINT_ONLY", LiuliGlassEngine.TINT_ONLY, resolveGlassEngine(sdk))
        }
        assertEquals(listOf(LiuliGlassEngine.HAZE, LiuliGlassEngine.TINT_ONLY), LiuliGlassEngine.entries.toList())
    }

    // ── liuliHazeRecipe ──

    @Test fun hazeRecipe_panel_isRegularStandard() {
        val light = liuliHazeRecipe(LiuliGlassRole.Panel, dark = false)
        assertEquals("Panel/浅 clear?", false, light.clearStyle)
        assertColor(white.copy(alpha = 0.30f), light.tint, "Panel/浅")
        val dark = liuliHazeRecipe(LiuliGlassRole.Panel, dark = true)
        assertEquals("Panel/深 clear?", false, dark.clearStyle)
        assertColor(duskBase.copy(alpha = 0.50f), dark.tint, "Panel/深")
    }

    @Test fun hazeRecipe_thick_isRegularThickened_forEveryNonLensRole() {
        listOf(LiuliGlassRole.Bar, LiuliGlassRole.Panel, LiuliGlassRole.Button).forEach { role ->
            val light = liuliHazeRecipe(role, dark = false, thick = true)
            assertEquals("$role/浅/加厚 clear?", false, light.clearStyle)
            assertColor(white.copy(alpha = 0.52f), light.tint, "$role/浅/加厚")
            val dark = liuliHazeRecipe(role, dark = true, thick = true)
            assertEquals("$role/深/加厚 clear?", false, dark.clearStyle)
            assertColor(duskBase.copy(alpha = 0.62f), dark.tint, "$role/深/加厚")
        }
    }

    @Test fun hazeRecipe_lens_isClearLensTint_everywhere() {
        listOf(false, true).forEach { thick ->
            val light = liuliHazeRecipe(LiuliGlassRole.Lens, dark = false, thick = thick)
            assertEquals("Lens/浅/thick=$thick clear?", true, light.clearStyle)
            assertColor(white.copy(alpha = 0.30f), light.tint, "Lens/浅/thick=$thick")
            val dark = liuliHazeRecipe(LiuliGlassRole.Lens, dark = true, thick = thick)
            assertEquals("Lens/深/thick=$thick clear?", true, dark.clearStyle)
            assertColor(white.copy(alpha = 0.10f), dark.tint, "Lens/深/thick=$thick")
        }
    }

    @Test fun hazeRecipe_barAndButton_areClearSheer() {
        listOf(LiuliGlassRole.Bar, LiuliGlassRole.Button).forEach { role ->
            val sheerLight = liuliHazeRecipe(role, dark = false)
            assertEquals("$role/浅 clear?", true, sheerLight.clearStyle)
            assertColor(white.copy(alpha = 0.14f), sheerLight.tint, "$role/浅")
            val sheerDark = liuliHazeRecipe(role, dark = true)
            assertEquals("$role/深 clear?", true, sheerDark.clearStyle)
            assertColor(duskBase.copy(alpha = 0.28f), sheerDark.tint, "$role/深")
        }
    }

    // ── liuliFallbackTint & liuliFallbackUnderlay ──

    @Test fun fallbackTint_lightAndDark() {
        assertColor(white.copy(alpha = 0.88f), liuliFallbackTint(dark = false), "浅·兜底")
        assertColor(duskFrost.copy(alpha = 0.86f), liuliFallbackTint(dark = true), "深·兜底")
    }

    @Test fun fallbackUnderlay_isOpaqueRaisedPaper_andCompositeMeetsContrast() {
        assertColor(white, liuliFallbackUnderlay(dark = false), "浅·垫底")
        assertColor(Color(0xFF1D1A2E), liuliFallbackUnderlay(dark = true), "深·垫底")
        assertEquals(1f, liuliFallbackUnderlay(dark = false).alpha)
        assertEquals(1f, liuliFallbackUnderlay(dark = true).alpha)

        listOf(false to LiuliOnGlassLight, true to LiuliOnGlassDark).forEach { (dark, onGlass) ->
            val tint = liuliFallbackTint(dark)
            val bg = over(tint, tint.alpha, liuliFallbackUnderlay(dark))
            val tag = if (dark) "深" else "浅"
            assertContrast(onGlass.primary, bg, 4.5, "$tag 兜底主字")
            assertContrast(onGlass.secondary, bg, 4.5, "$tag 兜底次字")
        }
    }

    // ── liuliGlassElevation ──

    @Test fun elevation_buttonAndLensAre2dp_barAndPanelAre8dp() {
        assertEquals(2.dp, liuliGlassElevation(LiuliGlassRole.Button))
        assertEquals(2.dp, liuliGlassElevation(LiuliGlassRole.Lens))
        assertEquals(8.dp, liuliGlassElevation(LiuliGlassRole.Bar))
        assertEquals(8.dp, liuliGlassElevation(LiuliGlassRole.Panel))
    }
}
