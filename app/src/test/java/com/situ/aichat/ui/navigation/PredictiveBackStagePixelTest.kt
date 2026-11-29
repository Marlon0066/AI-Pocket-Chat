package com.situ.aichat.ui.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.designsystem.AppElevation
import com.situ.aichat.ui.liuli.designsystem.LiuliMaterials
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 页面返回与全局转场丝滑化像素 T2（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §7 T2-3）。
 *
 * NATIVE 光栅化验证：静止零装饰、手势与按钮返回半程右半屏 100% 不透明零透底、左半屏平区等于底页叠 0.05 暗纱、
 * 分界线左 2dp 侧影显著更暗、琉璃左内缘 1dp 玻璃亮边（暖陶无）、便签微缩舞台底及收尾零残留。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PredictiveBackStagePixelTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topRoutes = setOf("chats")
    private lateinit var nav: NavHostController
    private var view: View? = null
    private val input = DirectNavigationEventInput()
    private var frameMs = 0L

    private val pageA = Color(0xFFD8CFC4)
    private val pageB = Color(0xFF707888)

    private fun launch(skin: AppSkin, targetRoute: String = "settings") {
        compose.setContent {
            view = LocalView.current
            AIPocketChatTheme(darkTheme = false, skin = skin) {
                val navController = rememberNavController()
                nav = navController
                val motion = rememberPredictiveBackMotion(navController, topRoutes)
                CompositionLocalProvider(LocalPredictiveBackMotion provides motion) {
                    NavHost(
                        navController = navController,
                        startDestination = "chats",
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = { appEnterTransition(topRoutes, motion) },
                        exitTransition = { appExitTransition(topRoutes, motion) },
                        popEnterTransition = { appPopEnterTransition(topRoutes, motion) },
                        popExitTransition = { appPopExitTransition(topRoutes, motion) },
                        predictivePopEnterTransition = { BackCardHoldEnter },
                        predictivePopExitTransition = { e -> backCardHoldExit(motion, e) },
                    ) {
                        backCardComposable("chats") { Box(Modifier.fillMaxSize().background(pageA)) }
                        backCardComposable("settings") { Box(Modifier.fillMaxSize().background(pageB)) }
                        backCardComposable("diaryCompose") { Box(Modifier.fillMaxSize().background(pageB)) }
                    }
                }
            }
        }
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }
        compose.runOnUiThread { nav.navigate(targetRoute) }
        compose.waitForIdle()
    }

    private fun dragTo(progress: Float) {
        val y = checkNotNull(view).height / 2f
        compose.runOnUiThread { input.backStarted(NavigationEvent(NavigationEvent.EDGE_LEFT, 0f, 2f, y, frameMs++)) }
        compose.waitForIdle()
        compose.runOnUiThread { input.backProgressed(NavigationEvent(NavigationEvent.EDGE_LEFT, progress, 2f, y, frameMs++)) }
        compose.waitForIdle()
    }

    private fun snapshot(): Bitmap {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val v = checkNotNull(view)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.BLACK)
        compose.runOnUiThread { v.draw(Canvas(bmp)) }
        return bmp
    }

    private data class Rgb(val r: Int, val g: Int, val b: Int)

    private fun Bitmap.rgb(x: Float, y: Float): Rgb {
        val c = getPixel(x.toInt(), y.toInt())
        return Rgb(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
    }

    private fun Color.rgb(): Rgb {
        val c = toArgb()
        return Rgb(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
    }

    private fun over(dst: Rgb, src: Rgb, alpha: Float) = Rgb(
        (src.r * alpha + dst.r * (1f - alpha)).toInt(),
        (src.g * alpha + dst.g * (1f - alpha)).toInt(),
        (src.b * alpha + dst.b * (1f - alpha)).toInt(),
    )

    private fun assertRgb(msg: String, expected: Rgb, actual: Rgb, tol: Int = 3) {
        assertEquals("$msg R（期望 $expected 实得 $actual）", expected.r.toFloat(), actual.r.toFloat(), tol.toFloat())
        assertEquals("$msg G（期望 $expected 实得 $actual）", expected.g.toFloat(), actual.g.toFloat(), tol.toFloat())
        assertEquals("$msg B（期望 $expected 实得 $actual）", expected.b.toFloat(), actual.b.toFloat(), tol.toFloat())
    }

    private val d get() = compose.density.density

    @Test
    fun 静止时零装饰_全屏逐点为前景页本色() {
        launch(AppSkin.LIULI)
        val bmp = snapshot()
        val w = bmp.width; val h = bmp.height
        for ((x, y) in listOf(1.5f to 0.5f * h, 0.02f * w to 0.01f * h, 0.5f * w to 0.5f * h, w - 3f to h - 3f)) {
            assertRgb("静止 ($x,$y)", pageB.rgb(), bmp.rgb(x, y))
        }
    }

    @Test
    fun 暖陶手势半程_右半屏100实底零透底_左半屏平区等于5暗纱_分界线左2dp侧影更暗_内缘无亮边() {
        launch(AppSkin.CLAY)
        dragTo(0.5f)
        val bmp = snapshot()
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        val divX = 0.5f * w
        val midY = 0.5f * h

        // 右半屏前景页 100% 不透明，零透出 pageA
        assertRgb("右半屏前景本色", pageB.rgb(), bmp.rgb(0.75f * w, midY))
        // 左半屏远离侧影区：底页 + 0.10 * (1 - 0.5) = 0.05 暖陶投影墨暗纱
        val expectedVeil = over(pageA.rgb(), AppElevation.shadowInk.rgb(), 0.05f)
        val flatLeft = bmp.rgb(0.15f * w, midY)
        assertRgb("左半屏 5% 暗纱", expectedVeil, flatLeft)

        // 分界线左 2dp 受左侧柔影压暗
        val nearShadow = bmp.rgb(divX - 2f * d, midY)
        assertTrue(
            "分界线左 2dp 应显著暗于平区：平区 $flatLeft 实得 $nearShadow",
            flatLeft.r - nearShadow.r >= 10 && flatLeft.g - nearShadow.g >= 10 && flatLeft.b - nearShadow.b >= 10,
        )
        // 暖陶分界线右内缘 1dp 内无玻璃亮边
        assertRgb("暖陶左内缘无亮边", pageB.rgb(), bmp.rgb(divX + 1.5f, midY))
    }

    @Test
    fun 琉璃手势半程_分界线右内缘有1dp玻璃亮边_顶底边不误画亮边() {
        launch(AppSkin.LIULI)
        dragTo(0.5f)
        val bmp = snapshot()
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        val divX = 0.5f * w
        val midY = 0.5f * h

        val expectedLiuliVeil = over(pageA.rgb(), LiuliMaterials.cardShadow(dark = false).copy(alpha = 1f).rgb(), 0.05f)
        assertRgb("琉璃左半屏 5% 晨光紫暗纱", expectedLiuliVeil, bmp.rgb(0.15f * w, midY))

        val rimPixel = bmp.rgb(divX + 1.5f, midY)
        val innerPixel = bmp.rgb(divX + 10f * d, midY)
        assertRgb("前景页内部本色", pageB.rgb(), innerPixel)
        assertTrue("琉璃左内缘 1dp 亮边显著提亮：内 $innerPixel 缘 $rimPixel", rimPixel.r - innerPixel.r >= 60)
        // 仅左内缘有亮边，顶边中右段不画多余白边
        assertRgb("顶边右段无多余白边", pageB.rgb(), bmp.rgb(0.80f * w, 1.5f))
    }

    @Test
    fun 按钮popBackStack半程_两页均100实底无半透明文字叠影() {
        launch(AppSkin.CLAY)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(80)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val bmp = snapshot()
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        // 80ms 时前景页滑至右侧，右端仍为 100% 纯 pageB（旧实现 50% fade 会混入 pageA）
        assertRgb("按钮返回前景页无半透明透底", pageB.rgb(), bmp.rgb(0.95f * w, 0.5f * h))
    }

    @Test
    fun 便签路由下滑露出琉璃柔光舞台底_松手收尾完零残留() {
        launch(AppSkin.LIULI, targetRoute = "diaryCompose")
        dragTo(0.5f)
        val midBmp = snapshot()
        val leftGlow = midBmp.rgb(0.12f * midBmp.width, 3f)
        val rightGlow = midBmp.rgb(0.88f * midBmp.width, 3f)
        // 底页微缩 0.9825 顶边约 11px 缝由 drawBackCardStage 铺琉璃四团柔光（左上桃色、右上偏紫）
        assertTrue("舞台左上桃光 vs 右上紫光：$leftGlow vs $rightGlow", rightGlow.b - leftGlow.b >= 15)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { input.backCompleted() }
        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true
        val endBmp = snapshot()
        val ew = endBmp.width.toFloat(); val eh = endBmp.height.toFloat()
        for ((x, y) in listOf(2f to 2f, 0.5f * ew to 0.5f * eh, ew - 3f to eh - 3f)) {
            assertRgb("收尾完 ($x,$y)", pageA.rgb(), endBmp.rgb(x, y))
        }

        // 非手势按钮关闭便签同样满屏铺琉璃柔光舞台底，顶边 3px 缝零素白漏边
        compose.runOnUiThread { nav.navigate("diaryCompose") }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(80)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val btnMidBmp = snapshot()
        val btnLeftGlow = btnMidBmp.rgb(0.12f * btnMidBmp.width, 3f)
        val btnRightGlow = btnMidBmp.rgb(0.88f * btnMidBmp.width, 3f)
        assertTrue("非手势便签关闭顶缝同样铺琉璃柔光：$btnLeftGlow vs $btnRightGlow", btnRightGlow.b - btnLeftGlow.b >= 15)
    }
}
