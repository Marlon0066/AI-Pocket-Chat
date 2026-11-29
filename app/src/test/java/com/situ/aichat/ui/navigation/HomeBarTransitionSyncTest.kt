package com.situ.aichat.ui.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.robolectric.annotation.GraphicsMode

/**
 * 悬浮底栏与首页同频进退及遮挡裁切 T2（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §7 T2-4）。
 *
 * 验证：① Detail -> Tab 手势半程 p=0.5 底栏在树、中心左移 -0.14W、右半屏 [0.52W, W] 零底栏像素（clipRect 生效）；
 * ② 按钮 popBackStack() 半程底栏同步滑入不缺席；③ Tab -> Tab 互切底栏全程固定原位（E6/E7）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HomeBarTransitionSyncTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topRoutes = setOf("chats", "profile")
    private val tabPageColor = Color(0xFF1E293B)
    private val detailPageColor = Color(0xFF2A6F68)

    private lateinit var nav: NavHostController
    private var rootView: View? = null
    private val input = DirectNavigationEventInput()
    private var frameMs = 0L
    private var activeFlipCount = 0
    private var lastActiveObserved: Boolean? = null

    private fun launch() {
        activeFlipCount = 0
        lastActiveObserved = null
        compose.setContent {
            rootView = LocalView.current
            CompositionLocalProvider(LocalAppHaptics provides AppHaptics(null)) {
            AIPocketChatTheme(darkTheme = false, skin = AppSkin.CLAY) {
                val navController = rememberNavController()
                nav = navController
                val entry by navController.currentBackStackEntryAsState()
                val currentRoute = entry?.destination?.route
                val motion = rememberPredictiveBackMotion(navController, topRoutes)
                val active = motion.isHomeBarActive(currentRoute, topRoutes)
                if (lastActiveObserved != null && lastActiveObserved != active) activeFlipCount++
                lastActiveObserved = active
                LiuliHomeHost(
                    modifier = Modifier.fillMaxSize(),
                    active = active,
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
                            backCardComposable("chats") { Box(Modifier.fillMaxSize().background(tabPageColor)) }
                            backCardComposable("profile") { Box(Modifier.fillMaxSize().background(tabPageColor)) }
                            backCardComposable("settings") { Box(Modifier.fillMaxSize().background(detailPageColor)) }
                        }
                    }
                }
            }
            }
        }
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }
        compose.waitForIdle()
    }

    private fun barExists(): Boolean =
        compose.onAllNodesWithTag(SYNCED_HOME_BAR_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun barRect(): Rect {
        val node = compose.onNodeWithTag(SYNCED_HOME_BAR_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val coords = node.layoutInfo.coordinates
        return coords.findRootCoordinates().localBoundingBoxOf(coords, clipBounds = false)
    }

    private fun snapshot(): Bitmap {
        val v = checkNotNull(rootView)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.BLACK)
        compose.runOnUiThread { v.draw(Canvas(bmp)) }
        return bmp
    }

    @Test
    fun t2_4a_Detail手势回Tab半程_底栏在树且随首页左移负14W_右半屏被clipRect遮挡零穿透() {
        launch()
        val restBar = barRect()
        val w = checkNotNull(rootView).width.toFloat()

        compose.runOnUiThread { nav.navigate("settings") }
        compose.waitForIdle()
        assertFalse("详情页静止时底栏不在树中", barExists())

        val y = checkNotNull(rootView).height / 2f
        compose.runOnUiThread { input.backStarted(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()
        compose.runOnUiThread { input.backProgressed(NavigationEvent(NavigationEvent.EDGE_RIGHT, 0.5f, w - 2f, y, frameMs++)) }
        compose.waitForIdle()

        assertTrue("手势半程底栏已在组合树内", barExists())
        val midBar = barRect()
        assertEquals("底栏中心随首页左移 -0.14W", restBar.center.x - 0.14f * w, midBar.center.x, 1.5f)

        val bmp = snapshot()
        val barCenterY = restBar.center.y.toInt()
        val detailArgb = detailPageColor.toArgb()
        val tabArgb = tabPageColor.toArgb()
        // 左半屏露出区 [0.22W] 处确有暖白底栏胶囊绘制（非深蓝底色）
        val leftBarPixel = bmp.getPixel((0.22f * w).toInt(), barCenterY)
        assertTrue("左半屏露出区底栏已真实上屏", leftBarPixel != tabArgb && leftBarPixel != detailArgb)

        // 右半屏 [0.52W, 0.92W] 处于详情页区域，clipRect 遮挡使底栏零穿透
        for (frac in listOf(0.52f, 0.65f, 0.80f, 0.92f)) {
            val px = bmp.getPixel((frac * w).toInt(), barCenterY)
            assertEquals("x=${frac}W 处应纯为详情页底色无底栏穿透", detailArgb, px)
        }
    }

    @Test
    fun t2_4b_Detail点按钮popBackStack回Tab半程_底栏同步滑入且目标Tab高亮就位() {
        launch()
        compose.runOnUiThread { nav.navigate("profile") }
        compose.waitForIdle()
        val restBar = barRect()

        compose.runOnUiThread { nav.navigate("settings") }
        compose.waitForIdle()
        assertFalse(barExists())

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(80)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }

        assertTrue("按钮返回半程底栏已在场同步滑入", barExists())
        compose.onNodeWithText("我").assertIsSelected()
        val midBar = barRect()
        assertTrue("半程底栏正从左侧视差位滑回原位 (${midBar.center.x} vs ${restBar.center.x})", midBar.center.x < restBar.center.x - 2f)

        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("返回完成后底栏精确归位", restBar.center.x, barRect().center.x, 1f)
    }

    @Test
    fun t2_4c_Tab与Tab点击互切_底栏全程固定原位零晃动() {
        launch()
        val restBar = barRect()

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

        assertTrue(barExists())
        val midBar = barRect()
        assertEquals("Tab 互切半程底栏 X 零偏移", restBar.center.x, midBar.center.x, 0.5f)
        assertEquals("Tab 互切半程底栏 Y 零偏移", restBar.center.y, midBar.center.y, 0.5f)
    }

    @Test
    fun t2_4d_Push与按钮Pop首帧零闪现_且玻璃宿主active全程单次翻转零抖动() {
        launch()
        val restBar = barRect()
        val w = checkNotNull(rootView).width.toFloat()
        val barCenterY = restBar.center.y.toInt()
        val detailArgb = detailPageColor.toArgb()

        // 1) Push 首帧（NavHost LaunchedEffect 尚未启动 animateTo 前）：底栏仍在原位不闪灭，全程结束仅翻转 1 次
        activeFlipCount = 0
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("settings") }
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Push 首帧底栏不得提前闪灭", barExists())
        assertEquals("Push 首帧底栏仍在原位", restBar.center.x, barRect().center.x, 1f)
        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse(barExists())
        assertEquals("Push 全程 homeBarActive 仅在收尾结束翻转 1 次", 1, activeFlipCount)

        // 2) 按钮 Pop 首帧：底栏绝不未裁切闪现在详情页之上，且全程 homeBarActive 仅翻转 1 次（零 true->false->true 抖动）
        activeFlipCount = 0
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeByFrame()
        val frame0Bmp = snapshot()
        for (frac in listOf(0.20f, 0.50f, 0.80f)) {
            assertEquals("Pop 首帧 x=${frac}W 处严禁闪出底栏", detailArgb, frame0Bmp.getPixel((frac * w).toInt(), barCenterY))
        }
        compose.mainClock.advanceTimeBy(350)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(barExists())
        assertEquals("Pop 全程 homeBarActive 仅翻转 1 次零重组抖动", 1, activeFlipCount)
    }
}
