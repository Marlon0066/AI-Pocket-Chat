package com.situ.aichat.ui.liuli.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.glass.liuliWindowGlass
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Haze 2.1 卷一 T2-4（E6 · 销挂账 A-1）：白底兜底玻璃面板上未聚焦 [LiuliField] 的微凹槽底与 1dp 描边真实像素回归。
 *
 * 在宿主外纯白兜底面板（[liuliWindowGlass] 无宿主 → 浅色不透明纯白）中渲染 [LiuliField]，用 `View.draw(Canvas(Bitmap))`
 * 采样三处像素：面板纯白背景、输入框内部槽底、输入框顶沿 1dp 轮廓边；断言内部槽底差值 ≥ 8、边框差值 ≥ 20。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LiuliFieldFallbackSheetPixelTest {

    @get:Rule
    val compose = createComposeRule()

    private fun rgb(pixel: Int): Triple<Int, Int, Int> =
        Triple((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)

    private fun maxChannelDiff(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int =
        max(abs(a.first - b.first), max(abs(a.second - b.second), abs(a.third - b.third)))

    @Test fun lightFallbackSheet_unfocusedLiuliField_hasDistinctFillAndRim() {
        var view: View? = null
        compose.setContent {
            view = LocalView.current
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    Box(Modifier.fillMaxSize().background(Color(0xFFDDDDDD)).padding(16.dp)) {
                        // 宿主外兜底玻璃面板：模拟毛玻璃档或独立窗口兜底态的纯白弹层底。
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .liuliWindowGlass(LiuliShapes.sheetFloating, dark = false)
                                .padding(horizontal = 24.dp, vertical = 24.dp),
                        ) {
                            Spacer(Modifier.height(100.dp))
                            LiuliField(
                                value = "",
                                onValueChange = {},
                                modifier = Modifier.fillMaxWidth().testTag("field"),
                            )
                            Spacer(Modifier.height(40.dp))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        val v = checkNotNull(view)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))

        val density = compose.density.density
        val bounds = compose.onNodeWithTag("field").getUnclippedBoundsInRoot()
        val cx = ((bounds.left.value + bounds.right.value) * 0.5f * density).roundToInt()
        val topPx = (bounds.top.value * density).roundToInt()
        val midY = ((bounds.top.value + bounds.bottom.value) * 0.5f * density).roundToInt()
        val sheetBgY = ((bounds.top.value - 12f) * density).roundToInt()

        val panelRgb = rgb(bmp.getPixel(cx, sheetBgY))
        val interiorRgb = rgb(bmp.getPixel(cx, midY))
        val rimRgb = ((topPx - 1)..(topPx + 2))
            .map { y -> rgb(bmp.getPixel(cx, y.coerceIn(0, bmp.height - 1))) }
            .maxBy { maxChannelDiff(panelRgb, it) }

        assertTrue("兜底面板背景应为纯白，实测 $panelRgb", panelRgb.first >= 250 && panelRgb.second >= 250 && panelRgb.third >= 250)
        val fillDiff = maxChannelDiff(panelRgb, interiorRgb)
        val rimDiff = maxChannelDiff(panelRgb, rimRgb)
        assertTrue("输入框槽底相对面板纯白最大通道差须 ≥ 8，实测 $fillDiff（panel=$panelRgb, fill=$interiorRgb）", fillDiff >= 8)
        assertTrue("输入框 1dp 轮廓边相对面板纯白最大通道差须 ≥ 20，实测 $rimDiff（panel=$panelRgb, rim=$rimRgb）", rimDiff >= 20)
    }
}
