package com.situ.aichat.ui.liuli.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T2-6：纯 GPU 外轮廓渐变柔影逐像素自证（图纸 2026-12-02 §4.2 / §5 E9 / §7）。
 *
 * 将 `CircleShape`（40dp）、`RoundedCornerShape(20.dp)`（200×80dp）、`LiuliShapes.pill`（200×44dp）、
 * `RectangleShape`（120×60dp）置于纯红底，昼/夜双模逐点验证：
 * 1. 形状内部中心及距边/角内侧 2dp 恒精确 `(255, 0, 0)`（0 像素内渗）；
 * 2. 左/右/底外侧 4dp 偏离纯红 ≥ 3；
 * 3. `offsetY = 8.dp` 时底外侧 4dp 偏移强度严格大于顶外侧 4dp；
 * 4. `alpha = 0f` / `blur = 0.dp` 全部外侧像素恒 `(255, 0, 0)`（零绘制短路）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LiuliSoftShadowPixelTest {

    @get:Rule
    val compose = createComposeRule()

    private class Shot(val bmp: Bitmap, val left: Float, val top: Float, val density: Float) {
        fun px(xDp: Float, yDp: Float): Int =
            bmp.getPixel((left + xDp * density).toInt(), (top + yDp * density).toInt())
    }

    private fun renderOnRed(
        shape: Shape,
        width: Dp,
        height: Dp,
        color: Color,
        offsetY: Dp = LiuliMaterials.cardShadowOffsetY,
        blur: Dp = LiuliMaterials.cardShadowBlur,
    ): Shot {
        var view: View? = null
        var origin = Offset.Zero
        compose.setContent {
            view = LocalView.current
            Box(Modifier.fillMaxSize().background(Color.Red)) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(width, height)
                        .onGloballyPositioned { origin = it.positionInRoot() }
                        .liuliSoftShadow(shape, color, offsetY, blur),
                )
            }
        }
        compose.waitForIdle()
        val v = checkNotNull(view)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return Shot(bmp, origin.x, origin.y, v.resources.displayMetrics.density)
    }

    private fun redDiff(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (255 - r) + g + b
    }

    private fun assertPureRed(pixel: Int, label: String) {
        assertEquals("$label 必须恒精确为纯红 (255,0,0)，实测 diff=${redDiff(pixel)}", 0, redDiff(pixel))
    }

    private fun verifyShape(shape: Shape, w: Float, h: Float, cornerInset: Float, dark: Boolean, label: String) {
        val shot = renderOnRed(shape, w.dp, h.dp, LiuliMaterials.cardShadow(dark))
        // 1. 内部零渗色：中心 + 四边内 2dp + 四角内侧安全点
        assertPureRed(shot.px(w / 2f, h / 2f), "$label 中心")
        assertPureRed(shot.px(w / 2f, 2f), "$label 顶边内 2dp")
        assertPureRed(shot.px(w / 2f, h - 2f), "$label 底边内 2dp")
        assertPureRed(shot.px(2f, h / 2f), "$label 左边内 2dp")
        assertPureRed(shot.px(w - 2f, h / 2f), "$label 右边内 2dp")
        assertPureRed(shot.px(cornerInset, cornerInset), "$label 左上角内")
        assertPureRed(shot.px(w - cornerInset, cornerInset), "$label 右上角内")
        assertPureRed(shot.px(cornerInset, h - cornerInset), "$label 左下角内")
        assertPureRed(shot.px(w - cornerInset, h - cornerInset), "$label 右下角内")

        // 2. 左/右/底外侧 4dp 偏移 ≥ 3
        val leftDiff = redDiff(shot.px(-4f, h / 2f))
        val rightDiff = redDiff(shot.px(w + 4f, h / 2f))
        val bottomDiff = redDiff(shot.px(w / 2f, h + 4f))
        val topDiff = redDiff(shot.px(w / 2f, -4f))
        assertTrue("$label 左外 4dp 偏移=$leftDiff 应 ≥ 3", leftDiff >= 3)
        assertTrue("$label 右外 4dp 偏移=$rightDiff 应 ≥ 3", rightDiff >= 3)
        assertTrue("$label 底外 4dp 偏移=$bottomDiff 应 ≥ 3", bottomDiff >= 3)

        // 3. offsetY = 8dp 时底外侧 4dp 严格强于顶外侧 4dp
        assertTrue("$label 底影($bottomDiff) 应严格强于顶影($topDiff)", bottomDiff > topDiff)
    }

    @Test fun circleShape_light_zeroBleedAndOuterShadow() =
        verifyShape(CircleShape, 40f, 40f, cornerInset = 8f, dark = false, label = "浅圆")

    @Test fun circleShape_dark_zeroBleedAndOuterShadow() =
        verifyShape(CircleShape, 40f, 40f, cornerInset = 8f, dark = true, label = "深圆")

    @Test fun roundedCard20dp_light_zeroBleedAndOuterShadow() =
        verifyShape(RoundedCornerShape(20.dp), 200f, 80f, cornerInset = 8f, dark = false, label = "浅卡20")

    @Test fun roundedCard20dp_dark_zeroBleedAndOuterShadow() =
        verifyShape(RoundedCornerShape(20.dp), 200f, 80f, cornerInset = 8f, dark = true, label = "深卡20")

    @Test fun pillShape_light_zeroBleedAndOuterShadow() =
        verifyShape(LiuliShapes.pill, 200f, 44f, cornerInset = 9f, dark = false, label = "浅胶囊")

    @Test fun pillShape_dark_zeroBleedAndOuterShadow() =
        verifyShape(LiuliShapes.pill, 200f, 44f, cornerInset = 9f, dark = true, label = "深胶囊")

    @Test fun rectangleShape_light_zeroBleedAndOuterShadow() =
        verifyShape(RectangleShape, 120f, 60f, cornerInset = 2f, dark = false, label = "浅矩形")

    @Test fun rectangleShape_dark_zeroBleedAndOuterShadow() =
        verifyShape(RectangleShape, 120f, 60f, cornerInset = 2f, dark = true, label = "深矩形")

    @Test fun zeroAlpha_shortCircuitsToNoDraw() {
        val shot = renderOnRed(RoundedCornerShape(20.dp), 120.dp, 60.dp, color = Color.Black.copy(alpha = 0f))
        assertPureRed(shot.px(-4f, 30f), "alpha=0 左外")
        assertPureRed(shot.px(124f, 30f), "alpha=0 右外")
        assertPureRed(shot.px(60f, -4f), "alpha=0 顶外")
        assertPureRed(shot.px(60f, 64f), "alpha=0 底外")
    }

    @Test fun zeroBlur_shortCircuitsToNoDraw() {
        val shot = renderOnRed(RoundedCornerShape(20.dp), 120.dp, 60.dp, color = LiuliMaterials.cardShadow(true), blur = 0.dp)
        assertPureRed(shot.px(-4f, 30f), "blur=0 左外")
        assertPureRed(shot.px(124f, 30f), "blur=0 右外")
        assertPureRed(shot.px(60f, -4f), "blur=0 顶外")
        assertPureRed(shot.px(60f, 64f), "blur=0 底外")
    }
}
