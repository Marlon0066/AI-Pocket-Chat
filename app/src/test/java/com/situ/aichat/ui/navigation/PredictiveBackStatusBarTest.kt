package com.situ.aichat.ui.navigation

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 预测返回状态栏 35% 阈值可逆顺切 T2（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §7 T2-5 / E10）。
 *
 * 验证深底页（恒暗剧场 / 聊天深底见面态）在浅色主题下手势返回浅底列表页时：
 * - p = 0.20 (< 0.35) 保持浅图标（isAppearanceLightStatusBars == false）；
 * - p = 0.45 (>= 0.35) 平滑切为深图标（isAppearanceLightStatusBars == true）；
 * - 往回拖回 p = 0.20 或松手取消回弹后原样复原为 false；
 * - 松手确认及旧页 onDispose 后稳定保持 true 无二次闪跳。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PredictiveBackStatusBarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topRoutes = setOf("chats")
    private lateinit var nav: NavHostController
    private lateinit var controller: WindowInsetsControllerCompat
    private var rootView: View? = null
    private val input = DirectNavigationEventInput()
    private var frameMs = 0L

    private fun launch() {
        compose.setContent {
            val view = LocalView.current
            rootView = view
            controller = WindowCompat.getInsetsController(compose.activity.window, view)
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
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
                        backCardComposable("chats") { Box(Modifier.fillMaxSize()) }
                        backCardComposable("world") {
                            DarkImmersiveSystemBarsEffect()
                            Box(Modifier.fillMaxSize())
                        }
                        backCardComposable("chat/offline") {
                            ChatSystemBarsEffect(chatWallpaper = null, offlineChrome = true)
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }
        compose.waitForIdle()
    }

    private fun startSwipe() {
        val v = checkNotNull(rootView)
        compose.runOnUiThread {
            input.backStarted(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0f, v.width - 2f, v.height / 2f, frameMs++))
        }
        compose.waitForIdle()
    }

    private fun progressSwipe(p: Float) {
        val v = checkNotNull(rootView)
        compose.runOnUiThread {
            input.backProgressed(NavigationEvent(NavigationEvent.EDGE_RIGHT, p, v.width - 2f, v.height / 2f, frameMs++))
        }
        compose.waitForIdle()
    }

    @Test
    fun t2_5a_恒暗页返回浅底首页_跨35阈值可逆翻转_取消恢复false_确认保持true() {
        launch()
        assertTrue("浅色首页静止为深色状态栏图标", controller.isAppearanceLightStatusBars)

        compose.runOnUiThread { nav.navigate("world") }
        compose.waitForIdle()
        assertFalse("进入恒暗世界屏切为浅色白图标", controller.isAppearanceLightStatusBars)

        startSwipe()
        progressSwipe(0.20f)
        assertFalse("p=0.20 < 0.35 保持浅色白图标", controller.isAppearanceLightStatusBars)

        progressSwipe(0.45f)
        assertTrue("p=0.45 >= 0.35 提前切换为浅底深图标", controller.isAppearanceLightStatusBars)

        // 手指未松往回退过阈值：即时可逆回切
        progressSwipe(0.20f)
        assertFalse("往回拖至 p=0.20 即时回切为浅色白图标", controller.isAppearanceLightStatusBars)

        // 再拖过阈值后松手取消：回弹结束恢复 false
        progressSwipe(0.45f)
        assertTrue(controller.isAppearanceLightStatusBars)
        compose.runOnUiThread { input.backCancelled() }
        compose.waitForIdle()
        assertFalse("取消返回后原样复原为世界屏浅色白图标", controller.isAppearanceLightStatusBars)

        // 再次侧滑过阈值并松手确认：收尾及旧页 dispose 后稳定保持 true
        startSwipe()
        progressSwipe(0.45f)
        assertTrue(controller.isAppearanceLightStatusBars)
        compose.runOnUiThread { input.backCompleted() }
        compose.waitForIdle()
        assertTrue("确认返回且旧页卸载后稳定保持浅底深图标", controller.isAppearanceLightStatusBars)
    }

    @Test
    fun t2_5b_聊天深底剧场页ChatSystemBarsEffect返回浅底首页_同样遵守35阈值与取消复原() {
        launch()
        compose.runOnUiThread { nav.navigate("chat/offline") }
        compose.waitForIdle()
        assertFalse("聊天恒暗见面态为浅色白图标", controller.isAppearanceLightStatusBars)

        startSwipe()
        progressSwipe(0.20f)
        assertFalse(controller.isAppearanceLightStatusBars)
        progressSwipe(0.45f)
        assertTrue(controller.isAppearanceLightStatusBars)

        compose.runOnUiThread { input.backCancelled() }
        compose.waitForIdle()
        assertFalse(controller.isAppearanceLightStatusBars)

        startSwipe()
        progressSwipe(0.45f)
        compose.runOnUiThread { input.backCompleted() }
        compose.waitForIdle()
        assertTrue(controller.isAppearanceLightStatusBars)
    }
}
