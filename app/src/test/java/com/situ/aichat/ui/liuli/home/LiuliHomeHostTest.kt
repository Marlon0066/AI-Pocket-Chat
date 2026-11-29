package com.situ.aichat.ui.liuli.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.liuli.glass.LiuliGlassHost
import com.situ.aichat.ui.liuli.glass.LiuliGlassHostState
import com.situ.aichat.ui.liuli.glass.LocalLiuliGlassHost
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-7：主页宿主与它的门（双脸底栏重构退役缩丸后保留三核心断言）：
 * ① 暖陶下宿主为纯 Box 且 overlay 无 `LocalLiuliGlassHost`；
 * ② 琉璃下 overlay 拿得到 `LocalLiuliGlassHost`；
 * ③ 门关上后结构恒定且 overlay 拿到 null 宿主（玻璃退着色）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliHomeHostTest {

    @get:Rule
    val compose = createComposeRule()

    private fun host(skin: AppSkin, onBackdrop: (LiuliGlassHostState?) -> Unit) {
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = skin) {
                CompositionLocalProvider(LocalAppHaptics provides mockk<AppHaptics>(relaxed = true)) {
                    LiuliHomeHost(
                        active = true,
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            onBackdrop(LocalLiuliGlassHost.current)
                            Text("底栏")
                        },
                    ) {
                        Text("内容")
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun 暖陶下是纯Box且overlay没有背景宿主() {
        var seen: LiuliGlassHostState? = null
        var called = false
        host(AppSkin.CLAY) { seen = it; called = true }
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("底栏").assertIsDisplayed()
        assertEquals("bottomBar 槽必须真的组合过", true, called)
        assertNull("暖陶下不该有 LocalLiuliGlassHost（一层都不取景）", seen)
    }

    @Test fun 琉璃下overlay拿得到背景宿主() {
        var seen: LiuliGlassHostState? = null
        host(AppSkin.LIULI) { seen = it }
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("底栏").assertIsDisplayed()
        assertNotNull("底栏那片玻璃靠它切模糊", seen)
    }

    @Test fun 关门后overlay拿到空宿主而两槽照常渲染() {
        val active = mutableStateOf(true)
        var seen: LiuliGlassHostState? = null
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                LiuliGlassHost(
                    modifier = Modifier.fillMaxSize(),
                    active = active.value,
                    content = { Text("内容") },
                    overlay = {
                        seen = LocalLiuliGlassHost.current
                        Text("底栏")
                    },
                )
            }
        }
        compose.waitForIdle()
        assertNotNull("开门时 overlay 拿得到宿主", seen)
        compose.runOnIdle { active.value = false }
        compose.waitForIdle()
        assertNull("关门后 overlay 拿到 null 宿主", seen)
        compose.onNodeWithText("内容").assertIsDisplayed()
        compose.onNodeWithText("底栏").assertIsDisplayed()
    }
}
