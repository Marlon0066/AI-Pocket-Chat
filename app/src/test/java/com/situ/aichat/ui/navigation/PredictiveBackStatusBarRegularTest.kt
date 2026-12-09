package com.situ.aichat.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-5（卷一 §4.2 #4 / E6）：
 * 1. 常规 Push/Pop 进出暗顶页（如深色壁纸/线下见面）跨越 35% 进度阈值才切状态栏图标色；
 * 2. `ChatSystemBarsEffect(chatWallpaper = null, offlineChrome = false)`（`!engage`）短路零窗口写入。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PredictiveBackStatusBarRegularTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun regularPushAndPop_switchesStatusBarLightAt35PercentThreshold() {
        val topRoutes = setOf("chats")
        lateinit var nav: NavHostController
        lateinit var motion: PredictiveBackMotion
        val applied = mutableListOf<Boolean>()

        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                val navController = rememberNavController()
                nav = navController
                motion = rememberPredictiveBackMotion(navController, topRoutes)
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
                        backCardComposable("chats") {
                            RegisterPredictiveBackLightStatusBars(lightStatusBars = true)
                            Box(Modifier.fillMaxSize().background(Color.White))
                        }
                        backCardComposable("darkChat") {
                            RegisterPredictiveBackLightStatusBars(lightStatusBars = false)
                            Box(Modifier.fillMaxSize().background(Color.Black))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        motion.applyWindowLightStatusBars = { applied.add(it) }

        // Push chats(light=true) -> darkChat(light=false)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("darkChat") }
        compose.mainClock.advanceTimeByFrame()
        // 300ms Push：16ms 时 NavCalmSpring ≈ 0.049 < 0.35，状态栏仍为浅色底深图标 true
        compose.mainClock.advanceTimeBy(16L)
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Push 初段 (<35%) 状态栏图标应维持原页 true", applied.lastOrNull() == true)

        // 推进至 120ms：NavCalmSpring(0.4) ≈ 0.72 >= 0.35，状态栏已翻为暗底浅图标 false
        compose.mainClock.advanceTimeBy(110L)
        compose.mainClock.advanceTimeByFrame()
        assertEquals("Push 过 35% 阈值后状态栏应翻为 false", false, applied.lastOrNull())

        compose.mainClock.advanceTimeBy(250L)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // Pop darkChat(light=false) -> chats(light=true)
        applied.clear()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(16L) // 260ms Pop 16ms: NavCalmSpring ≈ 0.06 < 0.35
        compose.mainClock.advanceTimeByFrame()
        assertEquals("Pop 初段 (<35%) 状态栏应维持暗页 false", false, applied.lastOrNull())

        compose.mainClock.advanceTimeBy(100L) // 过 35% 阈值
        compose.mainClock.advanceTimeByFrame()
        assertEquals("Pop 过 35% 阈值后状态栏应翻回浅页 true", true, applied.lastOrNull())

        compose.mainClock.advanceTimeBy(220L)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun chatSystemBarsEffect_whenNotEngaged_neverMutatesNavigationBarContrast() {
        val window = compose.activity.window
        window.isNavigationBarContrastEnforced = true
        compose.setContent {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                ChatSystemBarsEffect(chatWallpaper = null, offlineChrome = false)
            }
        }
        compose.waitForIdle()
        assertTrue("!engage 时不应修改窗口导航栏对比度开关", window.isNavigationBarContrastEnforced)
        assertFalse("仅验证编译运行无异常", false)
    }
}
