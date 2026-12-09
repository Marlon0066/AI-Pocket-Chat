package com.situ.aichat.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.situ.aichat.data.model.AppSkin
import com.situ.aichat.ui.liuli.designsystem.LiuliAmbientSpec
import com.situ.aichat.ui.theme.AIPocketChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-3（卷一 §4.2 / E4）：
 * 1. `UniformPixelCornerShape` 产出的 `Outline.Rounded.roundRect.isSimple == true`（命中硬件 `Outline.setRoundRect()`）；
 * 2. 按钮 `popBackStack()` 时 `cardProgress` 已预注册并同步启动，第 1 帧起非滞后推进；
 * 3. `BackCardDrawCache` 预缓存舞台 4 团柔光并按半径复用圆角径向 `Brush`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PredictiveBackPopSyncTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun uniformPixelCornerShape_producesHardwareSimpleRoundRect() {
        val outline = UniformPixelCornerShape(48f).createOutline(
            size = Size(1080f, 2400f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(3f),
        )
        assertTrue("应返回 Outline.Rounded", outline is Outline.Rounded)
        val rr = (outline as Outline.Rounded).roundRect
        assertTrue("四角等半径 roundRect.isSimple 必须为 true 以命中硬件裁切", rr.isSimple)
        assertEquals(48f, rr.topLeftCornerRadius.x, 1e-4f)
        assertEquals(48f, rr.bottomRightCornerRadius.y, 1e-4f)
    }

    @Test
    fun backCardDrawCache_cachesAmbientGlowsAndCornerBrush() {
        val style = BackCardStageStyle(
            base = Color.White,
            glows = LiuliAmbientSpec.glowsLight,
            tint = Color.Black,
            scrim = Color.Black,
            rim = Color.White,
            tone = BackStageTone.LiuliLight,
        )
        val cache = BackCardDrawCache(Density(3f), style, Size(1080f, 2400f))
        assertEquals(4, cache.ambientGlows?.size)
        val first = cache.unitCornerBrush(36f)
        val second = cache.unitCornerBrush(36f)
        assertSame("同半径圆角扇面 Brush 必须复用同一实例", first, second)
    }

    @Test
    fun buttonPop_cardProgressIsPreRegisteredAndAdvancesImmediately() {
        val topRoutes = setOf("chats")
        lateinit var nav: NavHostController
        lateinit var motion: PredictiveBackMotion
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
                        backCardComposable("chats") { Box(Modifier.fillMaxSize().background(Color.White)) }
                        backCardComposable("chat/1") { Box(Modifier.fillMaxSize().background(Color.Gray)) }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { nav.navigate("chat/1") }
        compose.waitForIdle()

        val chatEntryId = checkNotNull(nav.currentBackStackEntry?.id)
        assertNotNull("详情页静止时 cardProgress 须已预注册", motion.cardProgressOf(chatEntryId))
        assertEquals(0f, motion.cardProgressOf(chatEntryId)!!.value, 1e-4f)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(34L) // 约 2 帧 @60fps，NavCalmSpring 约 18%
        compose.mainClock.advanceTimeByFrame()

        val reg = motion.regularSession
        assertNotNull("按钮 Pop 进行中 regularSession 须存在", reg)
        assertTrue(
            "按钮 Pop 第 1–2 帧 uncoveredProgress 须立即同步推进而非停在 0，实得 ${reg!!.uncoveredProgress}",
            reg.uncoveredProgress > 0.05f,
        )

        compose.mainClock.advanceTimeBy(320L)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }
}
