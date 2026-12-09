package com.situ.aichat.ui.liuli.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.data.model.GlassTier
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.ColorContrast
import com.situ.aichat.ui.designsystem.assertContrast
import com.situ.aichat.ui.designsystem.over
import com.situ.aichat.ui.liuli.designsystem.LiuliOnGlassLight
import com.situ.aichat.ui.liuli.glass.LiuliGlassRole
import com.situ.aichat.ui.liuli.home.liuliMomentsOverDarkBackdrop
import com.situ.aichat.ui.liuli.glass.liuliFrostedTint
import com.situ.aichat.ui.liuli.glass.liuliHazeOpticalResponse
import com.situ.aichat.ui.liuli.glass.liuliHazeRecipe
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Haze 2.1 卷一 T1-3 + T2-2：收起态悬浮玻璃顶栏跨深色底板高对比垫底（真机批 ⑨）。
 *
 * - T1-3：纯函数 [liuliOverlapsDarkCard] 五种边界 + 浅色 Haze 加厚与毛玻璃 +0.30f 柔白衬压三档深空色对比度独立验算；
 * - T2-2：[LiuliCompactTopBar] 在 `overDarkBackdrop` 切换时标题与后缀行为正常、单标题节点零回归。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliCompactTopBarBackdropTest {

    @get:Rule
    val compose = createComposeRule()

    private fun gradeChannel(c: Float, whitePoint: Float, contrast: Float): Float {
        val target = if (whitePoint > 0f) 1f else 0f
        val g = c + (target - c) * abs(whitePoint)
        return ((g - 0.5f) * (1f + contrast) + 0.5f).coerceIn(0f, 1f)
    }

    private fun hazeOverColor(tint: Color, under: Color, whitePoint: Float, contrast: Float): Color {
        val graded = Color(
            red = gradeChannel(under.red, whitePoint, contrast),
            green = gradeChannel(under.green, whitePoint, contrast),
            blue = gradeChannel(under.blue, whitePoint, contrast),
        )
        return over(tint, tint.alpha, graded)
    }

    @Test fun overlapsDarkCard_allFiveBoundaries() {
        val barBottom = 200f
        // ① 未收起
        assertFalse(liuliOverlapsDarkCard(collapsed = false, cardTopInRootPx = 80f, cardBottomInRootPx = 680f, barBottomInRootPx = barBottom))
        // ② 未测量（高 0 或顶栏无效）
        assertFalse(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = 0f, cardBottomInRootPx = 0f, barBottomInRootPx = barBottom))
        assertFalse(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = 80f, cardBottomInRootPx = 680f, barBottomInRootPx = 0f))
        // ③ 卡仍在顶栏下方
        assertFalse(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = 220f, cardBottomInRootPx = 820f, barBottomInRootPx = barBottom))
        // ④ 卡正穿过顶栏
        assertTrue(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = 120f, cardBottomInRootPx = 720f, barBottomInRootPx = barBottom))
        assertTrue(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = -400f, cardBottomInRootPx = 71f, barBottomInRootPx = barBottom))
        // ⑤ 卡滚出顶栏 65% 以上（底缘 ≤ barBottom * 0.35 = 70）
        assertFalse(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = -500f, cardBottomInRootPx = 70f, barBottomInRootPx = barBottom))
        assertFalse(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = -650f, cardBottomInRootPx = -50f, barBottomInRootPx = barBottom))
    }

    @Test fun overlapsDarkCard_worldSystemDisabledShortCircuitsEvenWithStaleCoords() {
        val barBottom = 200f
        // 模拟动态页在后台栈被关闭世界总开关时可能残留的历史重叠坐标 (120..720)
        val staleTop = 120f
        val staleBottom = 720f
        assertTrue(liuliOverlapsDarkCard(collapsed = true, cardTopInRootPx = staleTop, cardBottomInRootPx = staleBottom, barBottomInRootPx = barBottom))
        assertFalse(
            "世界总开关关闭时即便残留旧坐标，生产门控函数也必须短路返回 false",
            liuliMomentsOverDarkBackdrop(
                worldSystemEnabled = false,
                collapsed = true,
                heroTopPx = staleTop,
                heroBottomPx = staleBottom,
                barBottomPx = barBottom,
            ),
        )
        assertTrue(
            "世界总开关开启时生产门控函数保留原重叠加固判定",
            liuliMomentsOverDarkBackdrop(
                worldSystemEnabled = true,
                collapsed = true,
                heroTopPx = staleTop,
                heroBottomPx = staleBottom,
                barBottomPx = barBottom,
            ),
        )
    }

    @Test fun lightCompactTopBarBoost_meetsContrastOverDeepSpaceCardColors() {
        val deepSpaceStops = listOf(
            "深空顶 #0B0D1A" to Color(0xFF0B0D1A),
            "深空中 #17142B" to Color(0xFF17142B),
            "深空底 #24193C" to Color(0xFF24193C),
        )
        val thickTint = liuliHazeRecipe(LiuliGlassRole.Bar, GlassTier.SHEER, dark = false, thick = true).tint
        val lightReg = liuliHazeOpticalResponse(clearStyle = false, dark = false)
        val frostLight = liuliFrostedTint(dark = false, blurred = true)

        deepSpaceStops.forEach { (name, under) ->
            // Haze 加厚：经 2.1 regularLight 调色 + hazeThickLight 合成
            val hazeBg = hazeOverColor(thickTint, under, lightReg.whitePoint, lightReg.contrast)
            assertContrast(LiuliOnGlassLight.primary, hazeBg, 4.5, "Haze 加厚主字×$name")
            assertContrast(LiuliOnGlassLight.secondary, hazeBg, 4.5, "Haze 加厚次字×$name")

            // 毛玻璃档：先覆 frostLight，再叠复核 R1 裁决的 0.38f 柔白衬底，主/次字全 ≥ 4.5:1
            val frostBase = over(frostLight, frostLight.alpha, under)
            val frostBoosted = over(Color.White, DARK_CARD_FROST_BOOST_ALPHA, frostBase)
            assertContrast(LiuliOnGlassLight.primary, frostBoosted, 4.5, "毛玻璃+白衬主字×$name")
            assertContrast(LiuliOnGlassLight.secondary, frostBoosted, 4.5, "毛玻璃+白衬次字×$name")
        }

        // 负向对照：浅色毛玻璃不加柔白衬直接压 #0B0D1A，次字低于 4.5（证明垫底确为必需）
        val unboosted = over(frostLight, frostLight.alpha, Color(0xFF0B0D1A))
        assertTrue(
            "未垫底毛玻璃压深空卡应触发次字对比度不足，实测 ${ColorContrast.ratio(LiuliOnGlassLight.secondary, unboosted)}",
            ColorContrast.ratio(LiuliOnGlassLight.secondary, unboosted) < 4.5,
        )
    }

    @Test fun compactTopBar_togglingOverDarkBackdrop_preservesTitleAndSuffix() {
        var overDark by mutableStateOf(false)
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Box(Modifier.fillMaxSize()) {
                        LiuliCompactTopBar(
                            title = "动态",
                            visible = true,
                            overDarkBackdrop = overDark,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("动态").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).assertCountEquals(1)

        overDark = true
        compose.waitForIdle()
        compose.onNodeWithText("动态").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).assertCountEquals(1)

        overDark = false
        compose.waitForIdle()
        compose.onNodeWithText("动态").assertIsDisplayed()
    }
}
