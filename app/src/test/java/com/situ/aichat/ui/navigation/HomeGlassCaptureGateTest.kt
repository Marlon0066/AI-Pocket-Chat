package com.situ.aichat.ui.navigation

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.AppNavIcons
import com.situ.aichat.ui.liuli.glass.ProvideLiuliGlassMotion
import com.situ.aichat.ui.liuli.home.LiuliHomeHost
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
 * T2-2：外层主页玻璃取景门控与全局导航降载信号自证（图纸 2026-12-02 §3.2 / §5 E3-E5 / §7）。
 *
 * 覆盖：
 * 1. Push（`chats → settings`）Frame 0 `isHomeGlassCaptureActive` 即翻 `false`（全程恰翻 1 次）且 `isGlassMotionActive` 为 `true`，
 *    落定后 `isGlassMotionActive` 归 `false`；
 * 2. 按钮 Pop & 手势返回期间 `isHomeGlassCaptureActive == false`、`isGlassMotionActive == true`，落定回 Tab 后单次翻 `true`；
 * 3. 手势取消停留在详情页后 `isGlassMotionActive` 归 `false`；
 * 4. Tab 互切全程 `isHomeGlassCaptureActive == true`（0 次翻转）且 `isGlassMotionActive == false`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HomeGlassCaptureGateTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topRoutes = setOf("chats", "profile")
    private lateinit var nav: NavHostController
    private var rootView: View? = null
    private val input = DirectNavigationEventInput()
    private var frameMs = 0L

    private var captureActive = false
    private var glassInMotion = false
    private var captureFlipCount = 0
    private var lastCaptureObserved: Boolean? = null

    private fun launch() {
        captureFlipCount = 0
        lastCaptureObserved = null
        compose.setContent {
            rootView = LocalView.current
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
                AIPocketChatTheme(darkTheme = false, skin = AppSkin.LIULI) {
                    val navController = rememberNavController()
                    nav = navController
                    val entry by navController.currentBackStackEntryAsState()
                    val currentRoute = entry?.destination?.route
                    val motion = rememberPredictiveBackMotion(navController, topRoutes)
                    val homeGlassActive = motion.isHomeGlassCaptureActive(currentRoute, topRoutes)
                    val navGlassInMotion = motion.isGlassMotionActive(currentRoute, topRoutes, entry?.id)
                    captureActive = homeGlassActive
                    glassInMotion = navGlassInMotion
                    if (lastCaptureObserved != null && lastCaptureObserved != homeGlassActive) {
                        captureFlipCount++
                    }
                    lastCaptureObserved = homeGlassActive
                    LiuliHomeHost(
                        modifier = Modifier.fillMaxSize(),
                        active = homeGlassActive,
                        bottomBar = {
                            SyncedHomeBottomBar(
                                motion = motion,
                                currentRoute = currentRoute,
                                topRoutes = topRoutes,
                                tabs = listOf(
                                    HomeTabSpec("chats", AppNavIcons.Chat, "聊天"),
                                    HomeTabSpec("profile", AppNavIcons.Profile, "我"),
                                ),
                                opacity = 1f,
                                onSelectTab = { route ->
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
                        },
                    ) {
                        CompositionLocalProvider(LocalPredictiveBackMotion provides motion) {
                            ProvideLiuliGlassMotion(inMotion = navGlassInMotion) {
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
                                    backCardComposable("chats") { Box(Modifier.fillMaxSize().background(Color(0xFF1E293B))) }
                                    backCardComposable("profile") { Box(Modifier.fillMaxSize().background(Color(0xFF334155))) }
                                    backCardComposable("settings") { Box(Modifier.fillMaxSize().background(Color(0xFF2A6F68))) }
                                    backCardComposable("chat/{id}") { Box(Modifier.fillMaxSize().background(Color(0xFF3B4252))) }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }
        compose.waitForIdle()
    }

    @Test
    fun pushAndButtonPop_gatesHomeGlassAtFrame0_andRestoresOnSettle() {
        launch()
        assertTrue("首页静止态外层玻璃取景必须开启", captureActive)
        assertFalse("首页静止态全局玻璃运动信号必须关闭", glassInMotion)

        // 1) Push: Frame 0 即关外层取景，全程恰翻 1 次，运动信号为 true，落定后归 false
        captureFlipCount = 0
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("settings") }
        compose.mainClock.advanceTimeByFrame()
        assertFalse("Push Frame 0 外层 LiuliHomeHost 取景必须立即关闭", captureActive)
        assertTrue("Push Frame 0 导航降载信号必须立即可见", glassInMotion)

        compose.mainClock.advanceTimeBy(120)
        compose.mainClock.advanceTimeByFrame()
        assertFalse("Push 中段外层取景维持关闭", captureActive)
        assertTrue("Push 中段导航降载维持开启", glassInMotion)

        compose.mainClock.advanceTimeBy(350)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse("详情页静止态外层取景关闭", captureActive)
        assertFalse("详情页落定后导航降载归 false", glassInMotion)
        assertEquals("Push 全程 homeGlassActive 仅在 Frame 0 翻转 1 次", 1, captureFlipCount)

        // 2) 按钮 Pop: 返回期间外层取景维持 false、降载为 true；落定回 Tab 后单次翻 true
        captureFlipCount = 0
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(80)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertFalse("按钮 Pop 半程外层取景保持关闭", captureActive)
        assertTrue("按钮 Pop 半程导航降载为 true", glassInMotion)

        compose.mainClock.advanceTimeBy(350)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("按钮 Pop 落定回 Tab 后外层取景恢复开启", captureActive)
        assertFalse("按钮 Pop 落定后导航降载归 false", glassInMotion)
        assertEquals("按钮 Pop 全程 homeGlassActive 仅在落定翻转 1 次", 1, captureFlipCount)
    }

    @Test
    fun gestureBack_commitAndCancel_gateGlassCorrectly() {
        launch()
        val w = checkNotNull(rootView).width.toFloat()
        val y = checkNotNull(rootView).height / 2f

        compose.runOnUiThread { nav.navigate("settings") }
        compose.waitForIdle()
        assertFalse(captureActive)
        assertFalse(glassInMotion)

        // 1) 手势半程后取消 → 停留在详情页，motion 恢复 false，capture 始终 false
        captureFlipCount = 0
        compose.runOnUiThread { input.backStarted(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()
        compose.runOnUiThread { input.backProgressed(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0.35f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()
        assertFalse("手势返回进行中主页外层取景必须保持关闭", captureActive)
        assertTrue("手势返回进行中导航降载为 true", glassInMotion)

        compose.runOnUiThread { input.backCancelled() }
        compose.waitForIdle()
        assertFalse("手势取消回弹后停留在详情页，外层取景仍关", captureActive)
        assertFalse("手势取消回弹结束后导航降载恢复 false", glassInMotion)
        assertEquals("手势取消全程 homeGlassActive 零翻转", 0, captureFlipCount)

        // 2) 手势提交 → 落定回 Tab 后单次翻 true，motion 归 false
        captureFlipCount = 0
        compose.runOnUiThread { input.backStarted(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()
        compose.runOnUiThread { input.backProgressed(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0.55f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()
        assertFalse(captureActive)
        assertTrue(glassInMotion)

        compose.runOnUiThread { input.backCompleted() }
        compose.waitForIdle()
        assertTrue("手势返回落定回 Tab 后外层取景恢复开启", captureActive)
        assertFalse("手势返回落定后导航降载恢复 false", glassInMotion)
        assertEquals("手势提交全程 homeGlassActive 仅落定翻转 1 次", 1, captureFlipCount)
    }

    @Test
    fun tabCrossfade_keepsHomeGlassAlwaysActive_andMotionFalse() {
        launch()
        captureFlipCount = 0
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            nav.navigate("profile") {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        compose.mainClock.advanceTimeBy(80)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("Tab 互切半程外层取景必须恒开", captureActive)
        assertFalse("Tab 互切不触发非 Tab 降载", glassInMotion)

        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(captureActive)
        assertFalse(glassInMotion)
        assertEquals("Tab 互切全程 homeGlassActive 0 次翻转", 0, captureFlipCount)
    }

    @Test
    fun sameRouteTemplateNavigation_chatAToChatB_setsGlassMotionTrueAtFrame0() {
        launch()
        compose.runOnUiThread { nav.navigate("chat/a") }
        compose.waitForIdle()
        assertFalse("chat/a 静止后降载归 false", glassInMotion)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("chat/b") }
        compose.mainClock.advanceTimeByFrame()
        assertTrue("同路由模板 chat/a -> chat/b Frame 0 必须触发玻璃降载", glassInMotion)

        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse("chat/b 落定后玻璃降载归 false", glassInMotion)
    }
}
