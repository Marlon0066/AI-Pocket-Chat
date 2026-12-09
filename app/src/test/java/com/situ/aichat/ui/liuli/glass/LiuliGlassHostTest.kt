package com.situ.aichat.ui.liuli.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.situ.aichat.ui.liuli.designsystem.LiuliShapes
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2：琉璃统一玻璃宿主（卷二极简统一 Haze，移除 `FROSTED_BLUR` / `BackdropState`）：
 *
 * 钉：① API 34 下 content 与 overlay 里三种角色的玻璃片同时渲染（走 Haze 分支）；
 * ② overlay 拿得到宿主、content 拿不到；③ 宿主外 / 显式关模糊的玻璃退着色不崩；
 * ④ 安卓 11（API 30）下退 `TINT_ONLY` 照常渲染；⑤ 宿主关门（`active = false`）后 overlay 拿到 null、两槽照常。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliGlassHostTest {

    @get:Rule
    val compose = createComposeRule()

    @Composable
    private fun ThreeRoles(dark: Boolean = false) {
        Column {
            Box(Modifier.size(width = 200.dp, height = 44.dp).liuliGlass(LiuliShapes.pill, dark = dark)) {
                Text("条上的字")
            }
            Box(Modifier.size(200.dp).liuliGlass(LiuliShapes.overlay, dark = dark, role = LiuliGlassRole.Panel)) {
                Text("面板上的字")
            }
            Box(Modifier.size(60.dp).liuliGlass(CircleShape, dark = dark, role = LiuliGlassRole.Button)) {
                Text("钮")
            }
        }
    }

    private fun assertAllFourShown() {
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("条上的字").assertIsDisplayed()
        compose.onNodeWithText("面板上的字").assertIsDisplayed()
        compose.onNodeWithText("钮").assertIsDisplayed()
    }

    private fun showHost(dark: Boolean = false) {
        compose.setContent {
            LiuliGlassHost(
                modifier = Modifier.fillMaxSize(),
                content = { Text("内容") },
                overlay = { ThreeRoles(dark = dark) },
            )
        }
        compose.waitForIdle()
    }

    @Test fun hazeHost_lightAndDark_contentAndThreeRolesRender() {
        showHost(dark = false)
        assertAllFourShown()
    }

    @Test fun hazeHost_dark_contentAndThreeRolesRender() {
        showHost(dark = true)
        assertAllFourShown()
    }

    @Test fun overlaySeesHost_contentDoesNot() {
        var inOverlay: LiuliGlassHostState? = null
        var inContent: LiuliGlassHostState? = null
        var contentRan = false
        compose.setContent {
            LiuliGlassHost(
                modifier = Modifier.fillMaxSize(),
                content = {
                    inContent = LocalLiuliGlassHost.current
                    contentRan = true
                    Text("内容")
                },
                overlay = {
                    inOverlay = LocalLiuliGlassHost.current
                    Text("浮层")
                },
            )
        }
        compose.waitForIdle()
        assertTrue("content 槽必须真的组合过", contentRan)
        assertNotNull("overlay 里的玻璃片靠它取景", inOverlay)
        assertNull("content 里不该拿到宿主（放进 content 会取到自己）", inContent)
    }

    @Test fun glassOutsideHost_lightAndDark_degradeWithoutCrashing() {
        compose.setContent {
            Column {
                Box(Modifier.size(80.dp).liuliGlass(CircleShape, dark = false)) { Text("无宿主浅") }
                Box(Modifier.size(80.dp).liuliGlass(CircleShape, dark = true)) { Text("无宿主深") }
            }
        }
        compose.onNodeWithText("无宿主浅").assertIsDisplayed()
        compose.onNodeWithText("无宿主深").assertIsDisplayed()
    }

    @Test fun blurDisabledGlassInOverlay_stillShowsText() {
        compose.setContent {
            LiuliGlassHost(
                modifier = Modifier.fillMaxSize(),
                content = { Text("内容") },
                overlay = {
                    Box(
                        Modifier.size(200.dp)
                            .liuliGlass(LiuliShapes.overlay, dark = false, role = LiuliGlassRole.Panel, blurEnabled = false),
                    ) { Text("关模糊的面板") }
                },
            )
        }
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("关模糊的面板").assertIsDisplayed()
    }

    @Config(sdk = [30], qualifiers = "zh-rCN-w411dp-h891dp")
    @Test fun android11_rendersAsTintOnly() {
        showHost()
        assertAllFourShown()
    }

    @Test fun closingTheGate_givesOverlayNullHost_andBothSlotsStillRender() {
        var active by mutableStateOf(true)
        var seen: LiuliGlassHostState? = null
        compose.setContent {
            LiuliGlassHost(
                modifier = Modifier.fillMaxSize(),
                active = active,
                content = { Text("内容") },
                overlay = {
                    seen = LocalLiuliGlassHost.current
                    Box(Modifier.size(60.dp).liuliGlass(CircleShape, dark = false, role = LiuliGlassRole.Button)) {
                        Text("钮")
                    }
                },
            )
        }
        compose.waitForIdle()
        assertNotNull("开门时 overlay 拿得到宿主", seen)
        compose.runOnIdle { active = false }
        compose.waitForIdle()
        assertNull("关门后 overlay 拿到 null 宿主（玻璃退着色）", seen)
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("钮").assertIsDisplayed()
    }
}
