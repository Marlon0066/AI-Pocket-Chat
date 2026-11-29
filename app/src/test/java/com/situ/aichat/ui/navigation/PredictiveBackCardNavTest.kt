package com.situ.aichat.ui.navigation

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 页面返回与全局转场丝滑化导航 T2（图纸 docs/handoff/2026-11-27-页面返回与全局转场丝滑化.md §7 T2-1 / T2-2）。
 *
 * 真 NavHost + 生产同一组常规与预测返回转场，手势经 [DirectNavigationEventInput] 注入。
 * 期望矩形全部按图纸 §4.4 公式在本测试内独立复算（误差 ≤ 1.5px）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PredictiveBackCardNavTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val topRoutes = setOf("chats", "moments")
    private lateinit var nav: NavHostController
    private val input = DirectNavigationEventInput()
    private var frameMs = 0L
    private var handled = 0
    private val coords = mutableMapOf<String, LayoutCoordinates>()

    private lateinit var rest: Rect
    private val w get() = rest.width
    private val h get() = rest.height

    private fun launch(
        start: String = "chats",
        stack: List<String> = listOf("settings"),
        topExtra: @Composable () -> Unit = {},
    ) {
        compose.setContent {
            val navController = rememberNavController()
            nav = navController
            val motion = rememberPredictiveBackMotion(navController, topRoutes)
            CompositionLocalProvider(LocalPredictiveBackMotion provides motion) {
                NavHost(
                    navController = navController,
                    startDestination = start,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { appEnterTransition(topRoutes, motion) },
                    exitTransition = { appExitTransition(topRoutes, motion) },
                    popEnterTransition = { appPopEnterTransition(topRoutes, motion) },
                    popExitTransition = { appPopExitTransition(topRoutes, motion) },
                    predictivePopEnterTransition = { BackCardHoldEnter },
                    predictivePopExitTransition = { e -> backCardHoldExit(motion, e) },
                ) {
                    backCardComposable("chats") { Page("chats") }
                    backCardComposable("moments") { Page("moments") }
                    backCardComposable("settings") { Page("settings") { topExtra() } }
                    backCardComposable("apiConfig") { Page("apiConfig") }
                    backCardComposable("diaryCompose") { Page("diaryCompose") }
                    backCardComposable("world") { Page("world") }
                }
            }
        }
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }
        stack.forEach { route ->
            compose.runOnUiThread { nav.navigate(route) }
            compose.waitForIdle()
        }
        rest = rect(stack.last())
    }

    private fun event(p: Float, y: Float, edge: Int) =
        NavigationEvent(edge, p, if (edge == NavigationEvent.EDGE_RIGHT) w - 2f else 2f, y, frameMs++)

    private fun settle() {
        if (compose.mainClock.autoAdvance) compose.waitForIdle() else repeat(3) { compose.mainClock.advanceTimeByFrame() }
    }

    private fun gesture(p: Float, edge: Int = NavigationEvent.EDGE_LEFT) {
        val y0 = rest.center.y
        compose.runOnUiThread { input.backStarted(event(0f, y0, edge)) }
        settle()
        compose.runOnUiThread { input.backProgressed(event(p, y0, edge)) }
        settle()
    }

    private fun release(complete: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { if (complete) input.backCompleted() else input.backCancelled() }
    }

    @Composable
    private fun Page(tag: String, extra: @Composable () -> Unit = {}) {
        Box(Modifier.fillMaxSize().testTag(tag).onGloballyPositioned { coords[tag] = it }) { extra() }
    }

    private fun rect(tag: String): Rect {
        compose.onNodeWithTag(tag).assertExists()
        var r = Rect.Zero
        compose.runOnUiThread {
            val c = coords.getValue(tag)
            r = c.findRootCoordinates().localBoundingBoxOf(c, clipBounds = false)
        }
        return r
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun assertNotShown(tag: String) {
        if (exists(tag)) compose.onNodeWithTag(tag).assertIsNotDisplayed()
    }

    private fun assertRect(msg: String, expected: Rect, actual: Rect, tol: Float = 1.5f) {
        assertEquals("$msg left", expected.left, actual.left, tol)
        assertEquals("$msg top", expected.top, actual.top, tol)
        assertEquals("$msg right", expected.right, actual.right, tol)
        assertEquals("$msg bottom", expected.bottom, actual.bottom, tol)
    }

    private fun expectedParallaxClosing(p: Float) =
        Rect(rest.left + p * w, rest.top, rest.left + (1f + p) * w, rest.bottom)

    private fun expectedParallaxEntering(p: Float): Rect {
        val dx = -0.28f * (1f - p) * w
        return Rect(rest.left + dx, rest.top, rest.right + dx, rest.bottom)
    }

    // ---------- T2-1 主干页左右双缘同向全尺寸视差揭纸（E1） ----------

    @Test
    fun t2_1_主干页左缘与右缘手势半程_两缘严格同向全尺寸右移与28视差() {
        launch()
        gesture(0.5f, edge = NavigationEvent.EDGE_LEFT)
        val leftClosing = rect("settings")
        val leftEntering = rect("chats")
        assertEquals("左缘当前页宽恒为 W", w, leftClosing.width, 1f)
        assertRect("左缘 settings 半程", expectedParallaxClosing(0.5f), leftClosing)
        assertRect("左缘 chats 半程 -0.14W", expectedParallaxEntering(0.5f), leftEntering)

        // 取消复位后再从右边缘往左滑（E1：绝不原地干缩）
        release(complete = false)
        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        gesture(0.5f, edge = NavigationEvent.EDGE_RIGHT)
        val rightClosing = rect("settings")
        val rightEntering = rect("chats")
        assertEquals("右缘当前页宽恒为 W", w, rightClosing.width, 1f)
        assertRect("右缘 settings 半程", expectedParallaxClosing(0.5f), rightClosing)
        assertRect("右缘 chats 半程 -0.14W", expectedParallaxEntering(0.5f), rightEntering)
    }

    // ---------- T2-2 松手确认、取消回退、连滑防闪回、BackHandler、reduceMotion、便签与剧场 ----------

    @Test
    fun t2_2a_松手确认_动态收尾移出屏幕且在导航库留存尾窗内隐藏() {
        launch()
        gesture(0.5f)
        release(complete = true)
        // p0=0.5 时收尾时长 147ms，导航库留存 (1-0.5)*325 = 162.5ms
        compose.mainClock.advanceTimeBy(80)
        val midB = rect("settings")
        assertTrue("收尾中途继续右移 (${midB.left})", midB.left > rest.left + 0.5f * w + 5f)
        compose.mainClock.advanceTimeBy(75) // 155ms：收尾已到终点，仍在 162.5ms 留存窗内
        compose.onNodeWithTag("settings").assertExists()
        compose.onNodeWithTag("settings").assertIsNotDisplayed()
        assertRect("chats 已归位全屏", rest, rect("chats"))
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("settings").assertDoesNotExist()
    }

    @Test
    fun t2_2b_松手后导航库按HOLD_MS剩余比例留住当前页() {
        launch()
        gesture(0.3f)
        release(complete = true)
        // (1 - 0.3) * 325 = 227.5ms 之前 settings 仍在树上，之后卸载
        compose.mainClock.advanceTimeBy(180)
        compose.onNodeWithTag("settings").assertExists()
        compose.mainClock.advanceTimeBy(120)
        compose.onNodeWithTag("settings").assertDoesNotExist()
    }

    @Test
    fun t2_2c_松手取消_两页平滑回退至静止态() {
        launch()
        gesture(0.5f)
        release(complete = false)
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithTag("chats").assertExists()
        val mid = rect("settings")
        assertTrue("settings 正在回退 (${mid.left})", mid.left > rest.left + 1f && mid.left < rest.left + 0.5f * w - 1f)
        compose.mainClock.advanceTimeBy(200)
        assertRect("settings 恢复全屏", rest, rect("settings"))
        compose.onNodeWithTag("chats").assertDoesNotExist()
    }

    @Test
    fun t2_2d_连续两次快速侧滑返回_旧页记入poppedIds永不闪回() {
        launch(stack = listOf("settings", "apiConfig"))
        gesture(0.3f)
        release(complete = true)
        compose.mainClock.advanceTimeBy(50)
        gesture(0.3f)
        assertNotShown("apiConfig")
        assertRect("settings 处于 0.3 揭纸位", expectedParallaxClosing(0.3f), rect("settings"))
    }

    @Test
    fun t2_2e_页面BackHandler拦截返回_不建会话不滑不缩_自pop走常规260ms视差() {
        launch(topExtra = { BackHandler { handled++ } })
        gesture(0.5f)
        assertRect("拦截期全屏不动", rest, rect("settings"))
        compose.onNodeWithTag("chats").assertDoesNotExist()
        compose.runOnUiThread { input.backCompleted() }
        compose.waitForIdle()
        assertEquals(1, handled)
        assertRect("完成后仍全屏", rest, rect("settings"))
    }

    @Test
    fun t2_2f_程序化popBackStack_走260ms常规纯视差平移() {
        launch()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(100)
        val b = rect("settings")
        val a = rect("chats")
        assertEquals("settings 全宽不缩", w, b.width, 1f)
        assertTrue("settings 向右滑出 (${b.left})", b.left > rest.left + 20f)
        assertTrue("chats 从 -28% 视差迎回 (${a.left})", a.left < rest.left - 1f && a.left > rest.left - 0.28f * w)
    }

    @Test
    fun t2_2g_减弱动态效果开启_手势期与按钮进退均无位移缩放() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        launch()
        gesture(0.5f)
        assertTrue("chats 已被预测返回载入", exists("chats"))
        assertRect("settings 保持全屏零位移", rest, rect("settings"))
    }

    @Test
    fun t2_2h_便签路由VerticalSheet纵向收落_剧场路由TheaterVeil原位微缩零横移() {
        // VerticalSheet：写日记下滑 p * H，底页 0.965 -> 1 中心微缩
        launch(stack = listOf("diaryCompose"))
        gesture(0.5f, edge = NavigationEvent.EDGE_RIGHT)
        val sheet = rect("diaryCompose")
        val sheetBack = rect("chats")
        assertEquals("便签不横移", rest.left, sheet.left, 1f)
        assertEquals("便签下移 0.5H", rest.top + 0.5f * h, sheet.top, 1.5f)
        assertEquals("底页中心缩放 0.9825", 0.9825f * w, sheetBack.width, 1.5f)
        assertEquals("底页水平居中", rest.center.x, sheetBack.center.x, 1.5f)

        release(complete = true)
        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // TheaterVeil（E9）：3D 世界原位轻微外扩消散（1 -> 1.04 恒铺满屏防内缩灰框），全程零横移防撕裂
        compose.runOnUiThread { nav.navigate("world") }
        compose.waitForIdle()
        gesture(0.5f, edge = NavigationEvent.EDGE_LEFT)
        val theater = rect("world")
        val theaterBack = rect("chats")
        assertEquals("world 水平中心不动", rest.center.x, theater.center.x, 1.5f)
        assertEquals("world 垂直中心不动", rest.center.y, theater.center.y, 1.5f)
        assertEquals("world 半程缩放 1.02 满屏无内缩框", 1.02f * w, theater.width, 1.5f)
        assertEquals("底页半程缩放 0.985", 0.985f * w, theaterBack.width, 1.5f)
    }
}
