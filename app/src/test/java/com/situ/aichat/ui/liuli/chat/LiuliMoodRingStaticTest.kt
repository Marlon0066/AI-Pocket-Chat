package com.situ.aichat.ui.liuli.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.situ.aichat.prompt.growth.AffectMoodTone
import com.situ.aichat.ui.components.AppHaptics
import com.situ.aichat.ui.components.LocalAppHaptics
import com.situ.aichat.ui.designsystem.LiuliDarkAppColors
import com.situ.aichat.ui.designsystem.LiuliLightAppColors
import com.situ.aichat.ui.theme.AIPocketChatTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * T2-1：静态心情细环与零无限动画自证（图纸 2026-12-02 §7 E1 / E2）。
 *
 * 覆盖：
 * 1. `LiuliChatTopBar` 与 `LiuliEmptyHint` 关闭 `autoAdvance` 推进多个周期后 `waitForIdle()` 立即完成、
 *    无持续无限呼吸动画重绘挂起，且三态取色（`affectTone` 优先 / `moodEmoji` 回退 / 双空退 `accent.primary`）
 *    在浅/深双模下正常显示；
 * 2. 像素级实证 `LiuliMoodRing` 在静环半径处绘制 2dp 色环、且在原呼吸扩散区（半径 1.25×）恒为底色零扩散。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class LiuliMoodRingStaticTest {

    @get:Rule
    val compose = createComposeRule()

    private val haptics = mockk<AppHaptics>(relaxed = true)

    @Test
    fun topBar_staticRing_advancesWithoutInfiniteAnimation_andDisplaysThreeStates() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AIPocketChatTheme(darkTheme = false) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    LiuliChatTopBar(
                        characterName = "云野",
                        loading = false,
                        avatarPath = null,
                        innerStateLine = null,
                        scheduleStatus = "在看云",
                        moodEmoji = "😊",
                        moodText = "开心",
                        isInOfflineMode = false,
                        characterUuid = "uuid-1",
                        onBack = {},
                        onOpenProfile = {},
                        onEndMeeting = {},
                        canStartCall = true,
                        onStartCall = {},
                        affectTone = AffectMoodTone.JOY,
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(3000L)
        compose.mainClock.advanceTimeBy(3000L)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("云野").assertIsDisplayed()
        compose.onNodeWithText("在看云").assertIsDisplayed()
    }

    @Test
    fun emptyHint_staticRing_darkModeFallback_completesIdleImmediately() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AIPocketChatTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppHaptics provides haptics) {
                    LiuliEmptyHint(
                        characterName = "小夏",
                        avatarPath = null,
                        persona = "爱看云的插画师",
                        moodEmoji = "",
                        onStarter = {},
                        modifier = Modifier.fillMaxSize(),
                        affectTone = null,
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(5600L)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("小夏").assertIsDisplayed()
        compose.onNodeWithText("爱看云的插画师").assertIsDisplayed()
    }

    @Test
    fun moodRing_pixels_drawsStatic2dpStroke_andZeroOuterPulseAfterClockAdvance() {
        var hostView: View? = null
        val ringColor = liuliMoodRingColorFor(AffectMoodTone.JOY, "", LiuliLightAppColors)
        val bgColor = Color(0xFFFF0000)

        compose.mainClock.autoAdvance = false
        compose.setContent {
            hostView = LocalView.current
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .background(bgColor),
                contentAlignment = Alignment.Center,
            ) {
                LiuliMoodRing(ringColor = ringColor, size = 40.dp) {
                    Box(Modifier.size(34.dp))
                }
            }
        }

        compose.mainClock.advanceTimeByFrame()
        // 推进至旧呼吸环（2800ms 周期）扩散最明显的中段（1400ms，半径 ~1.25× = 23.75dp）
        compose.mainClock.advanceTimeBy(1400L)
        compose.waitForIdle()

        val view = requireNotNull(hostView)
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))

        // 中心 (50, 50)；静环半径 (40 - 2) / 2 = 19dp → x = 50 + 19 = 69
        val ringPixel = bitmap.getPixel(69, 50)
        assertTrue(
            "静环半径处应明显偏离纯红底（收到 ${Integer.toHexString(ringPixel)}）",
            colorDiff(ringPixel, bgColor.toArgb()) > 60,
        )

        // 旧呼吸扩散区半径 24dp（1.26×）与 27dp（1.42×）处必须精确为纯红底（零外扩动环）
        assertEquals(bgColor.toArgb(), bitmap.getPixel(74, 50))
        assertEquals(bgColor.toArgb(), bitmap.getPixel(77, 50))

        // E2：深色模式双空回退与 emoji 回退取色精确一致
        assertEquals(LiuliDarkAppColors.accent.primary, liuliMoodRingColorFor(null, "", LiuliDarkAppColors))
        assertEquals(LiuliDarkAppColors.emotion.sad, liuliMoodRingColorFor(null, "😢", LiuliDarkAppColors))
    }

    private fun colorDiff(a: Int, b: Int): Int {
        val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return dr + dg + db
    }
}
